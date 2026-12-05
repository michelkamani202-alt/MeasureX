package cm.measurex.app

import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import cm.measurex.domain.*
import java.io.File

/** Photo avec points déplaçables et loupe. Les points sont en pixels de l'image. */
class MarkView(context: Context, private val onChange: () -> Unit) : View(context) {
    var bitmap: Bitmap? = null
        set(v) { field = v; reference.clear(); target.clear(); invalidate() }
    val reference = ArrayList<Pt>()
    val target = ArrayList<Pt>()
    var referenceCount = 2
    var targetMax = 2
    var closed = false
    /** Cadre facultatif [gauche, haut, droite, bas] en pixels image, pour désigner une zone. */
    var frame: FloatArray? = null
    var frameLabel = ""
    private var dragging = -1
    private var dragList: ArrayList<Pt>? = null
    private val matrixFit = Matrix()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private fun fit() {
        val b = bitmap ?: return
        matrixFit.setRectToRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()),
            RectF(0f, 0f, width.toFloat(), height.toFloat()), Matrix.ScaleToFit.CENTER)
    }

    private fun toScreen(p: Pt): FloatArray = floatArrayOf(p.x.toFloat(), p.y.toFloat()).also { matrixFit.mapPoints(it) }

    private fun toImage(x: Float, y: Float): Pt {
        val b = bitmap!!
        val inv = Matrix()
        matrixFit.invert(inv)
        val a = floatArrayOf(x, y)
        inv.mapPoints(a)
        return Pt(a[0].toDouble().coerceIn(0.0, b.width.toDouble()), a[1].toDouble().coerceIn(0.0, b.height.toDouble()))
    }

    /** Taille d'un pixel écran exprimée en pixels image. */
    fun imagePxPerScreenPx(): Double {
        val v = FloatArray(9)
        matrixFit.getValues(v)
        return if (v[Matrix.MSCALE_X] > 0) 1.0 / v[Matrix.MSCALE_X] else 1.0
    }

    fun undo() {
        if (target.isNotEmpty()) target.removeAt(target.size - 1)
        else if (reference.isNotEmpty()) reference.removeAt(reference.size - 1)
        invalidate(); onChange()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bitmap == null) return false
        fit()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                var best = context.dp(28).toDouble()
                dragging = -1
                for (list in listOf(target, reference)) list.forEachIndexed { i, p ->
                    val s = toScreen(p)
                    val d = Math.hypot((s[0] - e.x).toDouble(), (s[1] - e.y).toDouble())
                    if (d < best) { best = d; dragging = i; dragList = list }
                }
                if (dragging < 0) {
                    val list = if (reference.size < referenceCount) reference else target
                    if (list === target && target.size >= targetMax) {
                        if (targetMax == 2) target.clear() else { context.toast("Nombre maximal de points atteint"); return false }
                    }
                    list.add(toImage(e.x, e.y))
                    dragList = list
                    dragging = list.size - 1
                }
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if (dragging >= 0) dragList!![dragging] = toImage(e.x, e.y)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = -1
        }
        invalidate(); onChange()
        return true
    }

    private fun drawShape(c: Canvas, pts: List<Pt>, color: Int, close: Boolean) {
        paint.color = color
        paint.strokeWidth = context.dp(2).toFloat()
        val s = pts.map { toScreen(it) }
        for (i in 1 until s.size) c.drawLine(s[i - 1][0], s[i - 1][1], s[i][0], s[i][1], paint)
        if (close && s.size > 2) c.drawLine(s.last()[0], s.last()[1], s[0][0], s[0][1], paint)
        s.forEachIndexed { i, p ->
            paint.style = Paint.Style.STROKE
            c.drawCircle(p[0], p[1], context.dp(9).toFloat(), paint)
            paint.style = Paint.Style.FILL
            c.drawCircle(p[0], p[1], context.dp(2).toFloat(), paint)
            paint.textSize = context.dp(14).toFloat()
            c.drawText("${i + 1}", p[0] + context.dp(11), p[1] - context.dp(7), paint)
        }
    }

    override fun onDraw(c: Canvas) {
        val b = bitmap ?: return
        fit()
        c.drawBitmap(b, matrixFit, paint.apply { color = Color.WHITE; isFilterBitmap = true })
        frame?.let { f ->
            val r = RectF(f[0], f[1], f[2], f[3]).also { matrixFit.mapRect(it) }
            paint.color = C.cyan; paint.style = Paint.Style.STROKE; paint.strokeWidth = context.dp(1).toFloat()
            c.drawRect(r, paint)
            paint.style = Paint.Style.FILL; paint.textSize = context.dp(14).toFloat()
            c.drawText(frameLabel, r.left, Math.max(r.top - context.dp(4), context.dp(14).toFloat()), paint)
        }
        drawShape(c, reference, C.cyan, referenceCount == 4 && reference.size == 4)
        drawShape(c, target, C.yellow, closed)
        val list = dragList
        if (dragging >= 0 && list != null && dragging < list.size) {
            // Loupe placée du côté opposé au doigt.
            val p = list[dragging]
            val s = toScreen(p)
            val r = context.dp(60).toFloat()
            val cx = if (s[0] < width / 2) width - r - 8 else r + 8
            val cy = r + 8
            c.save()
            c.clipPath(Path().apply { addCircle(cx, cy, r, Path.Direction.CW) })
            c.drawColor(Color.BLACK)
            val m = Matrix(matrixFit)
            m.postTranslate(-s[0], -s[1]); m.postScale(3f, 3f); m.postTranslate(cx, cy)
            c.drawBitmap(b, m, paint)
            paint.color = C.yellow; paint.strokeWidth = 2f
            c.drawLine(cx - r, cy, cx + r, cy, paint); c.drawLine(cx, cy - r, cx, cy + r, paint)
            c.restore()
        }
    }
}

