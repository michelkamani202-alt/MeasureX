package cm.measurex.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import cm.measurex.domain.*
import com.google.ar.core.*
import com.google.ar.core.Pose
import com.google.ar.core.exceptions.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

const val AR_NOTICE = "Cette application utilise les Services Google Play pour la RA (ARCore), fournis par Google LLC et " +
    "régis par les Règles de confidentialité de Google (https://policies.google.com/privacy)."

object ArSupport {
    /** Réponse d'ARCore sur ce téléphone, en français. */
    fun state(c: Context): Pair<String, Boolean> = try {
        when (ArCoreApk.getInstance().checkAvailability(c)) {
            ArCoreApk.Availability.SUPPORTED_INSTALLED -> "Disponible" to true
            ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD -> "Compatible, services RA à mettre à jour" to true
            ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> "Compatible, services RA à installer" to true
            ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE -> "Téléphone non compatible" to false
            ArCoreApk.Availability.UNKNOWN_CHECKING -> "Vérification en cours" to true
            else -> "Non confirmée (sera vérifiée à l'ouverture)" to true
        }
    } catch (e: Throwable) { "Indisponible" to false }
}

/** Ce qu'un écran AR dessine par-dessus la caméra, en pixels de la vue. */
class Drawing(
    val lines: List<Pair<Pt, Pt>> = emptyList(),
    val dots: List<Pt> = emptyList(),
    val labels: List<Pair<Pt, String>> = emptyList(),
    val cloud: List<Pt> = emptyList(),
    val reticle: Boolean = true,
    val locked: Boolean = false
)

class ArOverlay(context: Context) : View(context) {
    var drawing = Drawing()
        set(v) { field = v; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) = render(canvas, drawing)

    fun render(canvas: Canvas, s: Drawing) {
        paint.style = Paint.Style.FILL
        paint.color = C.cyan
        for (p in s.cloud) canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), 1.6f * d, paint)
        paint.color = C.yellow
        paint.strokeWidth = 3 * d
        for ((a, b) in s.lines) canvas.drawLine(a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(), paint)
        for (p in s.dots) canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), 6 * d, paint)
        paint.textSize = 17 * d
        paint.isFakeBoldText = true
        for ((p, label) in s.labels) {
            val w = paint.measureText(label)
            val x = p.x.toFloat().coerceIn(w / 2 + 12 * d, maxOf(w / 2 + 12 * d, width - w / 2 - 12 * d))
            val y = p.y.toFloat()
            paint.color = Color.WHITE
            canvas.drawRoundRect(x - w / 2 - 10 * d, y - 17 * d, x + w / 2 + 10 * d, y + 13 * d, 15 * d, 15 * d, paint)
            paint.color = Color.BLACK
            canvas.drawText(label, x - w / 2, y + 5 * d, paint)
        }
        if (s.reticle) {
            val cx = width / 2f
            val cy = height / 2f
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * d
            paint.color = if (s.locked) C.yellow else Color.WHITE
            canvas.drawCircle(cx, cy, 16 * d, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(cx, cy, 2.5f * d, paint)
        }
    }
}

/** Affiche l'image de la caméra ARCore en fond (OpenGL ES 2). */
private class CameraBackground {
    var texture = 0
        private set
    private var program = 0
    private var ready = false
    private fun buffer(v: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(v); position(0) }
    private val quad = buffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val coords = buffer(FloatArray(8))

