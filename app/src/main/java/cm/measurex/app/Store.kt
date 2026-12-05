package cm.measurex.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import cm.measurex.domain.Dimension
import cm.measurex.domain.LengthUnit
import cm.measurex.domain.Nature
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Record(
    var id: Long = 0,
    var created: Long = System.currentTimeMillis(),
    var type: String,
    var title: String,
    var value: String,
    var unit: String,
    var method: String,
    var nature: Nature,
    var details: String = "",
    var notes: String = "",
    var image: String = ""
) {
    fun date(): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.FRANCE).format(Date(created))

    fun asText() = buildString {
        append("$title\n$type : $value\nNature : ${nature.label}\nMéthode : $method\nDate : ${date()}")
        if (details.isNotBlank()) append("\n$details")
        if (notes.isNotBlank()) append("\nNotes : $notes")
    }
}

class Db private constructor(context: Context) : SQLiteOpenHelper(context, "measurex.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE records(id INTEGER PRIMARY KEY AUTOINCREMENT, created INTEGER NOT NULL, type TEXT NOT NULL," +
                "title TEXT NOT NULL, value TEXT NOT NULL, unit TEXT NOT NULL, method TEXT NOT NULL, nature TEXT NOT NULL," +
                "details TEXT NOT NULL, notes TEXT NOT NULL, image TEXT NOT NULL)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {}

    private fun values(r: Record) = ContentValues().apply {
        put("created", r.created); put("type", r.type); put("title", r.title); put("value", r.value)
        put("unit", r.unit); put("method", r.method); put("nature", r.nature.name)
        put("details", r.details); put("notes", r.notes); put("image", r.image)
    }

    fun insert(r: Record): Long = writableDatabase.insertOrThrow("records", null, values(r))

    fun update(r: Record) { writableDatabase.update("records", values(r), "id=?", arrayOf(r.id.toString())) }

    fun delete(r: Record) {
        writableDatabase.delete("records", "id=?", arrayOf(r.id.toString()))
        if (r.image.isNotEmpty()) File(r.image).delete()
    }

    fun deleteAll() { writableDatabase.delete("records", null, null) }

    fun all(): List<Record> = query(null, null)

    fun get(id: Long): Record? = query("id=?", arrayOf(id.toString())).firstOrNull()

    private fun query(where: String?, args: Array<String>?): List<Record> {
        val out = ArrayList<Record>()
        readableDatabase.query("records", null, where, args, null, null, "created DESC").use { c ->
            fun s(n: String) = c.getString(c.getColumnIndexOrThrow(n))
            fun l(n: String) = c.getLong(c.getColumnIndexOrThrow(n))
            while (c.moveToNext()) out.add(
                Record(l("id"), l("created"), s("type"), s("title"), s("value"), s("unit"), s("method"),
                    Nature.values().firstOrNull { it.name == s("nature") } ?: Nature.SAISIE,
                    s("details"), s("notes"), s("image"))
            )
        }
        return out
    }

    companion object {
        private var instance: Db? = null
        fun of(c: Context): Db = instance ?: Db(c.applicationContext).also { instance = it }
    }
}

