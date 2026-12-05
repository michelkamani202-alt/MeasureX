package cm.measurex.app

import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import cm.measurex.domain.*
import com.google.ar.core.Anchor
import com.google.ar.core.Pose
import com.google.ar.core.TrackingState
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

private enum class ArMode(val label: String) { DISTANCE("Distance"), HAUTEUR("Hauteur"), SURFACE("Surface"), VOLUME("Volume") }

/** Résultat affiché et enregistrable, calculé à partir des points ancrés. */
private class ArResult(
    val si: Double, val dim: Dimension, val summary: String, val details: String,
    val reliability: Reliability, val warning: String, val complete: Boolean
)

/** Mesure en réalité augmentée : distance, hauteur, surface et périmètre, volume. */
class ArMeasureActivity : ArActivity() {
    // Tout cet état n'est lu et modifié que sur le fil OpenGL.
    private var mode = ArMode.DISTANCE
    private val anchors = ArrayList<Anchor>()
    private val captured = ArrayList<Captured>()
    private var closed = false
    /** Hauteur fixée (hauteur ou volume) et numéro du point de base utilisé. */
    private var height: Pair<Int, Double>? = null
    private var heightReliability = Reliability.MOYENNE
    private var sampling = false
    private val samples = ArrayList<Sample>()
    private val heights = ArrayList<Pair<Int, Double>>()
    private var framesLeft = 0
    private var notice = ""
    private var noticeFrames = 0
    private var shown: ArResult? = null
    private var stateKey = ""