    fun create() {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        texture = ids[0]
        val target = GLES11Ext.GL_TEXTURE_EXTERNAL_OES
        GLES20.glBindTexture(target, texture)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(target, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        fun shader(type: Int, code: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, code); GLES20.glCompileShader(it) }
        program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, shader(GLES20.GL_VERTEX_SHADER,
            "attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ gl_Position = vec4(p, 0.0, 1.0); v = t; }"))
        GLES20.glAttachShader(program, shader(GLES20.GL_FRAGMENT_SHADER,
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES s; varying vec2 v;" +
                " void main(){ gl_FragColor = texture2D(s, v); }"))
        GLES20.glLinkProgram(program)
        ready = false
    }

    fun draw(frame: Frame) {
        if (!ready || frame.hasDisplayGeometryChanged()) {
            quad.position(0); coords.position(0)
            frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, coords)
            ready = true
        }
        if (frame.timestamp == 0L) return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        val p = GLES20.glGetAttribLocation(program, "p")
        val t = GLES20.glGetAttribLocation(program, "t")
        quad.position(0); coords.position(0)
        GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 0, coords)
        GLES20.glEnableVertexAttribArray(p)
        GLES20.glEnableVertexAttribArray(t)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
}

/** Une image AR avec tout ce qu'il faut pour viser et dessiner. Valable seulement sur le fil OpenGL. */
class ArFrame(val session: Session, val frame: Frame, val width: Int, val height: Int, val fresh: Boolean) {
    val camera: Camera = frame.camera
    val view = FloatArray(16).also { camera.getViewMatrix(it, 0) }
    val projection = FloatArray(16).also { camera.getProjectionMatrix(it, 0, 0.05f, 100f) }
    val ray by lazy { Spatial.centerRay(view, projection) }

    fun screen(p: V3) = Spatial.project(p, view, projection, width, height)

    /** Ce que touche le centre de l'écran : plan détecté de préférence, sinon profondeur, sinon point isolé. */
    val aim: Sample? by lazy {
        var first: Sample? = null
        var plane: Sample? = null
        for (hit in frame.hitTest(width / 2f, height / 2f)) {
            val kind = when (val t = hit.trackable) {
                is Plane -> if (t.isPoseInPolygon(hit.hitPose)) HitKind.PLAN else null
                is DepthPoint -> HitKind.PROFONDEUR
                is Point -> if (t.orientationMode == Point.OrientationMode.ESTIMATED_SURFACE_NORMAL) HitKind.REPERE else null
                else -> null
            } ?: continue
            val sample = Sample(position(hit.hitPose), kind, hit.distance.toDouble())
            if (first == null) first = sample
            if (kind == HitKind.PLAN) { plane = sample; break }
        }
        val f = first
        val p = plane
        // Un plan à moins de 3 cm derrière le premier contact est la même surface, mieux estimée.
        if (p != null && f != null && p.cameraDistance - f.cameraDistance <= 0.03) p else f
    }

    companion object {
        fun position(p: Pose) = V3(p.tx().toDouble(), p.ty().toDouble(), p.tz().toDouble())
    }
}

/** Écran plein caméra avec session ARCore : permission, installation, suivi et erreurs. */
abstract class ArActivity : Activity() {
    private var session: Session? = null
    private var installAsked = false
    private var permissionAsked = false
    private lateinit var gl: GLSurfaceView
    protected lateinit var overlay: ArOverlay
    protected lateinit var message: TextView
    private val background = CameraBackground()
    @Volatile private var viewWidth = 0
    @Volatile private var viewHeight = 0
    private var running = false
    private var lastMessage = ""
    private var snapshot: ((Bitmap) -> Unit)? = null
    private var failed = false

    /** Réglage propre à l'écran ; renvoie un message si le téléphone ne convient pas. */
    protected open fun configure(session: Session, config: Config): String? = null
    /** Appelé à chaque image suivie, sur le fil OpenGL. */
    protected abstract fun onArFrame(f: ArFrame): Drawing
    /** Le suivi est perdu : toute capture en cours doit être abandonnée. Fil OpenGL. */
    protected open fun onTrackingLost() {}
    /** Consigne affichée quand tout va bien. Fil OpenGL. */
    protected abstract fun hint(f: ArFrame): String

