package cm.measurex.app

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.SeekBar
import cm.measurex.domain.*
import org.json.JSONArray
import java.io.File

/** Détection d'objets et de personnes sur photo. */
class RecognizeActivity : VisionActivity() {
    override val fileName = "reco"
    override val page = "index.html"
    private lateinit var result: android.widget.TextView
    private lateinit var save: android.widget.Button
    private lateinit var measure: android.widget.Button
    private var found: List<Detection> = emptyList()
    private var threshold = 50

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        threshold = savedInstanceState?.getInt("threshold", 50) ?: Prefs(this).minScore
        setUp("Reconnaître", "Prenez ou choisissez une photo. L'analyse se fait sur le téléphone.", savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("threshold", threshold)
    }

    override fun buildPanel(panel: LinearLayout) {
        result = text("", 19f, C.yellow, true)
        save = button("Enregistrer", C.green) { store() }
        measure = button("Mesurer sur cette photo", C.card) {
            try {
                photoFile.copyTo(File(cacheDir, "photo.jpg"), true)
                open<PhotoActivity> { putExtra("load", true) }
            } catch (e: Exception) { alert("Photo indisponible", e.message ?: "") }
        }
        val label = text("Score minimal : $threshold %", 13f, C.muted)
        val seek = SeekBar(this).apply { max = 12; progress = (threshold - 30) / 5; contentDescription = "Score minimal affiché" }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                threshold = 30 + p * 5
                label.text = "Score minimal : $threshold %"
                if (fromUser && viewFile.exists()) web.evaluateJavascript("window.setMin && window.setMin(${threshold / 100.0})", null)
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        panel.put(result); panel.put(info, 4)
        panel.put(label, 10); panel.put(seek, 0)
        panel.put(row(measure, save))
        panel.put(note("Le modèle ne connaît que 80 catégories courantes (personnes, animaux, véhicules, meubles, appareils…). " +
            "Les portes et les fenêtres n'en font pas partie. Un score élevé n'est pas une certitude."), 8)
    }

    override fun pageQuery() = "&min=${threshold / 100.0}"

    override fun reset() {
        found = emptyList()
        result.text = ""
        save.enable(false)
        measure.enable(viewFile.exists() && photoFile.exists())
    }

    override fun onPrepared() = measure.enable(true)

    override fun onJson(json: String): Boolean {
        val list = try {
            val a = JSONArray(json)
            (0 until a.length()).map { a.getJSONObject(it).let { o -> Detection(o.getString("nom"), o.getDouble("score")) } }
        } catch (e: org.json.JSONException) { return false }
        found = list
        result.text = Detections.summary(list)
        info.text = if (list.isEmpty()) "Rapprochez-vous, éclairez la scène ou baissez le score minimal."
        else "Personnes détectées : ${Detections.persons(list)}. Résultat estimé par un modèle."
        save.enable(true)
        return true
    }

    private fun store() {
        val summary = Detections.summary(found)
        saveDialog("Reconnaissance", 0.0, Dimension.NONE, Prefs(this).unit, "Détection d'objets par modèle (SSD MobileNet V2 COCO)",
            Nature.ESTIMATION, "Score minimal : $threshold %\n${Detections.details(found)}", viewFile, summary)
    }
}
