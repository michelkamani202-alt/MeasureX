package cm.measurex.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import cm.measurex.domain.*
import java.io.File

/** Paramètres : page principale (extra « page » absent) et sous-pages. */
class SettingsActivity : Activity() {
    private val page get() = intent.getStringExtra("page")

    override fun onResume() {
        super.onResume()
        val prefs = Prefs(this)
        val body = column()
        when (page) {
            "calibration" -> calibration(body, prefs)
            "camera" -> camera(body, prefs)
            "processing" -> processing(body, prefs)
            "data" -> data(body)
            "privacy" -> privacy(body)
            else -> return main(body, prefs)
        }
        screen(mapOf("calibration" to "Calibration", "camera" to "Préférences caméra", "processing" to "Paramètres de traitement",
            "data" to "Gestion des données", "privacy" to "Sécurité et confidentialité").getValue(page!!), body)
    }

    private fun main(body: LinearLayout, prefs: Prefs) {
        val (arState, possible) = ArSupport.state(this)
        body.put(text("Mode de fonctionnement", 16f, bold = true), 4)
        val modeNote = note("ARCore : $arState")
        body.put(tabs(listOf("Standard", "Avancé"), if (prefs.advanced && possible) 1 else 0) {
            if (possible) prefs.advanced = it == 1
            else if (it == 1) modeNote.text = "Le mode Avancé n'est pas possible sur ce téléphone (ARCore : $arState)."
        }, 6)
        body.put(modeNote, 4)
        body.put(text("Unités de mesure", 16f, bold = true), 14)
        body.put(unitSpinner(prefs.unit) { prefs.unit = it }, 0)
        fun entry(label: String, target: String) = body.put(button("$label   ›", C.card) { open<SettingsActivity> { putExtra("page", target) } }, 8)
        entry("Calibration et précision", "calibration")
        entry("Préférences caméra", "camera")
        entry("Paramètres de traitement", "processing")
        entry("Gestion des données", "data")
        entry("Sécurité et confidentialité", "privacy")
        body.put(button("Capacités de ce téléphone   ›", C.card) { open<InfoActivity> { putExtra("page", "device") } }, 8)
        body.put(button("À propos de MEASUREX AI   ›", C.card) { open<InfoActivity> { putExtra("page", "about") } }, 8)
        body.setPadding(dp(16), dp(4), dp(16), dp(24))
        val root = column(text("Paramètres", 20f, bold = true).apply { setPadding(dp(16), dp(14), dp(16), dp(10)) })
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(bottomNav(2))
        setContentView(root)
    }

    private fun calibration(body: LinearLayout, prefs: Prefs) {
        body.put(card(text("Précision constatée en réalité augmentée", 16f, bold = true), note(Accuracy.summary(prefs.accuracyErrors)),
            note("Après une distance ou une hauteur, touchez « Contrôler » et saisissez la longueur vraie.")), 4)
        val clear = button("Effacer les contrôles", C.card) { prefs.accuracyErrors = emptyList(); onResume() }
        clear.enable(prefs.accuracyErrors.isNotEmpty())
        body.put(clear)
        body.put(card(text("Règle virtuelle", 16f, bold = true), note(if (prefs.rulerPxPerMm > 0) "Calibrée." else "Non calibrée."),
            button("Calibrer la règle") { open<RulerActivity>() }), 12)
        val h = input("Hauteur de la caméra (m)", Format.number(prefs.cameraHeightM), true)
        body.put(card(text("Visée par inclinaison", 16f, bold = true), note("Hauteur de la caméra au-dessus du sol, en mètres."), h,
            button("Mémoriser") {
                val v = Format.parse(h.text.toString())
                if (v == null || v < 0.2 || v > 3.0) h.error = "Entre 0,2 et 3 m" else { prefs.cameraHeightM = v; toast("Mémorisée") }
            }), 12)
    }

    private fun check(label: String, value: Boolean, set: (Boolean) -> Unit) = CheckBox(this).apply {
        text = label; isChecked = value; minHeight = dp(48)
        setOnCheckedChangeListener { _, v -> set(v) }
    }

