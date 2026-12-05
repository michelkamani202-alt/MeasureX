package cm.measurex.app

import android.app.Activity
import android.os.Bundle
import cm.measurex.domain.Accuracy

class MeasureActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val body = column()
        fun entry(title: String, explain: String, label: String, enabled: Boolean = true, action: () -> Unit) {
            val b = button(label) { action() }
            b.enable(enabled)
            body.put(card(text(title, 17f, bold = true), note(explain), b), 12)
        }
        val advanced = advancedMode(this)
        if (advanced) {
            fun ar(mode: Int) = open<ArMeasureActivity> { putExtra("mode", mode) }
            body.put(card(text("Réalité augmentée", 17f, bold = true),
                note("Visez et touchez ● : distance, hauteur, surface, périmètre, pièce et volume. Rapide et sans objet de référence."),
                row(button("Distance", C.orange) { ar(0) }, button("Hauteur", C.orange) { ar(1) }),
                row(button("Surface", C.orange) { ar(2) }, button("Volume", C.orange) { ar(3) })), 4)
        } else body.put(note("Réalité augmentée inactive : " + if (Prefs(this).advanced) "ARCore : ${ArSupport.state(this).first}." else "mode Standard choisi dans les paramètres."), 4)
        entry("Mesure sur photo", "Longueur, largeur, hauteur, surface et périmètre sur un même plan, à partir d'un objet de taille connue visible sur la photo.", "Ouvrir") { open<PhotoActivity>() }
        entry("Distance et hauteur par visée", "Distance jusqu'au pied d'un objet, puis sa hauteur, à partir de l'inclinaison du téléphone. Sol plat obligatoire.", "Ouvrir") { open<AimActivity>() }
        entry("Règle virtuelle", "Petits objets posés sur l'écran. À calibrer une fois avec une carte au format bancaire. La plus fiable pour quelques centimètres.", "Ouvrir") { open<RulerActivity>() }
        body.put(note(Accuracy.summary(Prefs(this).accuracyErrors)), 14)
        screen("Mesurer", body)
    }
}
