package cm.measurex.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import cm.measurex.domain.Format
import cm.measurex.domain.LengthUnit

object C {
    val bg = Color.parseColor("#0A1533")
    val bar = Color.parseColor("#071029")
    val card = Color.parseColor("#16244A")
    val blue = Color.parseColor("#1668F5")
    val cyan = Color.parseColor("#35C8FF")
    val orange = Color.parseColor("#E07800")
    val green = Color.parseColor("#2E9440")
    val purple = Color.parseColor("#6A35D6")
    val teal = Color.parseColor("#0B8FB0")
    val red = Color.parseColor("#C62828")
    val muted = Color.parseColor("#B8C4E0")
    val yellow = Color.parseColor("#FFD21F")
}

const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun rounded(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); setCornerRadius(radius) }

fun Context.column(vararg views: View) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    views.forEach { addView(it) }
}

/** Ajoute une vue pleine largeur avec une marge haute. */
fun <T : View> LinearLayout.put(v: T, top: Int = 8, height: Int = WRAP): T {
    addView(v, LinearLayout.LayoutParams(MATCH, height).apply { topMargin = context.dp(top) })
    return v
}

/** Vues côte à côte de largeurs égales. */
fun Context.row(vararg views: View) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    views.forEachIndexed { i, v ->
        addView(v, LinearLayout.LayoutParams(0, WRAP, 1f).apply { if (i > 0) leftMargin = dp(8) })
    }
}

fun Context.text(s: String, size: Float = 15f, color: Int = Color.WHITE, bold: Boolean = false) = TextView(this).apply {
    text = s
    textSize = size
    setTextColor(color)
    if (bold) typeface = Typeface.DEFAULT_BOLD
}

fun Context.note(s: String) = text(s, 13f, C.muted)

fun Context.card(vararg views: View) = column(*views).apply {
    background = rounded(C.card, dp(14).toFloat())
    setPadding(dp(14), dp(12), dp(14), dp(12))
}

fun Context.button(label: String, color: Int = C.blue, onClick: () -> Unit) = Button(this).apply {
    text = label
    setAllCaps(false)
    textSize = 15f
    setTextColor(Color.WHITE)
    background = rounded(color, dp(22).toFloat())
    stateListAnimator = null
    minHeight = dp(48)
    setPadding(dp(8), dp(6), dp(8), dp(6))
    setOnClickListener { onClick() }
}

fun View.enable(on: Boolean) { isEnabled = on; alpha = if (on) 1f else 0.4f }

fun Context.input(hint: String, value: String = "", numeric: Boolean = false) = EditText(this).apply {
    this.hint = hint
    contentDescription = hint
    setText(value)
    setTextColor(Color.WHITE)
    setHintTextColor(C.muted)
    if (numeric) {
        setSingleLine()
        keyListener = DigitsKeyListener.getInstance("0123456789,.")
        // Après le filtre : force le clavier numérique sans bloquer la virgule.
        setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
    }
}

fun Context.spinner(items: List<String>, selected: Int = 0, onPick: (Int) -> Unit = {}) = Spinner(this).apply {
    adapter = ArrayAdapter(this@spinner, android.R.layout.simple_spinner_dropdown_item, items)
    setSelection(selected)
    minimumHeight = dp(48)
    onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = onPick(pos)
        override fun onNothingSelected(p: AdapterView<*>?) {}
    }
}

fun Context.unitSpinner(selected: LengthUnit, onPick: (LengthUnit) -> Unit = {}) =
    spinner(LengthUnit.values().map { "${it.label} (${it.symbol})" }, selected.ordinal) { onPick(LengthUnit.values()[it]) }

fun Spinner.unit() = LengthUnit.values()[selectedItemPosition]

/** Valeur strictement positive ou message d'erreur dans le champ. */
fun EditText.positive(): Double? {
    val v = Format.parse(text.toString())
    if (v == null || v <= 0) { error = "Entrez un nombre supérieur à 0"; requestFocus(); return null }
    return v
}

fun EditText.nonNegative(): Double? {
    val v = Format.parse(text.toString())
    if (v == null || v < 0) { error = "Entrez un nombre (0 ou plus)"; requestFocus(); return null }
    return v
}