    private fun camera(body: LinearLayout, prefs: Prefs) {
        body.put(check("Mise au point automatique en réalité augmentée", prefs.arAutofocus) { prefs.arAutofocus = it }, 4)
        body.put(note("La désactiver peut stabiliser le suivi pour les objets lointains, mais rend le proche flou."), 0)
        body.put(check("Reconnaissance en direct : caméra avant", prefs.liveFrontCamera) { prefs.liveFrontCamera = it }, 12)
        body.put(note("Les photos prises pour la mesure ou l'analyse utilisent l'application photo d'Android, avec ses propres réglages."), 12)
    }

    private fun slider(body: LinearLayout, title: (Int) -> String, explain: String, min: Int, max: Int, step: Int, value: Int, set: (Int) -> Unit) {
        val label = text(title(value), 15f, bold = true)
        val bar = SeekBar(this).apply { this.max = (max - min) / step; progress = (value - min) / step; contentDescription = title(value) }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) { if (fromUser) { set(min + p * step); label.text = title(min + p * step) } }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        body.put(label, 12); body.put(bar, 4); body.put(note(explain), 0)
    }

    private fun processing(body: LinearLayout, prefs: Prefs) {
        slider(body, { "Reconnaissance : score minimal $it %" }, "Plus haut : moins de fausses détections, mais plus d'objets manqués.",
            30, 90, 5, prefs.minScore) { prefs.minScore = it }
        slider(body, { "Scanner : confiance minimale de profondeur $it / 255" }, "Plus haut : moins de bruit, mais des trous dans le scan.",
            32, 224, 32, prefs.depthConfidence) { prefs.depthConfidence = it }
        slider(body, { "Scanner : rayon de la zone $it cm" }, "Zone conservée autour du point posé.", 15, 150, 5, prefs.scanRadiusCm) { prefs.scanRadiusCm = it }
    }

    private fun data(body: LinearLayout) {
        val records = Db.of(this).all()
        val scans = scansDir(this).listFiles()?.size ?: 0
        val bytes = listOf(imagesDir(this), scansDir(this)).sumOf { d -> d.listFiles()?.sumOf { it.length() } ?: 0L }
        body.put(card(note("Sur ce téléphone"), text("${records.size} élément(s) d'historique, $scans scan(s)", 17f, bold = true),
            note("Photos conservées et scans : ${Format.number(bytes / 1048576.0)} Mo")), 4)
        val pdf = button("Exporter tout l'historique en PDF") {
            try { shareFile(Pdf.write(this, records), "application/pdf") } catch (e: Exception) { alert("Export impossible", e.javaClass.simpleName) }
        }
        pdf.enable(records.isNotEmpty())
        body.put(pdf, 12)
        body.put(button("Supprimer toutes les données locales", C.red) {
            confirm("Tout supprimer ?", "Historique, photos conservées, scans, fichiers temporaires et réglages seront effacés définitivement.", "Tout supprimer") {
                deleteAllData(this)
                for (n in listOf("photo.jpg", "reco.jpg", "reco-vue.jpg", "analyse.jpg", "analyse-vue.jpg", "ar.jpg", "scan.jpg", "direct.jpg", "transfert.jpg")) File(cacheDir, n).delete()
                toast("Données supprimées"); finish()
            }
        }, 12)
    }

    private fun privacy(body: LinearLayout) {
        body.put(card(text("Vos données", 16f, bold = true), note("Aucun compte, aucune publicité, aucune mesure d'audience ajoutée par MEASUREX AI, aucune image envoyée par l'application. " +
            "L'historique et les scans restent sur ce téléphone ; une photo n'est gardée que si vous cochez la case. " +
            "La reconnaissance et la posture s'exécutent dans l'application, et leurs requêtes réseau sont bloquées.")), 4)
        body.put(card(text("Réalité augmentée", 16f, bold = true), note(AR_NOTICE + " Ces services sont une application Google distincte, avec ses propres autorisations et collectes."),
            button("Règles de confidentialité de Google", C.card) {
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://policies.google.com/privacy"))) } catch (e: Exception) { toast("Aucun navigateur") }
            }), 12)
        body.put(card(text("Autorisations", 16f, bold = true), note("Caméra seulement, demandée au moment d'utiliser une fonction qui en a besoin.")), 12)
    }
}