class PhotoActivity : PhotoSource() {
    private lateinit var view: MarkView
    private lateinit var info: android.widget.TextView
    private lateinit var result: android.widget.TextView
    private lateinit var refW: android.widget.EditText
    private lateinit var refH: android.widget.EditText
    private lateinit var refUnit: android.widget.Spinner
    private lateinit var outUnit: android.widget.Spinner
    private lateinit var save: android.widget.Button
    private var kind = 0      // 0 : longueur à 2 points, 1 : rectangle
    private var mode = 0      // voir [modes]
    private val modes = listOf("Distance", "Longueur", "Largeur", "Hauteur", "Surface et périmètre")
    private var pending: Triple<Double, Dimension, String>? = null
    private var loadId = 0

    override val photoFile get() = File(cacheDir, "photo.jpg")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = MarkView(this) { refresh() }
        info = note("")
        result = text("", 20f, C.yellow, true)
        val prefs = Prefs(this)
        refW = input("Longueur réelle de la référence", "", true)
        refH = input("Hauteur de la référence", "", true)
        refUnit = unitSpinner(LengthUnit.CM) { refresh() }
        outUnit = unitSpinner(prefs.unit) { refresh() }
        val heightRow = column(refH)
        val presets = spinner(listOf("Rectangle : saisie libre", "Feuille A4 en portrait", "Feuille A4 en paysage", "Carte bancaire en paysage")) {
            val v = when (it) { 1 -> 21.0 to 29.7; 2 -> 29.7 to 21.0; 3 -> 8.56 to 5.398; else -> null }
            if (v != null) {
                refUnit.setSelection(LengthUnit.CM.ordinal)
                refW.setText(Format.number(v.first)); refH.setText(Format.number(v.second))
            }
        }
        val kinds = spinner(listOf("Référence : une longueur (2 points)", "Référence : un rectangle (4 coins, corrige la perspective)")) {
            if (it != kind) { kind = it; view.reference.clear(); view.target.clear() }
            view.referenceCount = if (it == 0) 2 else 4
            heightRow.visibility = if (it == 1) View.VISIBLE else View.GONE
            presets.visibility = if (it == 1) View.VISIBLE else View.GONE
            refW.hint = if (it == 0) "Longueur réelle de la référence" else "Largeur (côté entre les coins 1 et 2)"
            view.invalidate(); refresh()
        }
        val what = spinner(modes) {
            mode = it
            view.closed = it == 4
            view.targetMax = if (it == 4) 20 else 2
            if (it != 4) while (view.target.size > 2) view.target.removeAt(view.target.size - 1)
            view.invalidate(); refresh()
        }
        for (f in listOf(refW, refH)) f.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        save = button("Enregistrer", C.green) { store() }

        val panel = column()
        panel.setPadding(dp(12), 0, dp(12), dp(16))
        panel.put(row(button("Prendre une photo") { takePhoto() }, button("Galerie", C.card) { pick() }), 6)
        panel.put(info)
        panel.put(result, 4)
        panel.put(row(button("Annuler un point", C.card) { view.undo() }, save))
        panel.put(kinds); panel.put(presets, 0); panel.put(refW, 0); panel.put(heightRow, 0)
        panel.put(text("Unité de la référence", 13f, C.muted), 4); panel.put(refUnit, 0)
        panel.put(text("À mesurer", 13f, C.muted), 4); panel.put(what, 0)
        panel.put(text("Unité du résultat", 13f, C.muted), 4); panel.put(outUnit, 0)
        panel.put(note("La référence et l'objet doivent être sur le même plan (même mur, même table). " +
            "Avec 2 points, photographiez bien en face. Évitez le grand angle et les bords de l'image."), 10)

