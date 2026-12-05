package cm.measurex.app

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.SeekBar
import cm.measurex.domain.*

private const val CARD_LONG_MM = 85.60f
private const val CARD_SHORT_MM = 53.98f

private class RulerView(context: Context, var pxPerMm: Float, private val onChange: () -> Unit) : View(context) {
    var calibrating = false
    private var a = context.dp(40).toFloat()
    private var b = context.dp(200).toFloat()
    private var grabbed = 0
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun lengthMm() = Math.abs(b - a) / pxPerMm

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (calibrating) return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) grabbed = if (Math.abs(e.y - a) <= Math.abs(e.y - b)) 1 else 2
        val y = e.y.coerceIn(0f, height.toFloat())
        if (grabbed == 1) a = y else b = y
        parent.requestDisallowInterceptTouchEvent(true)
        invalidate(); onChange()
        return true
    }

    override fun onDraw(c: Canvas) {
        p.style = Paint.Style.FILL; p.strokeWidth = context.dp(1).toFloat(); p.textSize = context.dp(12).toFloat()
        if (calibrating) {
            p.style = Paint.Style.STROKE; p.color = C.yellow; p.strokeWidth = context.dp(2).toFloat()
            val x = context.dp(16).toFloat()
            c.drawRect(x, x, x + CARD_SHORT_MM * pxPerMm, x + CARD_LONG_MM * pxPerMm, p)
            return
        }
        p.color = Color.WHITE
        var mm = 0
        while (mm * pxPerMm <= height) {
            val y = mm * pxPerMm
            val len = context.dp(if (mm % 10 == 0) 28 else if (mm % 5 == 0) 18 else 10).toFloat()
            c.drawRect(0f, y, len, y + context.dp(1), p)
            if (mm % 10 == 0 && mm > 0) c.drawText("${mm / 10} cm", len + context.dp(6), y + context.dp(4), p)
            mm++
        }
        p.color = C.yellow
        for (y in listOf(a, b)) {
            c.drawRect(0f, y - context.dp(1), width.toFloat(), y + context.dp(1), p)
            c.drawCircle(width - context.dp(30).toFloat(), y, context.dp(14).toFloat(), p)
        }
    }
}

class RulerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = Prefs(this)
        val dm = resources.displayMetrics
        val default = dm.ydpi / 25.4f
        var calibrated = prefs.rulerPxPerMm > 0
        var unit = prefs.unit.let { if (it == LengthUnit.M || it == LengthUnit.FT) LengthUnit.CM else it }
        val value = text("", 20f, C.yellow, true)
        val status = note("")
        lateinit var ruler: RulerView
        fun show() {
            value.text = (if (calibrated) "Mesure : " else "Estimation : ") + Format.value(ruler.lengthMm() / 1000.0, Dimension.LENGTH, unit)
            status.text = if (calibrated) "Règle calibrée. Placez les deux traits aux bords de l'objet."
            else "Non calibrée : l'échelle dépend des données de l'écran. Calibrez avant de vous y fier."
        }
        ruler = RulerView(this, if (calibrated) prefs.rulerPxPerMm else default) { show() }

        // Calibration : le curseur couvre ±50 % autour de l'échelle annoncée par l'écran.
        val seek = SeekBar(this).apply { max = 2000; contentDescription = "Taille du rectangle de calibration" }
        val calib = column(note("Posez une carte au format bancaire sur le rectangle jaune, grand côté vertical, puis ajustez jusqu'à ce qu'ils coïncident."), seek)
        calib.visibility = View.GONE
        val normal = column(value)
        fun calibrating(on: Boolean) {
            ruler.calibrating = on
            calib.visibility = if (on) View.VISIBLE else View.GONE
            normal.visibility = if (on) View.GONE else View.VISIBLE
            ruler.invalidate(); show()
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                ruler.pxPerMm = default * (0.5f + progress / 2000f); ruler.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        calib.put(button("Valider la calibration", C.green) {
            prefs.rulerPxPerMm = ruler.pxPerMm; calibrated = true; calibrating(false)
        })
        normal.put(row(button("Calibrer", C.card) {
            seek.progress = (((ruler.pxPerMm / default) - 0.5f) * 2000).toInt().coerceIn(0, 2000); calibrating(true)
        }, button("Enregistrer", C.green) {
            saveDialog("Longueur", ruler.lengthMm() / 1000.0, Dimension.LENGTH, unit,
                if (calibrated) "Règle virtuelle calibrée" else "Règle virtuelle non calibrée",
                if (calibrated) Nature.MESURE else Nature.ESTIMATION)
        }))
        normal.put(unitSpinner(unit) { unit = LengthUnit.values()[it.ordinal]; show() })

        val panel = column(status, normal, calib)
        panel.setPadding(dp(12), dp(6), dp(12), dp(10))
        val root = column()
        root.addView(ruler, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(panel)
        screen("Règle virtuelle", root, false)
        show()
    }
}
