package cm.measurex.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import cm.measurex.domain.*
import java.io.File

/** Donne l'échelle d'une photo à partir d'une référence placée à la même distance que la personne. */
class ScaleActivity : Activity() {
    private lateinit var view: MarkView
    private lateinit var info: android.widget.TextView
    private lateinit var length: android.widget.EditText
    private lateinit var unit: android.widget.Spinner
    private lateinit var use: android.widget.Button
    private lateinit var person: Pose

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val j = intent.getDoubleArrayExtra("joints")
        if (j == null || j.size != 99) { finish(); return }
        person = Pose((0 until 33).map { Joint(Pt(j[3 * it], j[3 * it + 1]), j[3 * it + 2]) },
            intent.getDoubleExtra("width", 0.0), intent.getDoubleExtra("height", 0.0))
        val number = intent.getIntExtra("number", 1)
        view = MarkView(this) { refresh() }
        view.referenceCount = 2
        view.targetMax = 2
        person.bounds()?.let { b -> view.frame = floatArrayOf(b[0].toFloat(), b[1].toFloat(), b[2].toFloat(), b[3].toFloat()) }
        view.frameLabel = "Personne $number"
        info = note("Chargement de la photo…")
        length = input("Longueur réelle de la référence", "", true)
        unit = unitSpinner(LengthUnit.CM) { refresh() }
        use = button("Utiliser cette échelle", C.green) { done() }
        length.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        val panel = column()
        panel.setPadding(dp(12), 0, dp(12), dp(16))
        panel.put(info, 6)
        panel.put(length); panel.put(text("Unité de la référence", 13f, C.muted), 4); panel.put(unit, 0)
        panel.put(row(button("Annuler un point", C.card) { view.undo() }, use))
        panel.put(note("La référence (porte, mètre, bâton de longueur connue) doit être à côté de la personne, à la même distance " +
            "de l'appareil. Sinon le résultat est faux."), 10)
        val root = column()
        root.addView(view, LinearLayout.LayoutParams(MATCH, 0, 1.4f))
        root.addView(ScrollView(this).apply { addView(panel) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        screen("Échelle de la photo", root, false)
        savedInstanceState?.let { unit.setSelection(it.getInt("unit")); length.setText(it.getString("length") ?: "") }
        use.enable(false)
        val file = File(cacheDir, File(intent.getStringExtra("file") ?: "").name)
        Thread {
            val bmp = try { decodeUpright(file, 2048) } catch (e: Throwable) { null }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (bmp == null) { toast("Photo indisponible"); finish(); return@runOnUiThread }
                view.bitmap = bmp
                savedInstanceState?.let { restore(it.getDoubleArray("reference"), view.reference); restore(it.getDoubleArray("target"), view.target) }
                refresh()
            }
        }.start()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (!::view.isInitialized) return
        fun pack(l: List<Pt>) = DoubleArray(l.size * 2) { if (it % 2 == 0) l[it / 2].x else l[it / 2].y }
        outState.putDoubleArray("reference", pack(view.reference))
        outState.putDoubleArray("target", pack(view.target))
        outState.putString("length", length.text.toString())
        outState.putInt("unit", unit.selectedItemPosition)
    }

    private fun restore(values: DoubleArray?, into: MutableList<Pt>) {
        if (values == null) return
        into.clear()
        for (i in 0 until values.size / 2) into.add(Pt(values[2 * i], values[2 * i + 1]))
        view.invalidate()
    }

    /** Une référence trop courte sur la photo amplifie fortement les erreurs de pointage. */
    private fun referencePx(): Double? {
        val b = view.bitmap ?: return null
        if (view.reference.size < 2) return null
        val px = view.reference[0].distanceTo(view.reference[1])
        return if (px < 0.1 * Math.max(b.width, b.height)) null else px
    }

    private fun pxPerM(): Double? {
        val l = Format.parse(length.text.toString()) ?: return null
        val px = referencePx() ?: return null
        return if (l <= 0) null else px / unit.unit().toMeters(l)
    }

    private fun heightPx(): Double? =
        if (view.target.size == 2 && Posture.enclosesPerson(person, view.target[0], view.target[1])) view.target[0].distanceTo(view.target[1]) else null

    private fun refresh() {
        if (!::use.isInitialized || view.bitmap == null) return
        val s = pxPerM()
        use.enable(s != null && (view.target.isEmpty() || heightPx() != null))
        info.text = when {
            view.reference.size < 2 -> "1. Touchez les 2 extrémités d'un objet de longueur connue (${view.reference.size}/2)."
            referencePx() == null -> "Référence trop courte sur la photo (moins d'un dixième de l'image) : choisissez un objet plus long."
            s == null -> "2. Saisissez sa longueur réelle."
            view.target.isEmpty() -> "Facultatif, pour la taille : touchez le sommet de la tête puis le sol entre les pieds de la personne encadrée."
            view.target.size == 1 -> "Touchez maintenant le sol entre les pieds."
            heightPx() == null -> "Ces points n'encadrent pas la personne désignée (tête et sol, pieds visibles). Ajustez-les ou annulez-les."
            else -> Posture.heightLine(heightPx()!! / s)
        }
    }

    private fun done() {
        val s = pxPerM() ?: return
        setResult(RESULT_OK, Intent().putExtra("pxPerM", s).putExtra("heightPx", heightPx() ?: 0.0))
        finish()
    }
}