    // Fil principal.
    private var result: ArResult? = null
    private var unit = LengthUnit.M
    private lateinit var value: TextView
    private lateinit var detail: TextView
    private lateinit var tabs: List<Button>
    private lateinit var close: Button
    private lateinit var save: Button
    private lateinit var check: Button
    private var pointCount = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        unit = Prefs(this).unit
        mode = ArMode.values()[(savedInstanceState?.getInt("mode") ?: intent.getIntExtra("mode", 0)).coerceIn(0, 3)]
        value = text("", 24f, C.yellow, true).apply {
            gravity = Gravity.CENTER
            contentDescription = "Résultat, toucher pour changer d'unité"
            setOnClickListener { unit = LengthUnit.values()[(unit.ordinal + 1) % LengthUnit.values().size]; refresh() }
        }
        detail = note("").apply { gravity = Gravity.CENTER }
        tabs = ArMode.values().map { m -> button(m.label, C.card) { select(m) }.apply { textSize = 13f; minWidth = 0; minimumWidth = 0 } }
        close = button("Terminer le contour", C.blue) { onGl { finishOutline() } }
        save = button("Enregistrer", C.green) { store() }
        check = button("Contrôler", C.card) { control() }
        val shot = button("●", C.blue) { onGl { startCapture() } }.apply {
            textSize = 30f
            contentDescription = "Capturer le point visé"
            background = rounded(C.blue, dp(38).toFloat()).apply { setStroke(dp(4), android.graphics.Color.WHITE) }
        }
        val controls = LinearLayout(this).apply {
            setGravity(Gravity.CENTER)
            addView(button("↶ Annuler", C.card) { onGl { undo() } }, LinearLayout.LayoutParams(0, WRAP, 1f))
            addView(shot, LinearLayout.LayoutParams(dp(76), dp(76)).apply { setMargins(dp(16), 0, dp(16), 0) })
            addView(button("✕ Effacer", C.card) { onGl { clear() } }, LinearLayout.LayoutParams(0, WRAP, 1f))
        }
        val panel = column()
        panel.setPadding(dp(10), dp(4), dp(10), dp(8))
        panel.put(row(*tabs.toTypedArray()), 0)
        panel.put(value, 4)
        panel.put(detail, 0)
        panel.put(controls, 6)
        panel.put(row(close, check, save), 6)
        setUp("Mesurer en réalité augmentée", panel)
        highlight(mode)
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("mode", tabs.indexOfFirst { it.isSelected }.coerceAtLeast(0))
    }

    private fun highlight(m: ArMode) = tabs.forEachIndexed { i, b ->
        b.isSelected = i == m.ordinal
        b.background = rounded(if (i == m.ordinal) C.blue else C.card, dp(18).toFloat())
    }

    private fun select(m: ArMode) {
        if (tabs[m.ordinal].isSelected) return
        highlight(m)
        onGl { mode = m; clear() }
    }

    // ----- Fil OpenGL -----

    private fun clear() {
        anchors.forEach { it.detach() }
        anchors.clear(); captured.clear()
        closed = false; height = null; sampling = false
        forget()
    }

    /** Retire tout de suite le résultat affiché, même si le suivi est perdu. */
    private fun forget() {
        stateKey = ""
        shown = null
        val n = anchors.size
        val c = closed
        runOnUiThread { result = null; pointCount = n; refresh(c, false) }
    }

    private fun undo() {
        when {
            sampling -> sampling = false
            height != null -> height = null
            closed -> closed = false
            anchors.isNotEmpty() -> { anchors.removeAt(anchors.size - 1).detach(); captured.removeAt(captured.size - 1) }
        }
        forget()
    }

    private fun tell(s: String) { notice = s; noticeFrames = 90 }

    private val needsOutline get() = mode == ArMode.SURFACE || mode == ArMode.VOLUME
    /** Le prochain appui mesure une hauteur par visée, sans surface à toucher. */
    private val aimingHeight get() = (mode == ArMode.HAUTEUR && anchors.size == 1 && height == null) ||
        (mode == ArMode.VOLUME && closed && height == null)

    private fun startCapture() {
        if (sampling) return
        val done = (mode == ArMode.DISTANCE && anchors.size >= 2) || (mode == ArMode.HAUTEUR && height != null) ||
            (mode == ArMode.VOLUME && height != null)
        if (done) clear()
        if (mode == ArMode.SURFACE && closed) { tell("Contour terminé : « Annuler » pour le rouvrir, « Effacer » pour recommencer."); return }
        samples.clear(); heights.clear()
        framesLeft = Sampling.NEEDED * 3
        sampling = true
    }

    private fun finishOutline() {
        if (!needsOutline || anchors.size < 3 || closed) return
        val shape = Spatial.polygon(positions()) ?: return
        when {
            shape.crossed -> tell("Le contour se croise : placez les points en faisant le tour.")
            mode == ArMode.VOLUME && !shape.horizontal -> tell("La base d'un volume doit être horizontale (sol, table).")
            else -> closed = true
        }
        stateKey = ""
    }

    private fun positions() = anchors.map { ArFrame.position(it.pose) }

    /** Hauteur visée depuis le point de base dont la verticale est la plus proche du rayon. */
    private fun aimedHeight(f: ArFrame): Pair<Int, HeightResult>? {
        val (origin, direction) = f.ray
        return positions().mapIndexedNotNull { i, p -> Spatial.height(p, origin, direction)?.let { i to it } }
            .minByOrNull { it.second.miss / it.second.range }
    }

    private fun collect(f: ArFrame) {
        framesLeft--
        if (aimingHeight) {
            val h = aimedHeight(f)
            if (h != null && h.second.aligned && abs(h.second.height) > 0.01) heights.add(h.first to h.second.height)
            if (heights.size >= Sampling.NEEDED) {
                sampling = false
                val base = heights.groupingBy { it.first }.eachCount().maxByOrNull { it.value }!!.key
                val v = heights.filter { it.first == base }.map { it.second }.sorted()
                val median = v[v.size / 2]
                val spread = v.map { abs(it - median) }.sorted()[(v.size - 1) * 4 / 5]
                if (v.size < Sampling.NEEDED * 2 / 3 || spread > maxOf(0.012, abs(median) * 0.012)) tell("Visée instable : tenez le téléphone immobile et recommencez.")
                else {
                    height = base to median
                    heightReliability = if (spread <= maxOf(0.006, abs(median) * 0.006)) Reliability.MOYENNE else Reliability.FAIBLE
                }
            } else if (framesLeft <= 0) { sampling = false; tell("Alignez le réticule à la verticale d'un point de base, puis recommencez.") }
        } else {
            f.aim?.let { samples.add(it) }
            if (samples.size >= Sampling.NEEDED || framesLeft <= 0) {
                sampling = false
                val c = Sampling.settle(samples)
                if (c == null) tell(if (samples.size < Sampling.NEEDED * 2 / 3) "Rien de repéré sous le réticule : balayez la surface puis recommencez."
                    else "Point instable : tenez le téléphone immobile et recommencez.")
                else {
                    val p = c.position
                    anchors.add(f.session.createAnchor(Pose.makeTranslation(p.x.toFloat(), p.y.toFloat(), p.z.toFloat())))
                    captured.add(c)
                }
            }
        }
        stateKey = ""
    }

    private fun compute(f: ArFrame): ArResult? {
        val p = positions()
        if (anchors.any { it.trackingState != TrackingState.TRACKING }) return null
        val points = Sampling.worst(captured.map { it.reliability() })
        val spread = captured.maxOfOrNull { it.spread } ?: 0.0
        val base = captured.joinToString("\n") {
            "Point : ${it.kind.label}, à ${Format.number(it.distance)} m, dispersion ${Format.number(it.spread * 1000)} mm"
        }
        fun len(v: Double) = Format.value(v, Dimension.LENGTH, unit)
        when (mode) {
            ArMode.DISTANCE -> {
                val end = if (p.size >= 2) p[1] else if (p.size == 1) f.aim?.position else null
                if (end == null) return null
                val d = p[0].distance(end)
                val dy = abs(end.y - p[0].y)
                return ArResult(d, Dimension.LENGTH, len(d),
                    "Écart vertical : ${len(dy)} · écart au sol : ${len(kotlin.math.sqrt(maxOf(0.0, d * d - dy * dy)))}\n$base",
                    points, if (d < 0.05) "Distance trop courte pour la RA : utilisez la règle virtuelle." else "", p.size >= 2)
            }
            ArMode.HAUTEUR -> {
                if (p.isEmpty()) return null
                val h = height?.second ?: aimedHeight(f)?.second?.takeIf { it.aligned }?.height ?: return null
                return ArResult(abs(h), Dimension.LENGTH, len(abs(h)), "Mesurée à la verticale du point de base, par visée du sommet.\n$base",
                    Sampling.worst(listOf(points, if (height != null) heightReliability else Reliability.MOYENNE)), "", height != null)
            }
            ArMode.SURFACE, ArMode.VOLUME -> {
                if (p.size < 3) return null
                val shape = Spatial.polygon(p) ?: return null
                val warning = if (shape.crossed) "Le contour se croise." else if (!shape.flat) "Les points ne sont pas sur un même plan." else ""
                val area = if (mode == ArMode.VOLUME) Spatial.groundArea(p) else shape.area
                val sides = "Périmètre : ${len(shape.perimeter)} · écart au plan : ${Format.number(shape.flatness * 100)} cm"
                val reliability = if (warning.isEmpty()) points else Reliability.FAIBLE
                if (mode == ArMode.SURFACE) {
                    val a = Format.value(area, Dimension.AREA, unit)
                    return ArResult(area, Dimension.AREA, a, "$sides\n$base", reliability, warning, closed)
                }
                if (!closed) return ArResult(area, Dimension.AREA, "Base : " + Format.value(area, Dimension.AREA, unit), sides, reliability, warning, false)
                val h = height?.second ?: aimedHeight(f)?.second?.takeIf { it.aligned }?.height ?: return null
                val v = area * abs(h)
                return ArResult(v, Dimension.VOLUME, Format.value(v, Dimension.VOLUME, unit),
                    "Base : ${Format.value(area, Dimension.AREA, unit)} × hauteur : ${len(abs(h))} (parois supposées verticales)\n$sides\nDispersion maximale des points : ${Format.number(spread * 1000)} mm",
                    Sampling.worst(listOf(reliability, if (height != null) heightReliability else Reliability.MOYENNE)), warning, height != null)
            }
        }
    }

    override fun onArFrame(f: ArFrame): Drawing {
        if (sampling && f.fresh) collect(f)
        if (noticeFrames > 0) noticeFrames--
        val p = positions()
        val screen = p.map { f.screen(it) }
        val lines = ArrayList<Pair<Pt, Pt>>()
        val labels = ArrayList<Pair<Pt, String>>()
        val dots = screen.filterNotNull().toMutableList()
        fun segment(a: V3, b: V3, label: Boolean = true) {
            val x = f.screen(a) ?: return
            val y = f.screen(b) ?: return
            lines.add(x to y)
            if (label) labels.add(Pt((x.x + y.x) / 2, (x.y + y.y) / 2) to Format.value(a.distance(b), Dimension.LENGTH, unit))
        }
        val aim = f.aim?.position
        when (mode) {
            ArMode.DISTANCE -> if (p.size >= 2) segment(p[0], p[1]) else if (p.size == 1 && aim != null) segment(p[0], aim)
            ArMode.HAUTEUR -> if (p.isNotEmpty()) {
                val h = height?.second ?: aimedHeight(f)?.second?.takeIf { it.aligned }?.height
                if (h != null) { val top = p[0] + V3(0.0, h, 0.0); segment(p[0], top); f.screen(top)?.let { dots.add(it) } }
            }
            ArMode.SURFACE, ArMode.VOLUME -> {
                for (i in 0 until p.size - 1) segment(p[i], p[i + 1])
                if (closed) segment(p.last(), p.first()) else if (p.isNotEmpty() && aim != null) segment(p.last(), aim)
                if (mode == ArMode.VOLUME && closed) {
                    val h = height?.second ?: aimedHeight(f)?.second?.takeIf { it.aligned }?.height
                    if (h != null) {
                        val top = p.map { it + V3(0.0, h, 0.0) }
                        for (i in p.indices) { segment(p[i], top[i], i == (height?.first ?: 0)); segment(top[i], top[(i + 1) % top.size], false) }
                    }
                }
            }
        }
        val r = compute(f)
        shown = r
        val key = "$mode ${p.size} $closed ${height != null} $sampling ${r?.summary} ${r?.details} ${r?.reliability} ${r?.warning}"
        if (key != stateKey) {
            stateKey = key
            val n = p.size
            val c = closed
            val busy = sampling
            runOnUiThread { result = r; pointCount = n; refresh(c, busy) }
        }
        return Drawing(lines, dots, labels, locked = if (aimingHeight) aimedHeight(f)?.second?.aligned == true else f.aim != null)
    }

    override fun onTrackingLost() {
        if (sampling) { sampling = false; tell("Suivi perdu : recommencez ce point.") }
    }

    override fun hint(f: ArFrame): String = when {
        sampling -> "Ne bougez plus…"
        noticeFrames > 0 -> notice
        aimingHeight -> "Visez le sommet, à la verticale d'un point de base, puis ●"
        height != null || (mode == ArMode.DISTANCE && anchors.size >= 2) -> "Terminé. ● commence une nouvelle mesure."
        closed -> "Contour terminé."
        f.aim == null -> "Balayez lentement la surface à mesurer."
        mode == ArMode.DISTANCE -> if (anchors.isEmpty()) "Visez le premier point puis ●" else "Visez le second point puis ●"
        mode == ArMode.HAUTEUR -> "Visez le pied de l'objet (sol) puis ●"
        else -> if (anchors.size < 3) "Visez un coin puis ● (${anchors.size}/3 au moins)" else "Ajoutez un coin ou « Terminer le contour »."
    }

    // ----- Fil principal -----

    private var lastClosed = false

    private fun refresh(isClosed: Boolean = lastClosed, busy: Boolean = false) {
        lastClosed = isClosed
        val r = result
        // Le texte déjà formaté dépend de l'unité : il est recalculé ici à partir de la valeur SI.
        value.text = if (r == null) "— ${unit.symbol}" else Format.value(r.si, r.dim, unit)
        detail.text = when {
            r == null -> "Touchez la valeur pour changer d'unité."
            !r.complete -> "Aperçu en direct"
            else -> "Estimation · fiabilité ${r.reliability.label}" + if (r.warning.isEmpty()) "" else " · ${r.warning}"
        }
        val outline = tabs.indexOfFirst { it.isSelected } >= 2
        close.visibility = if (outline) android.view.View.VISIBLE else android.view.View.GONE
        close.enable(outline && pointCount >= 3 && !isClosed && !busy)
        save.enable(r?.complete == true && !busy)
        check.enable(r?.complete == true && r.dim == Dimension.LENGTH && !busy)
    }

    private fun photo(bitmap: Bitmap): File {
        val f = File(cacheDir, "ar.jpg")
        FileOutputStream(f).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        return f
    }

    private fun store() {
        val r = result?.takeIf { it.complete } ?: return
        val label = tabs.first { it.isSelected }.text.toString()
        val chosen = unit
        takeSnapshot { bitmap ->
            if (isFinishing) return@takeSnapshot
            val file = try { photo(bitmap) } catch (e: Exception) { null }
            saveDialog(label, r.si, r.dim, chosen, "Réalité augmentée (ARCore)", Nature.ESTIMATION,
                "Fiabilité : ${r.reliability.label}\n" + (if (r.warning.isEmpty()) "" else "${r.warning}\n") + r.details, file)
        }
    }

    /** Compare la mesure à la longueur réelle : seule façon d'afficher une précision constatée. */
    private fun control() {
        val r = result?.takeIf { it.complete && it.dim == Dimension.LENGTH } ?: return
        val chosen = unit
        val truth = input("Longueur réelle (${chosen.symbol})", numeric = true)
        val box = column(note("Mesurée : ${Format.value(r.si, r.dim, chosen)}. Entrez la longueur vraie, relevée avec un mètre."), truth)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        android.app.AlertDialog.Builder(this).setTitle("Contrôle de précision").setView(box)
            .setPositiveButton("Comparer") { _, _ ->
                val v = Format.parse(truth.text.toString())
                if (v == null || v <= 0) { toast("Longueur invalide"); return@setPositiveButton }
                val si = chosen.toMeters(v)
                val error = Accuracy.error(r.si, si)
                val prefs = Prefs(this)
                if (abs(error) > 50) { alert("Écart anormal", "Plus de 50 % d'écart : vérifiez la valeur et l'unité. Ce contrôle n'est pas retenu."); return@setPositiveButton }
                prefs.accuracyErrors = prefs.accuracyErrors + error
                alert("Résultat du contrôle", "Écart de cette mesure : ${Format.number(abs(error))} % (${Format.value(abs(r.si - si), Dimension.LENGTH, chosen)}).\n\n" +
                    Accuracy.summary(prefs.accuracyErrors))
            }.setNegativeButton("Annuler", null).show()
    }
}
