package cm.measurex.app

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.LinearLayout
import cm.measurex.domain.*
import java.io.File
import java.io.FileOutputStream
import kotlin.math.cos
import kotlin.math.sin

/** Accueil du Scanner 3D : nouveau scan et scans enregistrés. */
class ScanListActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val body = column()
        val (state, possible) = ArSupport.state(this)
        val depth = Prefs(this).depthSupport
        body.put(card(text("ARCore : $state", 16f, bold = true), note(when (depth) {
            1 -> "Carte de profondeur disponible."
            0 -> "Ce téléphone ne fournit pas de carte de profondeur : le scan est impossible."
            else -> "La carte de profondeur sera vérifiée au premier lancement."
        })), 4)
        val start = button("Nouveau scan", C.purple) { open<ScanActivity>() }
        start.enable(possible && depth != 0)
        body.put(start, 12)
        body.put(note("Convient aux objets mats et texturés de 15 cm à 1,5 m. Les surfaces brillantes, transparentes ou unies, " +
            "et le dessous de l'objet, ne sont pas reconstruits. Le premier ou les deux premiers centimètres au-dessus du support sont ignorés."), 8)
        val files = scansDir(this).listFiles { f -> f.name.endsWith(".ply") }?.sortedByDescending { it.name } ?: emptyList()
        body.put(text("Scans enregistrés (${files.size})", 17f, bold = true), 16)
        for (f in files) {
            val date = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.FRANCE).format(java.util.Date(f.lastModified()))
            body.put(button("Scan du $date", C.card) { open<ScanViewActivity> { putExtra("file", f.name) } })
        }
        screen("Scanner 3D", body)
    }
}

/** Nuage de points manipulable : un doigt pour tourner, deux pour zoomer. */
class CloudView(context: Context, private val points: List<V3>, private val box: BoxSize) : View(context) {
    private var yaw = 0.6
    private var pitch = 0.45
    private var zoom = 1.0
    private var lastX = 0f
    private var lastY = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean { zoom = (zoom * d.scaleFactor).coerceIn(0.4, 6.0); invalidate(); return true }
    })
    private val middle = V3(box.corners.sumOf { it.x } / 4, box.height / 2, box.corners.sumOf { it.y } / 4)

    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        if (e.pointerCount == 1) {
            if (e.actionMasked == MotionEvent.ACTION_MOVE && !pinch.isInProgress) {
                yaw += (e.x - lastX) / 200.0
                pitch = (pitch + (e.y - lastY) / 200.0).coerceIn(-0.2, 1.5)
                invalidate()
            }
            lastX = e.x; lastY = e.y
        } else if (e.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            val other = if (e.actionIndex == 0) 1 else 0
            lastX = e.getX(other); lastY = e.getY(other)
        }
        parent?.requestDisallowInterceptTouchEvent(true)
        return true
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.parseColor("#06102B"))
        val reach = maxOf(box.length, box.height, 0.05)
        val scale = minOf(width, height) * 0.62 / reach * zoom
        fun screen(p: V3): Pair<Pt, Double> {
            val q = p - middle
            val x = q.x * cos(yaw) - q.z * sin(yaw)
            val z = q.x * sin(yaw) + q.z * cos(yaw)
            val y = q.y * cos(pitch) - z * sin(pitch)
            val depth = q.y * sin(pitch) + z * cos(pitch)
            return Pt(width / 2 + x * scale, height / 2 - y * scale) to depth
        }
        val d = resources.displayMetrics.density
        // Les points lointains d'abord ; couleur selon la hauteur, du bleu (bas) au jaune (haut).
        for ((screenPoint, level) in points.map { screen(it) to it.y }.sortedBy { it.first.second }.map { it.first.first to it.second }) {
            val t = (level / maxOf(box.height, 0.01)).coerceIn(0.0, 1.0).toFloat()
            paint.color = Color.rgb((53 + 202 * t).toInt(), (150 + 60 * t).toInt(), (255 - 225 * t).toInt())
            canvas.drawCircle(screenPoint.x.toFloat(), screenPoint.y.toFloat(), 1.7f * d, paint)
        }
        paint.color = Color.parseColor("#8035C8FF")
        paint.strokeWidth = 1.5f * d
        val low = box.corners.map { screen(V3(it.x, 0.0, it.y)).first }
        val high = box.corners.map { screen(V3(it.x, box.height, it.y)).first }
        for (i in 0 until 4) for ((a, b) in listOf(low[i] to low[(i + 1) % 4], high[i] to high[(i + 1) % 4], low[i] to high[i]))
            canvas.drawLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), paint)
    }

    fun picture(): Bitmap = Bitmap.createBitmap(maxOf(1, width), maxOf(1, height), Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }
}

class ScanViewActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val file = File(scansDir(this), File(intent.getStringExtra("file") ?: "").name)
        val points = try { file.useLines { Export3D.readPly(it) } } catch (e: Exception) { emptyList() }
        val box = Boxes.measure(points)
        if (box == null) { toast("Ce scan est illisible."); finish(); return }
        // Nom : scan_date_taille-de-cube(0,1 mm)_couverture.ply
        val parts = file.nameWithoutExtension.split('_')
        val voxel = (parts.getOrNull(2)?.toDoubleOrNull() ?: 100.0) / 10000
        val coverage = parts.getOrNull(3)?.toIntOrNull() ?: 0
        val unit = Prefs(this).unit
        val view = CloudView(this, points, box)
        val panel = column()
        panel.setPadding(dp(14), dp(6), dp(14), dp(10))
        panel.put(text("L × l × H : ${box.text(unit)}", 19f, C.yellow, true), 0)
        val summary = "Boîte englobante : ${Format.value(box.boxVolume, Dimension.VOLUME, unit)} (pas le volume de l'objet)\n" +
            "${points.size} points · cubes de ${Format.number(voxel * 1000)} mm · tour parcouru : $coverage %" +
            if (coverage < 75) "\nTour incomplet : les dimensions peuvent être sous-estimées." else ""
        panel.put(note("Estimation. $summary"), 4)
        val format = spinner(listOf("OBJ (maillage en blocs)", "PLY (nuage de points)", "STL (impression 3D, en mm)", "GLB (visionneuses 3D)"))
        panel.put(format, 6)
        fun export() {
            val kind = listOf("obj", "ply", "stl", "glb")[format.selectedItemPosition]
            toast("Préparation du fichier…")
            Thread {
                try {
                    val out = File(shareDir(this), "MeasureX_${parts.getOrNull(1) ?: "scan"}.$kind")
                    FileOutputStream(out).use {
                        if (kind == "ply") Export3D.ply(points, it) else {
                            val mesh = Export3D.voxelMesh(points, voxel)
                            when (kind) { "obj" -> Export3D.obj(mesh, it); "stl" -> Export3D.stl(mesh, it); else -> Export3D.glb(mesh, it) }
                        }
                    }
                    runOnUiThread { if (!isDestroyed) shareFile(out, ShareProvider.mimeOf(out.name)) }
                } catch (e: Throwable) {
                    runOnUiThread { if (!isDestroyed) alert("Export impossible", e.javaClass.simpleName) }
                }
            }.start()
        }
        panel.put(row(button("Exporter et partager") { export() }, button("Enregistrer", C.green) {
            val shot = File(cacheDir, "scan.jpg")
            try { FileOutputStream(shot).use { view.picture().compress(Bitmap.CompressFormat.JPEG, 88, it) } } catch (e: Exception) { shot.delete() }
            saveDialog("Scan 3D", 0.0, Dimension.NONE, unit, "Scanner 3D (profondeur ARCore)", Nature.ESTIMATION,
                "Dimensions L × l × H : ${box.text(unit)}\n$summary", shot, box.text(unit))
        }), 6)
        panel.put(button("Supprimer ce scan", C.card) {
            confirm("Supprimer ce scan ?", "Le nuage de points sera effacé.", "Supprimer") { file.delete(); finish() }
        }, 6)
        val root = column()
        root.addView(view, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(panel)
        screen("Résultat du scan", root, false)
    }
}