        val root = column()
        root.addView(view, LinearLayout.LayoutParams(MATCH, 0, 1.25f))
        root.addView(ScrollView(this).apply { addView(panel) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        screen("Mesure sur photo", root, false)
        if ((savedInstanceState != null || intent.getBooleanExtra("load", false)) && photoFile.exists()) load()
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("alive", true)
    }

    private fun refresh() {
        if (!::save.isInitialized) return
        pending = null
        result.text = ""
        save.enable(false)
        val need = view.referenceCount
        if (view.bitmap == null) { info.text = "1. Prenez ou choisissez une photo contenant un objet de taille connue."; return }
        if (view.reference.size < need) {
            info.text = if (need == 2) "2. Touchez les 2 extrémités de la référence (${view.reference.size}/2). Glissez pour ajuster."
            else "2. Touchez les 4 coins : haut gauche, haut droit, bas droit, bas gauche (${view.reference.size}/4)."
            return
        }
        val w = Format.parse(refW.text.toString())
        val h = Format.parse(refH.text.toString())
        if (w == null || w <= 0 || (need == 4 && (h == null || h <= 0))) { info.text = "3. Saisissez les dimensions réelles de la référence."; return }
        val min = if (mode == 4) 3 else 2
        if (view.target.size < min) { info.text = "4. Touchez les points à mesurer (${view.target.size}/$min minimum)."; return }
        val ru = refUnit.unit()
        val u = outUnit.unit()
        val area = mode == 4
        if (area && PlaneMeasure.selfIntersects(view.target)) { info.text = "Le contour se croise : placez les points en suivant le bord."; return }
        // points = référence puis cibles, pour estimer la sensibilité au pointage
        fun mapped(all: List<Pt>): List<Pt> {
            val ref = all.subList(0, need)
            val m = if (need == 2) PlaneMeasure.scale(ref[0], ref[1], ru.toMeters(w))
            else PlaneMeasure.rectangle(ref, ru.toMeters(w), ru.toMeters(h!!))
            return all.subList(need, all.size).map { m.map(it) }
        }
        val main: (List<Pt>) -> Double = { if (area) PlaneMeasure.area(mapped(it)) else PlaneMeasure.length(mapped(it)) }
        try {
            val all = view.reference + view.target
            val si = main(all)
            val dim = if (area) Dimension.AREA else Dimension.LENGTH
            val sens = PlaneMeasure.sensitivity(all, 3 * view.imagePxPerScreenPx(), main)
            val lines = ArrayList<String>()
            if (area) lines.add("Périmètre : " + Format.value(PlaneMeasure.perimeter(mapped(all)), Dimension.LENGTH, u))
            lines.add(if (sens == null) "Sensibilité au pointage : instable, élargissez la référence."
            else "Sensibilité au pointage : ± ${Format.value(sens, dim, u)} (hors erreurs d'objectif et de plan)")
            val first = view.reference[0].distanceTo(view.reference[1])
            if (first < 0.1 * Math.max(view.bitmap!!.width, view.bitmap!!.height)) lines.add("Référence petite sur la photo : fiabilité faible.")
            result.text = "Estimation : " + Format.value(si, dim, u)
            info.text = lines.joinToString("\n")
            val method = if (need == 2) "Photo, référence 2 points" else "Photo, référence rectangulaire (perspective corrigée)"
            lines.add("Référence : " + Format.number(w) + (if (need == 4) " × " + Format.number(h!!) else "") + " " + ru.symbol)
            pending = Triple(si, dim, method + "\n" + lines.joinToString("\n"))
            save.enable(true)
        } catch (e: IllegalArgumentException) {
            info.text = e.message
        }
    }

    private fun store() {
        val p = pending ?: return
        saveDialog(modes[mode], p.first, p.second, outUnit.unit(), p.third.substringBefore('\n'),
            Nature.ESTIMATION, p.third.substringAfter('\n'), photoFile)
    }

    override fun onPhoto() = load()

    /** Charge l'image réduite à 2048 px au plus et redressée selon ses données EXIF. */
    private fun load() {
        info.text = "Chargement de la photo…"
        val id = ++loadId
        Thread {
            val bmp = try { decodeUpright(photoFile, 2048) } catch (e: Throwable) { null }
            runOnUiThread {
                if (isDestroyed || id != loadId) return@runOnUiThread
                if (bmp == null) alert("Image illisible", "Ce fichier ne peut pas être affiché.")
                view.bitmap = bmp
                refresh()
            }
        }.start()
    }
}