class Prefs(context: Context) {
    private val p = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    var unit: LengthUnit
        get() = LengthUnit.values().firstOrNull { it.name == p.getString("unit", "M") } ?: LengthUnit.M
        set(v) { p.edit().putString("unit", v.name).apply() }
    var cameraHeightM: Double
        get() = p.getFloat("camH", 1.40f).toDouble()
        set(v) { p.edit().putFloat("camH", v.toFloat()).apply() }
    /** Pixels par millimètre après calibration ; 0 si jamais calibré. */
    var rulerPxPerMm: Float
        get() = if (p.getString("screen", "") == screen) p.getFloat("pxmm", 0f) else 0f
        set(v) { p.edit().putFloat("pxmm", v).putString("screen", screen).apply() }
    /** La calibration n'est valable que pour la définition d'écran utilisée au moment de calibrer. */
    private val screen = context.resources.displayMetrics.let { "${it.widthPixels}:${it.densityDpi}:${it.ydpi}" }
    var welcomed: Boolean
        get() = p.getBoolean("welcomed", false)
        set(v) { p.edit().putBoolean("welcomed", v).apply() }
    /** Mode choisi par l'utilisateur ; le mode avancé n'agit que si le téléphone le permet. */
    var advanced: Boolean
        get() = p.getBoolean("advanced", true)
        set(v) { p.edit().putBoolean("advanced", v).apply() }
    /** Profondeur ARCore : -1 jamais vérifiée, 0 absente, 1 disponible (connue après une première session). */
    var depthSupport: Int
        get() = p.getInt("depth", -1)
        set(v) { p.edit().putInt("depth", v).apply() }
    var arNoticeSeen: Boolean
        get() = p.getBoolean("arNotice", false)
        set(v) { p.edit().putBoolean("arNotice", v).apply() }
    var accuracyErrors: List<Double>
        get() = p.getString("errors", "")!!.split(';').mapNotNull { it.toDoubleOrNull() }
        set(v) { p.edit().putString("errors", v.takeLast(50).joinToString(";")).apply() }
    var scanRadiusCm: Int
        get() = p.getInt("scanRadius", 50)
        set(v) { p.edit().putInt("scanRadius", v).apply() }
    /** Confiance minimale (0 à 255) d'un pixel de profondeur retenu par le scanner. */
    var depthConfidence: Int
        get() = p.getInt("depthConf", 128)
        set(v) { p.edit().putInt("depthConf", v).apply() }
    var liveFrontCamera: Boolean
        get() = p.getBoolean("liveFront", false)
        set(v) { p.edit().putBoolean("liveFront", v).apply() }
    var minScore: Int
        get() = p.getInt("minScore", 50)
        set(v) { p.edit().putInt("minScore", v).apply() }
    var arAutofocus: Boolean
        get() = p.getBoolean("arFocus", true)
        set(v) { p.edit().putBoolean("arFocus", v).apply() }
    fun clear() { p.edit().clear().apply() }
}

fun imagesDir(c: Context) = File(c.filesDir, "images").apply { mkdirs() }
fun shareDir(c: Context) = File(c.cacheDir, "share").apply { mkdirs() }
fun scansDir(c: Context) = File(c.filesDir, "scans").apply { mkdirs() }

fun deleteAllData(c: Context) {
    Db.of(c).deleteAll()
    imagesDir(c).deleteRecursively()
    shareDir(c).deleteRecursively()
    scansDir(c).deleteRecursively()
    Prefs(c).clear()
}

/** Dialogue d'enregistrement commun à tous les modules. [photo] est copiée seulement si demandé. */
fun android.app.Activity.saveDialog(
    type: String, si: Double, dim: Dimension, unit: LengthUnit, method: String, nature: Nature,
    details: String = "", photo: File? = null, valueText: String? = null
) {
    val value = valueText ?: cm.measurex.domain.Format.value(si, dim, unit)
    val title = input("Titre", type)
    val notes = input("Notes (facultatif)")
    val keep = android.widget.CheckBox(this).apply { text = "Conserver la photo" }
    val box = column(note("$value · ${nature.label}"), title, notes)
    if (photo != null) box.addView(keep)
    box.setPadding(dp(20), dp(8), dp(20), 0)
    android.app.AlertDialog.Builder(this).setTitle("Enregistrer dans l'historique").setView(box)
        .setPositiveButton("Enregistrer") { _, _ ->
            try {
                var image = ""
                if (photo != null && keep.isChecked && photo.exists()) {
                    val dest = File(imagesDir(this), "img_${System.currentTimeMillis()}.jpg")
                    photo.copyTo(dest, true)
                    image = dest.absolutePath
                }
                Db.of(this).insert(Record(type = type, title = title.text.toString().trim().ifEmpty { type },
                    value = value, unit = dim.symbol(unit), method = method, nature = nature,
                    details = details, notes = notes.text.toString().trim(), image = image))
                toast("Enregistré dans l'historique")
            } catch (e: Exception) {
                alert("Enregistrement impossible", e.message ?: e.javaClass.simpleName)
            }
        }.setNegativeButton("Annuler", null).show()
}