fun Context.toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

fun Context.alert(title: String, message: String) {
    AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("OK", null).show()
}

fun Context.confirm(title: String, message: String, yes: String, action: () -> Unit) {
    AlertDialog.Builder(this).setTitle(title).setMessage(message)
        .setPositiveButton(yes) { _, _ -> action() }.setNegativeButton("Annuler", null).show()
}

inline fun <reified T : Activity> Context.open(configure: Intent.() -> Unit = {}) =
    startActivity(Intent(this, T::class.java).apply(configure))

/** Barre de titre avec retour, puis contenu. */
fun Activity.screen(title: String, content: View, scroll: Boolean = true) {
    val back = text("‹", 30f).apply {
        gravity = Gravity.CENTER
        contentDescription = "Retour"
        @Suppress("DEPRECATION")
        setOnClickListener { onBackPressed() }
    }
    val bar = LinearLayout(this).apply {
        setGravity(Gravity.CENTER_VERTICAL)
        addView(back, dp(52), dp(52))
        addView(text(title, 19f, bold = true))
    }
    val root = column(bar)
    if (scroll) {
        content.setPadding(dp(16), dp(4), dp(16), dp(24))
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
    } else root.addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
    setContentView(root)
}

/** Onglets segmentés de la maquette. Renvoie la barre ; [onPick] est appelé au choix et une première fois. */
fun Context.tabs(labels: List<String>, selected: Int = 0, onPick: (Int) -> Unit): LinearLayout {
    val buttons = ArrayList<Button>()
    fun choose(i: Int) {
        buttons.forEachIndexed { j, b ->
            b.isSelected = i == j
            b.background = rounded(if (i == j) C.blue else C.card, dp(18).toFloat())
        }
        onPick(i)
    }
    labels.forEachIndexed { i, l -> buttons.add(button(l, C.card) { choose(i) }.apply { textSize = 13f; minWidth = 0; minimumWidth = 0 }) }
    val bar = row(*buttons.toTypedArray())
    choose(selected)
    return bar
}

private fun Context.vertical(label: String, icon: Int, size: Float, onClick: () -> Unit) =
    button(label, Color.TRANSPARENT, onClick).apply {
        textSize = size
        setCompoundDrawablesWithIntrinsicBounds(0, icon, 0, 0)
        gravity = Gravity.CENTER
    }

/** Grande tuile d'accueil : icône au-dessus du nom. */
fun Context.tile(label: String, icon: Int, color: Int, onClick: () -> Unit) = vertical(label, icon, 16f, onClick).apply {
    background = rounded(color, dp(14).toFloat())
    setPadding(dp(8), dp(18), dp(8), dp(14))
    typeface = Typeface.DEFAULT_BOLD
    minHeight = dp(108)
}

/** Barre de navigation basse. [current] : 0 accueil, 1 historique, 2 paramètres, 3 à propos. */
fun Activity.bottomNav(current: Int): LinearLayout {
    fun go(i: Int) {
        if (i == current) return
        when (i) {
            0 -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            1 -> open<HistoryActivity>()
            2 -> open<SettingsActivity>()
            else -> open<InfoActivity> { putExtra("page", "about") }
        }
        if (current != 0 && i != 0) finish()
    }
    val items = listOf("Accueil" to cm.measurex.R.drawable.ic_accueil, "Historique" to cm.measurex.R.drawable.ic_historique,
        "Paramètres" to cm.measurex.R.drawable.ic_reglages, "À propos" to cm.measurex.R.drawable.ic_apropos)
    val views = items.mapIndexed { i, (label, icon) ->
        vertical(label, icon, 11f) { go(i) }.apply {
            val tint = if (i == current) C.cyan else C.muted
            setTextColor(tint)
            compoundDrawables[1]?.mutate()?.apply { setTint(tint); setBounds(0, 0, dp(24), dp(24)) }
                ?.let { setCompoundDrawables(null, it, null, null) }
            setPadding(0, dp(4), 0, dp(4))
            minWidth = 0; minimumWidth = 0
        }
    }
    return row(*views.toTypedArray()).apply { setBackgroundColor(C.bar) }
}
