package cm.measurex.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import cm.measurex.domain.Nature
import java.io.File

class HistoryActivity : Activity() {
    private val list by lazy { column() }
    private lateinit var search: EditText
    private lateinit var filter: Spinner
    private var tab = 0
    private lateinit var sort: Spinner
    private var shown: List<Record> = emptyList()
    private var exported: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val body = column()
        search = body.put(input("Rechercher (titre, type, notes)"), 0)
        search.setSingleLine()
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = refresh()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        filter = spinner(listOf("Tous les types de résultat") + Nature.values().map { it.label }) { refresh() }
        sort = spinner(listOf("Plus récentes", "Plus anciennes", "Par titre")) { refresh() }
        tab = savedInstanceState?.getInt("tab") ?: 0
        body.put(tabs(listOf("Toutes", "Mesures", "Analyses"), tab) { tab = it; refresh() }, 6)
        body.put(filter, 4); body.put(sort, 0)
        body.put(list, 4)
        body.setPadding(dp(16), 0, dp(16), dp(16))
        val actions = row(button("Exporter PDF", C.card) { export() }, button("Partager") { shareShown() })
        actions.setPadding(dp(12), dp(6), dp(12), dp(6))
        val root = column()
        root.addView(android.widget.ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(actions)
        root.addView(bottomNav(1))
        screen("Historique", root, false)
        exported = savedInstanceState?.getString("pdf")?.let { File(it) }
    }

    private fun shareShown() {
        if (shown.isEmpty()) return toast("Rien à partager.")
        shareText(shown.joinToString("\n\n") { it.asText() })
    }

    private fun analysis(r: Record) = r.type == "Reconnaissance" || r.type == "Analyse de posture"

    private fun thumbnail(path: String): android.graphics.Bitmap? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, size)
        if (size.outWidth <= 0) return null
        var sample = 1
        while (minOf(size.outWidth, size.outHeight) / (sample * 2) >= dp(56)) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        exported?.let { outState.putString("pdf", it.path) }
        outState.putInt("tab", tab)
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        if (!::sort.isInitialized) return
        val q = search.text.toString().trim().lowercase()
        var r = Db.of(this).all().filter { q.isEmpty() || "${it.title} ${it.type} ${it.notes} ${it.value}".lowercase().contains(q) }
        val f = filter.selectedItemPosition
        if (f > 0) r = r.filter { it.nature == Nature.values()[f - 1] }
        if (tab > 0) r = r.filter { analysis(it) == (tab == 2) }
        shown = when (sort.selectedItemPosition) { 1 -> r.sortedBy { it.created }; 2 -> r.sortedBy { it.title.lowercase() }; else -> r }
        list.removeAllViews()
        if (shown.isEmpty()) list.put(note("Aucun élément. Les résultats enregistrés apparaîtront ici."), 20)
        for (rec in shown) {
            val c = card(text(rec.title, 16f, bold = true), text(rec.value, 18f, C.yellow), note("${rec.nature.label} · ${rec.date()}"))
            val bmp = if (rec.image.isEmpty()) null else thumbnail(rec.image)
            if (bmp != null) {
                val pic = ImageView(this).apply { setImageBitmap(bmp); scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = "Photo conservée" }
                c.addView(pic, 0, LinearLayout.LayoutParams(MATCH, dp(96)))
            }
            c.isFocusable = true
            c.setOnClickListener { open<RecordActivity> { putExtra("id", rec.id) } }
            list.put(c, 8)
        }
    }

    private fun export() {
        if (shown.isEmpty()) return toast("Rien à exporter.")
        val file = try { Pdf.write(this, shown) } catch (e: Exception) { return alert("Export impossible", e.message ?: "Erreur d'écriture") }
        exported = file
        AlertDialog.Builder(this).setTitle("PDF créé (${shown.size} élément(s))")
            .setPositiveButton("Partager") { _, _ -> shareFile(file, "application/pdf") }
            .setNegativeButton("Enregistrer sur le téléphone") { _, _ ->
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf").putExtra(Intent.EXTRA_TITLE, file.name)
                try { startActivityForResult(i, 1) } catch (e: Exception) { toast("Aucune application de fichiers disponible.") }
            }.show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        val f = exported ?: return
        if (resultCode != RESULT_OK) return
        try {
            contentResolver.openOutputStream(uri)!!.use { out -> f.inputStream().use { it.copyTo(out) } }
            toast("PDF enregistré.")
        } catch (e: Exception) {
            alert("Enregistrement impossible", e.message ?: "Erreur d'écriture")
        }
    }
}

class RecordActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = Db.of(this)
        val r = db.get(intent.getLongExtra("id", -1)) ?: return finish()
        val body = column()
        val info = note("")
        fun describe() { info.text = "${r.type} · ${r.nature.label}\n${r.date()}\nMéthode : ${r.method}\n${r.details}" }
        describe()
        body.put(info, 0)
        if (r.image.isNotEmpty() && File(r.image).exists()) {
            val bmp = BitmapFactory.decodeFile(r.image, BitmapFactory.Options().apply { inSampleSize = 4 })
            if (bmp != null) body.put(ImageView(this).apply {
                setImageBitmap(bmp); contentDescription = "Photo conservée"; adjustViewBounds = true
                val o = android.media.ExifInterface(r.image).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1)
                rotation = if (o == 3) 180f else 0f
                if (o == 6 || o == 8) setImageBitmap(android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height,
                    android.graphics.Matrix().apply { setRotate(if (o == 6) 90f else 270f) }, true))
            }, 8, dp(260))
        }
        body.put(text("Titre", 13f, C.muted), 10); val title = body.put(input("Titre", r.title), 0)
        body.put(text("Résultat", 13f, C.muted)); val value = body.put(input("Résultat", r.value), 0)
        body.put(text("Notes", 13f, C.muted)); val notes = body.put(input("Notes", r.notes), 0)
        body.put(note("Si vous modifiez le résultat, il sera marqué comme valeur saisie."), 2)
        body.put(button("Enregistrer les modifications", C.green) {
            val v = value.text.toString().trim()
            if (v.isEmpty()) { value.error = "Le résultat ne peut pas être vide"; return@button }
            if (v != r.value) {
                r.details = "Valeur modifiée à la main. Résultat d'origine : ${r.value} (${r.nature.label}).\n${r.details}"
                r.value = v; r.nature = Nature.SAISIE
            }
            r.title = title.text.toString().trim().ifEmpty { r.type }
            r.notes = notes.text.toString().trim()
            db.update(r); describe(); toast("Modifications enregistrées")
        }, 12)
        body.put(button("Partager le texte") { shareText(r.asText()) })
        body.put(button("Supprimer", C.red) {
            confirm("Supprimer ?", "Cet élément et sa photo seront effacés.", "Supprimer") { db.delete(r); finish() }
        })
        screen(r.title, body)
    }
}
