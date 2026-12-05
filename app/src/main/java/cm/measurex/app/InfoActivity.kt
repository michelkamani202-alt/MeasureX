package cm.measurex.app

import android.Manifest
import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle

/** Profil de capacités : chaque capacité est évaluée séparément, avec sa raison. */
object DeviceCapabilityManager {
    private fun webViewVersion(c: Context): String = try {
        Regex("Chrome/([0-9]+)").find(android.webkit.WebSettings.getDefaultUserAgent(c))?.let { "version ${it.groupValues[1]}" } ?: "version inconnue"
    } catch (e: Exception) { "indisponible" }

    class Capability(val name: String, val state: String, val explain: String)

    fun profile(c: Context): List<Capability> {
        val pm = c.packageManager
        val sm = c.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val mem = ActivityManager.MemoryInfo()
        (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mem)
        val camera = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val granted = c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val tilt = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) != null || sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
        val gyro = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val (ar, _) = ArSupport.state(c)
        val prefs = Prefs(c)
        fun yes(b: Boolean) = if (b) "Oui" else "Non"
        return listOf(
            Capability("Appareil", "${Build.MANUFACTURER} ${Build.MODEL}", "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"),
            Capability("Caméra", yes(camera), if (camera) "Nécessaire à la photo et à la visée." else "Utilisez la galerie, la règle et les calculs."),
            Capability("Permission caméra", if (granted) "Accordée" else "Non accordée", "Demandée seulement quand une fonction en a besoin."),
            Capability("Capteur d'inclinaison", yes(tilt), if (tilt) "La visée est disponible." else "La visée est indisponible : utilisez la mesure sur photo."),
            Capability("Gyroscope", yes(gyro), "Utile à la réalité augmentée."),
            Capability("ARCore", ar, "Réalité augmentée : distance, hauteur, surface, volume."),
            Capability("Depth API", when (prefs.depthSupport) { 1 -> "Disponible"; 0 -> "Absente"; else -> "Pas encore vérifiée" },
                "Nécessaire au Scanner 3D ; vérifiée au premier lancement de la réalité augmentée."),
            Capability("Précision constatée", if (prefs.accuracyErrors.isEmpty()) "Inconnue" else "${prefs.accuracyErrors.size} contrôle(s)",
                cm.measurex.domain.Accuracy.summary(prefs.accuracyErrors)),
            Capability("Mémoire", "${mem.totalMem / (1024 * 1024)} Mo au total", "${mem.availMem / (1024 * 1024)} Mo libres en ce moment."),
            Capability("Détection d'objets", "Modèle inclus", "SSD MobileNet V2 (COCO), exécuté sur le téléphone. Nécessite un WebView récent : ${webViewVersion(c)}."),
            Capability("Analyse de posture", "Modèle inclus", "BlazePose (Google), exécuté sur le téléphone. Indicative, non médicale.")
        )
    }
}

class InfoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = column()
        val title = if (intent.getStringExtra("page") == "device") {
            for (cap in DeviceCapabilityManager.profile(this))
                body.put(card(note(cap.name), text(cap.state, 17f, bold = true), note(cap.explain)))
            body.put(button("Partager ce diagnostic") {
                shareText("Diagnostic MEASUREX AI\n" + DeviceCapabilityManager.profile(this).joinToString("\n") { "${it.name} : ${it.state}" })
            }, 12)
            "Capacités du téléphone"
        } else {
            body.put(card(text("MEASUREX AI 0.9", 18f, bold = true), note("Version candidate. Mesures en réalité augmentée et assistées, scanner 3D, reconnaissance, posture, calculs et historique.")))
            body.put(card(note("MEASUREX AI ne remplace pas un instrument métrologique certifié, un télémètre professionnel, un outil topographique ou un dispositif médical.")), 12)
            body.put(note(AR_NOTICE), 12)
            body.put(note("Composants : ARCore SDK 1.57.0 (Google, conditions supplémentaires ARCore) ; sous licence Apache 2.0 : bibliothèque standard Kotlin, MediaPipe Tasks Vision 1.3.0 (Google), modèle SSD MobileNet V2 COCO (dépôt google-coral/test_data), modèles de posture BlazePose (paquet @mediapipe/pose). Le moteur MediaPipe contient un envoi de statistiques à Google : il est bloqué."), 12)
            body.put(button("Lire les licences", C.card) { alert("Licences", listOf("Modele-posture.txt", "Modele-google-coral-LICENSE.txt", "MediaPipe-NOTICE.txt").joinToString("\n\n") { assets.open("licences/$it").bufferedReader().use { r -> r.readText().take(20000) } }) })
            "À propos"
        }
        screen(title, body)
    }
}