    protected fun setUp(title: String, panel: View) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        gl = GLSurfaceView(this)
        gl.preserveEGLContextOnPause = true
        gl.setEGLContextClientVersion(2)
        gl.setRenderer(Renderer())
        overlay = ArOverlay(this)
        message = text("Démarrage de la caméra…", 14f).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.parseColor("#CC0A1533"), dp(12).toFloat())
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val stage = FrameLayout(this)
        stage.addView(gl)
        stage.addView(overlay)
        stage.addView(message, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP).apply { setMargins(dp(12), dp(10), dp(12), 0) })
        val root = column()
        root.addView(stage, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(panel)
        screen(title, root, false)
        if (!Prefs(this).arNoticeSeen) {
            android.app.AlertDialog.Builder(this).setTitle("Réalité augmentée")
                .setMessage("$AR_NOTICE\n\nLes mesures sont des estimations : leur précision dépend de la lumière, des surfaces et de la distance. " +
                    "Vérifiez-la sur ce téléphone avec « Contrôler » avant de vous y fier.")
                .setPositiveButton("J'ai compris") { _, _ -> Prefs(this).arNoticeSeen = true }
                .setNeutralButton("Confidentialité Google") { _, _ ->
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://policies.google.com/privacy"))) } catch (e: Exception) { toast("Aucun navigateur") }
                }
                .show()
        }
    }

    protected fun onGl(action: () -> Unit) = gl.queueEvent(action)

    protected fun say(s: String) {
        if (s == lastMessage) return
        lastMessage = s
        runOnUiThread { message.text = s; message.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE }
    }

    /** Image caméra et tracés, remise sur le fil principal. */
    protected fun takeSnapshot(done: (Bitmap) -> Unit) = onGl {
        snapshot = { camera ->
            runOnUiThread {
                val out = camera.copy(Bitmap.Config.ARGB_8888, true)
                overlay.render(Canvas(out), overlay.drawing.let { Drawing(it.lines, it.dots, it.labels, it.cloud, false) })
                done(out)
            }
        }
    }

    private fun fail(title: String, text: String) {
        if (failed || isFinishing) return
        failed = true
        android.app.AlertDialog.Builder(this).setTitle(title).setMessage(text).setCancelable(false)
            .setPositiveButton("Fermer") { _, _ -> finish() }.show()
    }

    override fun onResume() {
        super.onResume()
        if (!::gl.isInitialized || failed) return
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (!permissionAsked) {
                permissionAsked = true
                requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
            }
            return
        }
        try {
            if (session == null) {
                if (ArCoreApk.getInstance().requestInstall(this, !installAsked) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    installAsked = true
                    return
                }
                val s = Session(this)
                val config = s.config
                config.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                config.focusMode = if (Prefs(this).arAutofocus) Config.FocusMode.AUTO else Config.FocusMode.FIXED
                val depth = s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                Prefs(this).depthSupport = if (depth) 1 else 0
                config.depthMode = if (depth) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
                val problem = configure(s, config)
                if (problem != null) { s.close(); fail("Indisponible sur ce téléphone", problem); return }
                s.configure(config)
                session = s
            }
            session!!.resume()
        } catch (e: UnavailableUserDeclinedInstallationException) {
            fail("Services RA nécessaires", "Installez « Services Google Play pour la RA » pour utiliser cette fonction. Les autres modes de mesure restent disponibles."); return
        } catch (e: UnavailableDeviceNotCompatibleException) {
            fail("Téléphone non compatible", "ARCore n'est pas pris en charge. Utilisez la mesure sur photo ou par visée."); return
        } catch (e: UnavailableApkTooOldException) {
            fail("Mise à jour nécessaire", "Mettez à jour « Services Google Play pour la RA » depuis le Play Store."); return
        } catch (e: UnavailableSdkTooOldException) {
            fail("Application trop ancienne", "Cette version de MEASUREX AI doit être reconstruite avec un SDK ARCore plus récent."); return
        } catch (e: CameraNotAvailableException) {
            session?.close(); session = null
            fail("Caméra occupée", "Fermez les autres applications qui utilisent la caméra puis réessayez."); return
        } catch (e: Exception) {
            session?.close(); session = null
            fail("Réalité augmentée indisponible", "La session n'a pas pu démarrer (${e.javaClass.simpleName})."); return
        }
        running = true
        gl.onResume()
    }

    override fun onPause() {
        super.onPause()
        if (running) {
            running = false
            // L'ordre compte : le rendu s'arrête avant la session.
            gl.onPause()
            session?.pause()
        }
    }

    override fun onDestroy() {
        session?.close()
        session = null
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) return // onResume suit et démarre la session.
        if (failed) return
        failed = true
        android.app.AlertDialog.Builder(this).setTitle("Caméra refusée")
            .setMessage("La réalité augmentée a besoin de la caméra. Vous pouvez l'autoriser dans les réglages de l'application.")
            .setCancelable(false)
            .setPositiveButton("Réglages") { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))); finish()
            }
            .setNegativeButton("Fermer") { _, _ -> finish() }.show()
    }

    private fun trackingText(r: TrackingFailureReason) = when (r) {
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Trop sombre : ajoutez de la lumière."
        TrackingFailureReason.EXCESSIVE_MOTION -> "Mouvement trop rapide : ralentissez."
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Surface trop unie : visez une zone avec des détails."
        TrackingFailureReason.CAMERA_UNAVAILABLE -> "Caméra occupée par une autre application."
        TrackingFailureReason.BAD_STATE -> "Suivi perturbé : rouvrez cet écran."
        else -> "Déplacez lentement le téléphone pour repérer l'espace."
    }

    private inner class Renderer : GLSurfaceView.Renderer {
        private var textureSet: Session? = null
        private var geometrySet = false
        private var lastImage = 0L

        override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
            GLES20.glClearColor(0f, 0f, 0f, 1f)
            background.create()
            textureSet = null
        }

        override fun onSurfaceChanged(g: GL10?, w: Int, h: Int) {
            GLES20.glViewport(0, 0, w, h)
            viewWidth = w
            viewHeight = h
            geometrySet = false
        }

        override fun onDrawFrame(g: GL10?) {
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            val s = session ?: return
            try {
                if (textureSet !== s) { s.setCameraTextureName(background.texture); textureSet = s; geometrySet = false }
                if (!geometrySet) {
                    @Suppress("DEPRECATION")
                    s.setDisplayGeometry(windowManager.defaultDisplay.rotation, viewWidth, viewHeight)
                    geometrySet = true
                }
                val frame = s.update()
                background.draw(frame)
                val drawing: Drawing
                if (frame.camera.trackingState == TrackingState.TRACKING) {
                    // L'écran se redessine plus vite que la caméra : une même image ne doit compter qu'une fois.
                    val f = ArFrame(s, frame, viewWidth, viewHeight, frame.timestamp != lastImage)
                    lastImage = frame.timestamp
                    drawing = onArFrame(f)
                    say(hint(f))
                } else {
                    onTrackingLost()
                    drawing = Drawing(reticle = false)
                    say(trackingText(frame.camera.trackingFailureReason))
                }
                runOnUiThread { overlay.drawing = drawing }
                snapshot?.let { snapshot = null; it(read()) }
            } catch (e: CameraNotAvailableException) {
                say("Caméra indisponible : rouvrez cet écran.")
            } catch (e: SessionPausedException) {
                // La session vient d'être mise en pause : image ignorée.
            } catch (e: Exception) {
                android.util.Log.e("MeasureX", "Image AR", e)
                say("Erreur de réalité augmentée (${e.javaClass.simpleName}).")
            }
        }

        private fun read(): Bitmap {
            val w = viewWidth
            val h = viewHeight
            val pixels = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
            GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            val raw = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            raw.copyPixelsFromBuffer(pixels)
            return Bitmap.createBitmap(raw, 0, 0, w, h, Matrix().apply { preScale(1f, -1f) }, false)
        }
    }
}
