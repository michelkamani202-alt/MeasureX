package cm.measurex.app

import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import cm.measurex.domain.*
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.exceptions.NotYetAvailableException
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Capture guidée d'un objet posé sur une surface, avec la profondeur brute d'ARCore. */
class ScanActivity : ArActivity() {
    // État du fil OpenGL.
    private var radius = 0.5
    private var minConfidence = 128
    private var center: Anchor? = null
    private var cloud: Cloud? = null
    private var placing = false
    private val samples = ArrayList<Sample>()
    private var framesLeft = 0
    private var lastDepth = 0L
    private var lastTime = 0L
    private var lastEye: V3? = null
    private var preview: List<V3> = emptyList()
    private var notice = ""
    private var noticeFrames = 0
    private var done = false

    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var action: Button
    private lateinit var radiusLabel: TextView
    private lateinit var radiusBar: SeekBar
    private var capturing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        radius = prefs.scanRadiusCm / 100.0
        minConfidence = prefs.depthConfidence
        status = text("Posez l'objet sur une surface dégagée, à au moins 20 cm des murs.", 14f).apply { gravity = Gravity.CENTER }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; contentDescription = "Tour de l'objet parcouru" }
        radiusLabel = note("Zone de scan : rayon ${prefs.scanRadiusCm} cm")
        radiusBar = SeekBar(this).apply { max = 27; setProgress((prefs.scanRadiusCm - 15) / 5); contentDescription = "Rayon de la zone de scan" }
        radiusBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                val cm = 15 + p * 5
                radiusLabel.text = "Zone de scan : rayon $cm cm"
                if (fromUser) { prefs.scanRadiusCm = cm; onGl { radius = cm / 100.0 } }
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        action = button("Placer la zone et démarrer", C.blue) { if (capturing) onGl { stop() } else onGl { place() } }
        val panel = column()
        panel.setPadding(dp(14), dp(6), dp(14), dp(10))
        panel.put(status, 0)
        panel.put(progress, 6, dp(10))
        panel.put(radiusLabel, 6)
        panel.put(radiusBar, 0)
        panel.put(action, 6)
        panel.put(button("Recommencer", C.card) { abandon { onGl { reset() }; showCapturing(false) } }, 6)
        setUp("Scanner 3D", panel)
    }

    private fun abandon(action: () -> Unit) {
        if (capturing) confirm("Abandonner ce scan ?", "Les points déjà capturés seront perdus.", "Abandonner", action) else action()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = abandon { finish() }

    private fun showCapturing(on: Boolean) {
        capturing = on
        action.text = if (on) "■ Arrêter et construire" else "Placer la zone et démarrer"
        action.background = rounded(if (on) C.red else C.blue, dp(22).toFloat())
        radiusBar.isEnabled = !on
        if (!on) { progress.progress = 0; status.text = "Posez l'objet sur une surface dégagée, à au moins 20 cm des murs." }
    }

    override fun configure(session: Session, config: Config): String? =
        if (config.depthMode == Config.DepthMode.DISABLED)
            "Ce téléphone ne fournit pas de carte de profondeur ARCore : le Scanner 3D n'est pas possible. Les mesures en réalité augmentée restent disponibles."
        else null

    // ----- Fil OpenGL -----

    private fun reset() {
        center?.detach(); center = null; cloud = null; placing = false; preview = emptyList(); done = false; lastEye = null
    }

    private fun place() {
        if (placing || center != null) return
        samples.clear(); framesLeft = Sampling.NEEDED * 3; placing = true
    }

    private fun tell(s: String) { notice = s; noticeFrames = 120 }

    private fun stop() {
        val c = cloud ?: return
        if (done) return
        val points = c.result()
        val box = Boxes.measure(points)
        if (box == null) { tell("Pas assez de points fiables : continuez à tourner autour de l'objet."); return }
        done = true
        try {
            val file = File(scansDir(this), "scan_${System.currentTimeMillis()}_${Math.round(c.size * 10000)}_${Math.round(c.coverage() * 100)}.ply")
            FileOutputStream(file).use { Export3D.ply(points, it) }
            runOnUiThread { open<ScanViewActivity> { putExtra("file", file.name) }; finish() }
        } catch (e: java.io.IOException) {
            done = false
            tell("Enregistrement impossible : espace de stockage insuffisant ?")
        }
    }

    private fun accumulate(f: ArFrame, anchor: Anchor, c: Cloud) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastTime < 150) return
        val origin = ArFrame.position(anchor.pose)
        val eye = ArFrame.position(f.camera.pose) - origin
        // Un téléphone immobile répéterait le même bruit : seules les vues différentes comptent.
        val previous = lastEye
        if (previous != null && previous.distance(eye) < 0.015) return
        try {
            f.frame.acquireRawDepthImage16Bits().use { depth ->
                if (depth.timestamp == lastDepth) return
                f.frame.acquireRawDepthConfidenceImage().use { conf ->
                    val w = depth.width
                    val h = depth.height
                    val dp = depth.planes[0]
                    val cp = conf.planes[0]
                    val db = dp.buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                    val cb = cp.buffer
                    val values = ShortArray(w * h)
                    val trust = ByteArray(w * h)
                    for (y in 0 until h) for (x in 0 until w) {
                        values[y * w + x] = db.get(y * dp.rowStride / 2 + x * dp.pixelStride / 2)
                        trust[y * w + x] = cb.get(y * cp.rowStride + x * cp.pixelStride)
                    }
                    val intrinsics = f.camera.textureIntrinsics
                    val size = intrinsics.imageDimensions
                    val sx = w.toDouble() / size[0]
                    val sy = h.toDouble() / size[1]
                    val pose = FloatArray(16)
                    f.camera.pose.toMatrix(pose, 0)
                    var step = 1
                    while (w * h / (step * step) > 20000) step++
                    Depth.toPoints(values, trust, w, h,
                        intrinsics.focalLength[0] * sx, intrinsics.focalLength[1] * sy,
                        intrinsics.principalPoint[0] * sx, intrinsics.principalPoint[1] * sy,
                        pose, minConfidence, minOf(3.0, eye.length() + radius), step) { c.add(it - origin) }
                    c.endFrame(eye)
                    lastDepth = depth.timestamp
                    lastTime = now
                    lastEye = eye
                }
            }
        } catch (e: NotYetAvailableException) {
            // La profondeur n'est pas encore estimée : attendre les images suivantes.
            return
        }
        if (c.frame % 3 == 0) preview = c.preview(1200)
        val coverage = Math.round(c.coverage() * 100).toInt()
        val views = c.frame
        runOnUiThread {
            progress.progress = coverage
            status.text = "Capture en cours… Déplacez lentement votre téléphone.\nTour parcouru : $coverage % · $views vues"
        }
    }

    override fun onArFrame(f: ArFrame): Drawing {
        if (noticeFrames > 0) noticeFrames--
        if (placing && f.fresh) {
            framesLeft--
            f.aim?.takeIf { it.kind == HitKind.PLAN }?.let { samples.add(it) }
            if (samples.size >= Sampling.NEEDED || framesLeft <= 0) {
                placing = false
                val point = Sampling.settle(samples)
                if (point == null) tell("Surface non reconnue : balayez la table ou le sol, visez au pied de l'objet.")
                else {
                    val p = point.position
                    center = f.session.createAnchor(Pose.makeTranslation(p.x.toFloat(), p.y.toFloat(), p.z.toFloat()))
                    cloud = Cloud(Cloud.voxelSize(radius), radius)
                    lastEye = null
                    runOnUiThread { showCapturing(true) }
                }
            }
        }
        val anchor = center
        val c = cloud
        if (anchor != null && c != null && !done) accumulate(f, anchor, c)
        val origin = anchor?.let { ArFrame.position(it.pose) } ?: f.aim?.takeIf { it.kind == HitKind.PLAN }?.position
        val lines = ArrayList<Pair<Pt, Pt>>()
        if (origin != null) {
            val r = c?.radius ?: radius
            for (level in if (anchor == null) listOf(0.0) else listOf(0.0, r)) {
                val ring = (0..24).map { i -> f.screen(origin + V3(r * cos(i * PI / 12), level, r * sin(i * PI / 12))) }
                for (i in 0 until 24) { val a = ring[i]; val b = ring[i + 1]; if (a != null && b != null) lines.add(a to b) }
            }
        }
        val dots = if (anchor != null) preview.mapNotNull { f.screen(it + ArFrame.position(anchor.pose)) } else emptyList()
        return Drawing(lines, cloud = dots, reticle = anchor == null, locked = origin != null)
    }

    override fun hint(f: ArFrame): String = when {
        noticeFrames > 0 -> notice
        placing -> "Ne bougez plus…"
        center != null -> "Tournez lentement autour de l'objet, en le gardant au centre. Filmez aussi le dessus."
        f.aim?.kind != HitKind.PLAN -> "Balayez lentement la surface qui porte l'objet."
        else -> "Visez la surface au pied de l'objet ; le cercle doit l'entourer."
    }
}
