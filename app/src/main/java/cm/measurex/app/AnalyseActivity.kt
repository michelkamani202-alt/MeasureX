package cm.measurex.app

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import cm.measurex.domain.*
import org.json.JSONObject

private const val DISCLAIMER = "Analyse indicative et non médicale : ce n'est ni un diagnostic ni un conseil de santé. " +
    "Les angles sont ceux visibles sur la photo ; ils dépendent de la tenue du téléphone et de l'angle de prise de vue."

/** Points clés du corps et description de la posture visible sur une photo. */
class AnalyseActivity : VisionActivity() {
    override val fileName = "analyse"
    override val page = "posture.html"
    private lateinit var result: android.widget.TextView
    private lateinit var report: android.widget.TextView
    private lateinit var next: android.widget.Button
    private lateinit var size: android.widget.Button
    private lateinit var save: android.widget.Button
    private var persons = 0
    private var poses: List<Pose> = emptyList()
    private var selected = 0
    /** Échelle saisie : valable pour la photo en cours et la seule personne choisie. */
    private var pxPerM = 0.0
    private var heightPx = 0.0
    private var scaledPerson = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.let {
            selected = it.getInt("selected")
            pxPerM = it.getDouble("pxPerM")
            heightPx = it.getDouble("heightPx")
            scaledPerson = it.getInt("scaledPerson", -1)
        }
        setUp("Analyser", "Photographiez la personne en entier, debout, de face, avec son accord.", savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("selected", selected)
        outState.putDouble("pxPerM", pxPerM)
        outState.putDouble("heightPx", heightPx)
        outState.putInt("scaledPerson", scaledPerson)
    }

    override fun buildPanel(panel: LinearLayout) {
        result = text("", 19f, C.yellow, true)
        report = text("", 15f)
        next = button("Personne suivante", C.card) { selected = (selected + 1) % poses.size; web.evaluateJavascript("window.select && window.select($selected)", null); show() }
        size = button("Estimer des dimensions", C.card) { askScale() }
        save = button("Enregistrer", C.green) { store() }
        panel.put(result); panel.put(info, 4)
        panel.put(next, 8)
        panel.put(report, 8)
        panel.put(row(size, save))
        panel.put(note(DISCLAIMER + " La photo analysée est effacée en quittant cet écran, sauf si vous choisissez de la conserver."), 8)
    }

    private fun askScale() {
        val p = poses.getOrNull(selected) ?: return
        val joints = DoubleArray(99) { val j = p.joints[it / 3]; when (it % 3) { 0 -> j.p.x; 1 -> j.p.y; else -> j.visibility } }
        startActivityForResult(Intent(this, ScaleActivity::class.java).putExtra("file", viewFile.name).putExtra("joints", joints)
            .putExtra("width", p.width).putExtra("height", p.height).putExtra("number", selected + 1), 10)
    }

    override fun onPhoto() {
        selected = 0; pxPerM = 0.0; heightPx = 0.0; scaledPerson = -1
        super.onPhoto()
    }

    override fun reset() {
        persons = 0
        poses = emptyList()
        result.text = ""
        report.text = ""
        next.visibility = android.view.View.GONE
        size.enable(false)
        save.enable(false)
    }

    override fun onJson(json: String): Boolean {
        try {
            val o = JSONObject(json)
            val w = o.getDouble("width")
            val h = o.getDouble("height")
            val a = o.getJSONArray("poses")
            val list = (0 until a.length()).map { i ->
                val q = a.getJSONArray(i)
                Pose((0 until q.length()).map { j -> q.getJSONArray(j).let { Joint(Pt(it.getDouble(0), it.getDouble(1)), it.getDouble(2)) } }, w, h)
            }
            persons = o.getInt("persons")
            poses = list
        } catch (e: org.json.JSONException) { return false } catch (e: IllegalArgumentException) { return false }
        if (selected >= poses.size) selected = 0
        if (selected != 0) web.evaluateJavascript("window.select && window.select($selected)", null)
        show()
        return true
    }

    private fun lines(): List<String> {
        val p = poses[selected]
        val out = ArrayList(Posture.report(p))
        if (pxPerM > 0 && scaledPerson == selected) out.addAll(Posture.dimensions(p, pxPerM, if (heightPx > 0) heightPx else null))
        return out
    }

    private fun summary() = (if (persons == 1) "1 personne détectée" else "$persons personnes détectées") +
        ", posture analysée : ${poses.size}"

    private fun show() {
        if (persons == 0) {
            result.text = "Aucune personne détectée"
            info.text = "Cadrez la personne en entier, bien éclairée."
            return
        }
        result.text = summary()
        if (poses.isEmpty()) {
            info.text = "Les points du corps n'ont pas pu être placés : personne trop petite, masquée ou mal cadrée. Rapprochez-vous."
            save.enable(true)
            return
        }
        next.visibility = if (poses.size > 1) android.view.View.VISIBLE else android.view.View.GONE
        next.text = "Personne suivante (${selected + 1}/${poses.size})"
        info.text = "Estimation par un modèle. Vérifiez que les points tombent bien sur le corps."
        report.text = lines().joinToString("\n") { "• $it" }
        size.enable(true)
        save.enable(true)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != 10) { super.onActivityResult(requestCode, resultCode, data); return }
        if (resultCode != RESULT_OK || data == null) return
        pxPerM = data.getDoubleExtra("pxPerM", 0.0)
        heightPx = data.getDoubleExtra("heightPx", 0.0)
        scaledPerson = selected
        if (poses.isNotEmpty()) show()
    }

    private fun store() {
        val details = if (poses.isEmpty()) "" else (if (poses.size > 1) "Personne ${selected + 1}\n" else "") + lines().joinToString("\n")
        saveDialog("Analyse de posture", 0.0, Dimension.NONE, Prefs(this).unit, "Points du corps estimés par modèle (BlazePose, MediaPipe)",
            Nature.ESTIMATION, (details + "\n" + DISCLAIMER).trim(), viewFile, summary())
    }
}
