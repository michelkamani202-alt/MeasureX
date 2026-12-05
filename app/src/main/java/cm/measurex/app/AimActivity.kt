@file:Suppress("DEPRECATION")

package cm.measurex.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.hardware.Camera
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import cm.measurex.domain.*

private class Crosshair(context: Context) : View(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = C.yellow; style = Paint.Style.STROKE }
    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = context.dp(22).toFloat()
        p.strokeWidth = context.dp(2).toFloat()
        c.drawCircle(x, y, r, p)
        c.drawLine(x - 2 * r, y, x + 2 * r, y, p)
        c.drawLine(x, y - 2 * r, x, y + 2 * r, p)
    }
}

class AimActivity : Activity(), SensorEventListener, SurfaceHolder.Callback {
    private var camera: Camera? = null
    private lateinit var surface: SurfaceView
    private lateinit var frame: FrameLayout
    private var holderReady = false
    private val gravity = DoubleArray(3)
    private var hasGravity = false
    private var elevation: Double? = null
    private var distance: Double? = null
    private var heightM: Double? = null
    private var baseAngle = 0.0
    private var usedCameraHeight = 0.0
    private lateinit var angle: android.widget.TextView
    private lateinit var result: android.widget.TextView
    private lateinit var camH: android.widget.EditText
    private lateinit var unit: android.widget.Spinner
    private lateinit var topButton: android.widget.Button
    private lateinit var saveD: android.widget.Button
    private lateinit var saveH: android.widget.Button
    private var asked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prefs = Prefs(this)
        surface = SurfaceView(this)
        surface.holder.addCallback(this)
        frame = FrameLayout(this).apply {
            clipChildren = true
            addView(surface, FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER))
            addView(Crosshair(context), MATCH, MATCH)
        }
        angle = note("Inclinaison : …")
        result = text("Visez le pied de l'objet, puis touchez « Pied ».", 17f, C.yellow, true)
        unit = unitSpinner(prefs.unit) { show() }
        camH = input("Hauteur de la caméra au-dessus du sol (en mètres)", Format.number(prefs.cameraHeightM), true)
        topButton = button("2. Sommet", C.card) { aimTop() }
        saveD = button("Garder la distance", C.green) { storeDistance() }
        saveH = button("Garder la hauteur", C.green) { storeHeight() }

        val panel = column()
        panel.setPadding(dp(12), dp(4), dp(12), dp(16))
        panel.put(result, 0); panel.put(angle, 2)
        panel.put(row(button("1. Pied") { aimBase() }, topButton))
        panel.put(row(saveD, saveH))
        panel.put(text("Hauteur de la caméra au-dessus du sol, en mètres", 13f, C.muted), 8)
        panel.put(camH, 0)
        panel.put(text("Unité des résultats", 13f, C.muted), 8)
        panel.put(unit, 0)
        panel.put(note("Hypothèses : sol plat et horizontal, objet vertical, pied visible. " +
            "Mesurez une fois la hauteur de la caméra avec un mètre. L'erreur grandit vite avec la distance."), 8)

        val root = column()
        root.addView(frame, LinearLayout.LayoutParams(MATCH, 0, 1.3f))
        root.addView(ScrollView(this).apply { addView(panel) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        screen("Distance et hauteur", root, false)
        show()
    }

    private fun aimBase() {
        val h = camH.positive() ?: return
        if (h < 0.2 || h > 3.0) { camH.error = "En mètres, entre 0,2 et 3 (exemple : 1,4)"; camH.requestFocus(); return }
        val e = elevation ?: return toast("Capteur d'inclinaison indisponible sur cet appareil.")
        try {
            distance = Clinometer.distance(h, e)
            baseAngle = e; usedCameraHeight = h; heightM = null
            Prefs(this).cameraHeightM = h
        } catch (ex: IllegalArgumentException) {
            toast(ex.message!!)
        }
        show()
    }

    private fun aimTop() {
        val d = distance ?: return
        val e = elevation ?: return
        try { heightM = Clinometer.height(usedCameraHeight, d, e) } catch (ex: IllegalArgumentException) { toast(ex.message!!) }
        show()
    }

    private fun range(): String {
        val r = Clinometer.distanceRange(usedCameraHeight, baseAngle)
        return "Avec ±1° d'erreur d'angle : ${Format.value(r.first, Dimension.LENGTH, unit.unit())} à ${Format.value(r.second, Dimension.LENGTH, unit.unit())}"
    }

    private fun show() {
        if (!::saveH.isInitialized) return
        val d = distance
        topButton.enable(d != null); saveD.enable(d != null); saveH.enable(heightM != null)
        if (d == null) return
        val u = unit.unit()
        var s = "Distance estimée : ${Format.value(d, Dimension.LENGTH, u)}\n"
        s += if (heightM != null) "Hauteur estimée : ${Format.value(heightM!!, Dimension.LENGTH, u)}\n" else "Visez le sommet, puis touchez « Sommet ».\n"
        result.text = s + range()
    }

    private fun details() = "Hauteur caméra : ${Format.number(usedCameraHeight)} m ; angle au pied : ${Format.number(baseAngle)}°\n${range()}\nHypothèses : sol plat, objet vertical."

    private fun storeDistance() {
        saveDialog("Distance", distance ?: return, Dimension.LENGTH, unit.unit(), "Visée par inclinaison", Nature.ESTIMATION, details())
    }

    private fun storeHeight() {
        saveDialog("Hauteur", heightM ?: return, Dimension.LENGTH, unit.unit(), "Visée par inclinaison", Nature.ESTIMATION, details())
    }

    override fun onResume() {
        super.onResume()
        val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val s = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (s == null) angle.text = "Aucun capteur d'inclinaison : ce mode est indisponible."
        else sm.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else if (!asked) { asked = true; requestPermissions(arrayOf(Manifest.permission.CAMERA), 1) }
    }

    override fun onPause() {
        (getSystemService(Context.SENSOR_SERVICE) as SensorManager).unregisterListener(this)
        stopCamera()
        hasGravity = false; elevation = null
        super.onPause()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) startCamera()
        else confirm("Caméra non autorisée", "La visée a besoin de l'aperçu caméra. Aucune image n'est enregistrée. La règle, les calculs et la mesure sur photo de la galerie restent disponibles.", "Ouvrir les réglages") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
    }

    private fun startCamera() {
        if (camera != null || !holderReady) return
        var opened: Camera? = null
        try {
            val c = Camera.open() ?: throw IllegalStateException("Aucune caméra arrière.")
            opened = c
            val ci = Camera.CameraInfo()
            Camera.getCameraInfo(0, ci)
            c.setDisplayOrientation(ci.orientation % 360)
            val params = c.parameters
            val size = params.supportedPreviewSizes.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height } ?: params.previewSize
            params.setPreviewSize(size.width, size.height)
            if (params.supportedFocusModes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
            c.parameters = params
            // L'image tient dans le cadre sans déformation ; les centres coïncident.
            frame.post {
                val ratio = size.width.toFloat() / size.height
                var w = frame.width
                var h = (w * ratio).toInt()
                if (h > frame.height) { h = frame.height; w = (h / ratio).toInt() }
                surface.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
            }
            c.setPreviewDisplay(surface.holder)
            c.startPreview()
            camera = c
        } catch (e: Exception) {
            opened?.release()
            alert("Caméra indisponible", "Fermez les autres applications utilisant la caméra puis réessayez.")
        }
    }

    private fun stopCamera() {
        camera?.let { try { it.stopPreview() } catch (_: Exception) {} ; it.release() }
        camera = null
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        holderReady = true
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
    }
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) { holderReady = false; stopCamera() }

    override fun onSensorChanged(e: SensorEvent) {
        for (i in 0..2) gravity[i] = if (hasGravity) gravity[i] * 0.85 + e.values[i] * 0.15 else e.values[i].toDouble()
        hasGravity = true
        elevation = Clinometer.elevationDeg(gravity[0], gravity[1], gravity[2])
        angle.text = "Inclinaison de la visée : ${elevation?.let { String.format(java.util.Locale.FRANCE, "%.1f°", it) } ?: "…"}"
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
