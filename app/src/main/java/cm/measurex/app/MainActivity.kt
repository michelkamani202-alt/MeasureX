package cm.measurex.app

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import cm.measurex.R

/** Mode effectif : « avancé » demande à la fois le choix de l'utilisateur et un téléphone compatible. */
fun advancedMode(a: Activity) = Prefs(a).advanced && ArSupport.state(a).second

class SplashActivity : Activity() {
    private var next: Runnable? = null
    private lateinit var root: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) clearWorkPhotos(this)
        root = column()
        root.setGravity(Gravity.CENTER_HORIZONTAL)
        root.setPadding(dp(24), dp(24), dp(24), dp(32))
        root.setBackgroundColor(C.bg)
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.addView(ImageView(this).apply { setImageResource(R.drawable.logo); contentDescription = "Logo MEASUREX AI" }, dp(150), dp(150))
        root.put(text("MEASUREX AI", 28f, bold = true).apply { gravity = Gravity.CENTER }, 10)
        root.put(text("Assistant intelligent\nde mesure et d'analyse", 15f).apply { gravity = Gravity.CENTER }, 6)
        root.put(ImageView(this).apply { setImageResource(R.drawable.disque); adjustViewBounds = true; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, 16)
        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        root.put(note("Analyser aujourd'hui…\nConstruire demain…").apply { gravity = Gravity.CENTER }, 0)
        root.put(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }, 10)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        val r = Runnable {
            if (Prefs(this).welcomed) open<MainActivity>() else open<WelcomeActivity>()
            finish()
        }
        next = r
        root.postDelayed(r, 1200)
    }

    override fun onPause() {
        super.onPause()
        next?.let { root.removeCallbacks(it) }
    }
}

class WelcomeActivity : Activity() {
    private var page = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getInt("page") ?: 0
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
    }

    private fun done() {
        Prefs(this).welcomed = true
        open<MainActivity>()
        finish()
    }

    private fun render() {
        val pages = listOf(
            "Bienvenue sur\nMEASUREX AI" to "Votre assistant intelligent pour mesurer, reconnaître, analyser et plus encore.",
            "Mesurez avec\nméthode" to "Réalité augmentée, photo, visée ou règle. Chaque résultat indique s'il est mesuré, estimé ou saisi. Contrôlez la précision sur votre téléphone.",
            "Vos données\nrestent ici" to "Pas de compte, pas de publicité, aucune image envoyée. La réalité augmentée utilise les Services Google Play pour la RA.")
        val dark = android.graphics.Color.parseColor("#0A2A6B")
        val root = column()
        root.setBackgroundColor(android.graphics.Color.WHITE)
        root.addView(ImageView(this).apply { setImageResource(R.drawable.bienvenue); scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = "Une personne mesure avec son téléphone" },
            LinearLayout.LayoutParams(MATCH, 0, 1f))
        val body = column()
        body.setPadding(dp(24), dp(8), dp(24), dp(12))
        body.put(text(pages[page].first, 23f, dark, true).apply { gravity = Gravity.CENTER }, 0)
        body.put(text(pages[page].second, 15f, android.graphics.Color.parseColor("#33415C")).apply { gravity = Gravity.CENTER; minLines = 4 }, 10)
        body.put(text(pages.indices.joinToString("  ") { if (it == page) "●" else "○" }, 14f, C.blue).apply { gravity = Gravity.CENTER }, 4)
        body.put(button(if (page < pages.size - 1) "Suivant" else "Commencer") { if (page < pages.size - 1) { page++; render() } else done() }, 8)
        body.put(button("Passer", android.graphics.Color.TRANSPARENT) { done() }.apply { setTextColor(C.blue) }, 0)
        root.addView(body)
        setContentView(root)
    }
}

class MainActivity : Activity() {
    override fun onResume() {
        super.onResume()
        // Reconstruit à chaque retour : le mode et la compatibilité peuvent avoir changé.
        val body = column()
        body.setPadding(dp(16), dp(8), dp(16), dp(16))
        val header = LinearLayout(this).apply { setGravity(Gravity.CENTER_VERTICAL) }
        val menu = text("☰", 24f).apply { gravity = Gravity.CENTER; contentDescription = "Menu" }
        menu.setOnClickListener {
            PopupMenu(this, menu).apply {
                listOf("Historique", "Paramètres", "Capacités du téléphone", "À propos").forEachIndexed { i, s -> getMenu().add(0, i, i, s) }
                setOnMenuItemClickListener {
                    when (it.itemId) {
                        0 -> open<HistoryActivity>()
                        1 -> open<SettingsActivity>()
                        2 -> open<InfoActivity> { putExtra("page", "device") }
                        else -> open<InfoActivity> { putExtra("page", "about") }
                    }
                    true
                }
            }.show()
        }
        header.addView(menu, dp(48), dp(48))
        header.addView(text("MEASUREX AI", 20f, bold = true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(ImageView(this).apply { setImageResource(R.drawable.logo); importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }, dp(44), dp(44))
        body.put(header, 0)

        val prefs = Prefs(this)
        val (arState, arPossible) = ArSupport.state(this)
        val advanced = prefs.advanced && arPossible
        val detail = when {
            !advanced && !arPossible -> "ARCore : $arState"
            !advanced -> "Choisi dans les paramètres"
            prefs.depthSupport == 1 -> "ARCore + Depth API"
            prefs.depthSupport == 0 -> "ARCore sans profondeur"
            else -> "ARCore : $arState"
        }
        val mode = card(text("Mode : ${if (advanced) "Avancé" else "Standard"}" + if (advanced) "  ✓" else "", 17f, bold = true), text(detail, 13f))
        mode.background = rounded(C.blue, dp(14).toFloat())
        mode.setOnClickListener { open<InfoActivity> { putExtra("page", "device") } }
        body.put(mode, 8)

        val camera = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        body.put(row(tile("Mesurer", R.drawable.ic_mesurer, C.orange) { open<MeasureActivity>() },
            tile("Reconnaître", R.drawable.ic_reconnaitre, C.blue) { if (camera) open<LiveActivity>() else open<RecognizeActivity>() }), 12)
        body.put(row(tile("Analyser", R.drawable.ic_analyser, C.green) { open<AnalyseActivity>() },
            tile("Scanner 3D", R.drawable.ic_scanner, C.purple) {
                if (advancedMode(this)) open<ScanListActivity>()
                else alert("Scanner 3D", "Le scanner demande le mode Avancé : un téléphone compatible ARCore avec carte de profondeur, et le mode choisi dans les paramètres.")
            }.apply { alpha = if (advanced && prefs.depthSupport != 0) 1f else 0.55f }))
        body.put(row(tile("Calculer", R.drawable.ic_calculer, C.teal) { open<CalcActivity>() },
            tile("Historique", R.drawable.ic_historique, C.blue) { open<HistoryActivity>() }))

        val root = column()
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(bottomNav(0))
        root.setBackgroundColor(C.bg)
        setContentView(root)
    }
}
