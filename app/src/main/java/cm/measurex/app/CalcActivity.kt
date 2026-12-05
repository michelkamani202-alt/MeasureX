package cm.measurex.app

import android.app.Activity
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import cm.measurex.domain.*

class CalcActivity : Activity() {
    private val content by lazy { column() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = column()
        body.put(tabs(listOf("Géométrie", "Conversion", "Peinture", "Carrelage"), savedInstanceState?.getInt("tab") ?: 0) {
            tab = it
            content.removeAllViews()
            when (it) { 0 -> geometry(); 1 -> conversion(); 2 -> paint(); else -> tiles() }
        }, 0)
        body.put(content)
        screen("Calculer", body)
    }

    private var tab = 0

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
    }

    /** Zone de résultat + bouton d'enregistrement, effacés dès qu'une saisie change. */
    private inner class Result(host: LinearLayout) {
        val view: TextView = text("", 19f, C.yellow, true)
        private var action: (() -> Unit)? = null
        private val save = button("Enregistrer", C.green) { action?.invoke() }
        init { host.put(view, 12); host.put(save); save.enable(false) }
        fun show(s: String, onSave: (() -> Unit)?) { view.text = s; action = onSave; save.enable(onSave != null) }
        fun clear() = show("", null)
        fun watch(vararg fields: EditText) = fields.forEach {
            it.addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) = clear()
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            })
        }
        fun guard(block: () -> Unit) {
            try { block() } catch (e: IllegalArgumentException) { show(e.message ?: "Valeurs invalides", null) }
        }
    }

    private fun geometry() {
        val area = column()
        // Formes proposées selon la grandeur cherchée.
        val groups = listOf(Dimension.AREA, Dimension.VOLUME, Dimension.LENGTH)
        content.put(tabs(listOf("Surface", "Volume", "Périmètre")) { g ->
            area.removeAllViews()
            val shapes = Calculators.shapes.filter { s -> s.compute(List(s.fields.size) { 1.0 }).let { out -> out[0].dim == groups[g] || (groups[g] == Dimension.LENGTH && out.any { it.label == "Périmètre" }) } }
            val form = column()
            area.put(spinner(shapes.map { it.name }) { buildShape(form, shapes[it], groups[g]) }, 0)
            area.put(form, 0)
        }, 8)
        content.put(area, 6)
    }

    private fun buildShape(form: LinearLayout, shape: Shape, wanted: Dimension) {
        form.removeAllViews()
        var result: Result? = null
        val unit = unitSpinner(Prefs(this).unit) { result?.clear() }
        form.put(text("Unité des saisies et du résultat", 13f, C.muted))
        form.put(unit, 0)
        if (shape.name.startsWith("Rectangle") || shape.name.startsWith("Pavé")) form.put(RectangleSketch(this), 6, dp(96))
        val fields = shape.fields.map { form.put(input(it, "", true), 4) }
        form.put(note("Formule : ${shape.formula}"), 4)
        form.put(button("Calculer") {
            val raw = fields.map { it.positive() ?: return@button }
            val r = result!!
            r.guard {
                val u = unit.unit()
                val out = shape.compute(raw.map { u.toMeters(it) })
                val lines = "Résultat : " + out.joinToString("\n") { "${it.label} : ${Format.value(it.si, it.dim, u)}" }
                val inputs = shape.fields.zip(raw).joinToString(" ; ") { "${it.first} = ${Format.number(it.second)} ${u.symbol}" }
                val main = out.firstOrNull { wanted == Dimension.LENGTH && it.label == "Périmètre" } ?: out[0]
                r.show(lines) { saveDialog(main.label, main.si, main.dim, u, "${shape.name} : ${shape.formula}", Nature.SAISIE, "$inputs\n$lines") }
            }
        })
        result = Result(form)
        result.watch(*fields.toTypedArray())
    }

    private fun conversion() {
        var result: Result? = null
        val dims = listOf(Dimension.LENGTH, Dimension.AREA, Dimension.VOLUME)
        val dim = spinner(listOf("Longueur", "Surface", "Volume")) { result?.clear() }
        val from = unitSpinner(LengthUnit.M) { result?.clear() }
        val to = unitSpinner(LengthUnit.CM) { result?.clear() }
        content.put(dim, 0)
        val v = content.put(input("Valeur à convertir", "", true))
        content.put(text("De", 13f, C.muted)); content.put(from, 0)
        content.put(text("Vers", 13f, C.muted)); content.put(to, 0)
        content.put(button("Convertir") {
            val x = v.nonNegative() ?: return@button
            val d = dims[dim.selectedItemPosition]
            val si = d.toSi(x, from.unit())
            val s = "${Format.number(x)} ${d.symbol(from.unit())} = ${Format.value(si, d, to.unit())}"
            result!!.show(s) { saveDialog("Conversion", si, d, to.unit(), "Conversion d'unités", Nature.SAISIE, s) }
        })
        result = Result(content)
        result.watch(v)
    }

    private fun field(label: String, value: String = ""): EditText {
        content.put(text(label, 13f, C.muted), 6)
        return content.put(input(label, value, true), 0)
    }

    private fun paint() {
        val wall = field("Surface des murs (m²)")
        val open = field("Portes et fenêtres à déduire (m²)", "0")
        val coats = field("Nombre de couches", "2")
        val cover = field("Rendement indiqué sur le pot (m² par litre)")
        val margin = field("Marge de sécurité (%)", "10")
        var result: Result? = null
        content.put(button("Calculer") {
            val w = wall.positive() ?: return@button
            val o = open.nonNegative() ?: return@button
            val n = coats.positive() ?: return@button
            val c = cover.positive() ?: return@button
            val m = margin.nonNegative() ?: return@button
            val r = result!!
            r.guard {
                require(n == Math.floor(n)) { "Le nombre de couches doit être entier." }
                val litres = Calculators.paintLiters(w, o, n.toInt(), c, m)
                val s = "Peinture : environ ${Format.number(litres)} L"
                val d = "Surface ${Format.number(w)} m² moins ${Format.number(o)} m² ; ${n.toInt()} couche(s) ; ${Format.number(c)} m²/L ; marge ${Format.number(m)} %"
                r.show(s) { saveNumber("Peinture", "${Format.number(litres)} L", "L", d) }
            }
        })
        result = Result(content)
        result.watch(wall, open, coats, cover, margin)
    }

    private fun tiles() {
        val area = field("Surface à carreler (m²)")
        val tl = field("Longueur d'un carreau (cm)")
        val tw = field("Largeur d'un carreau (cm)")
        val waste = field("Marge pour chutes et casse (%)", "10")
        var result: Result? = null
        content.put(button("Calculer") {
            val a = area.positive() ?: return@button
            val l = tl.positive() ?: return@button
            val w = tw.positive() ?: return@button
            val m = waste.nonNegative() ?: return@button
            val r = result!!
            r.guard {
                val n = Calculators.tileCount(a, l / 100, w / 100, m)
                val d = "Surface ${Format.number(a)} m² ; carreau ${Format.number(l)} × ${Format.number(w)} cm ; marge ${Format.number(m)} % ; joints non pris en compte"
                r.show("Carreaux : environ $n") { saveNumber("Carrelage", "$n carreaux", "carreaux", d) }
            }
        })
        result = Result(content)
        result.watch(area, tl, tw, waste)
    }

    private fun saveNumber(type: String, value: String, unit: String, details: String) {
        val title = input("Titre", type)
        val box = column(note(value), title)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        android.app.AlertDialog.Builder(this).setTitle("Enregistrer dans l'historique").setView(box)
            .setPositiveButton("Enregistrer") { _, _ ->
                Db.of(this).insert(Record(type = type, title = title.text.toString().trim().ifEmpty { type }, value = value,
                    unit = unit, method = "Estimation de quantité à partir de valeurs saisies", nature = Nature.ESTIMATION, details = details))
                toast("Enregistré dans l'historique")
            }.setNegativeButton("Annuler", null).show()
    }
}

/** Schéma d'un rectangle, longueur L et largeur l. */
private class RectangleSketch(context: android.content.Context) : android.view.View(context) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    init { contentDescription = "Schéma : longueur L, largeur l" }
    override fun onDraw(canvas: android.graphics.Canvas) {
        val d = resources.displayMetrics.density
        val w = minOf(width * 0.6f, 220 * d)
        val left = (width - w) / 2
        paint.style = android.graphics.Paint.Style.STROKE
        paint.strokeWidth = 2 * d
        paint.color = C.cyan
        canvas.drawRect(left, 24 * d, left + w, height - 8 * d, paint)
        paint.style = android.graphics.Paint.Style.FILL
        paint.textSize = 15 * d
        paint.color = android.graphics.Color.WHITE
        canvas.drawText("L", width / 2f, 16 * d, paint)
        canvas.drawText("l", left - 16 * d, height / 2f + 12 * d, paint)
        canvas.drawText("l", left + w + 10 * d, height / 2f + 12 * d, paint)
    }
}
