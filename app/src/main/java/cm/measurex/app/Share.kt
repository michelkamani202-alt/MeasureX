package cm.measurex.app

import android.app.Activity
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream

/** Donne un accès temporaire aux seuls fichiers du dossier de partage. */
class ShareProvider : ContentProvider() {
    private fun file(uri: Uri): File {
        val name = uri.lastPathSegment ?: throw FileNotFoundException()
        if (name != File(name).name || name.startsWith(".")) throw FileNotFoundException(name)
        return File(shareDir(context!!), name)
    }

    override fun onCreate() = true
    override fun getType(uri: Uri) = mimeOf(uri.toString())
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode))

    override fun query(uri: Uri, projection: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val f = file(uri)
        return MatrixCursor(cols).apply {
            addRow(cols.map { c ->
                when (c) { OpenableColumns.DISPLAY_NAME -> f.name; OpenableColumns.SIZE -> f.length(); else -> null }
            }.toTypedArray())
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object {
        fun mimeOf(name: String) = when (name.substringAfterLast('.').lowercase()) {
            "pdf" -> "application/pdf"
            "jpg" -> "image/jpeg"
            "glb" -> "model/gltf-binary"
            "stl" -> "model/stl"
            "obj" -> "model/obj"
            else -> "application/octet-stream"
        }

        fun uri(f: File): Uri = Uri.parse("content://cm.measurex.files/" + Uri.encode(f.name))
    }
}

fun Activity.shareText(text: String) {
    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Partager"))
}

fun Activity.shareFile(f: File, mime: String) {
    val uri = ShareProvider.uri(f)
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
    send.clipData = ClipData.newRawUri(f.name, uri)
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, "Partager"))
}

object Pdf {
    private const val W = 595
    private const val H = 842
    private const val M = 40

    fun write(context: Context, records: List<Record>): File {
        val doc = PdfDocument()
        val paint = TextPaint().apply { color = Color.BLACK; textSize = 11f; isAntiAlias = true }
        var number = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create())
        var y = M
        fun newPage() {
            doc.finishPage(page)
            number++
            page = doc.startPage(PdfDocument.PageInfo.Builder(W, H, number).create())
            y = M
        }
        fun block(text: String, size: Float, bold: Boolean) {
            paint.textSize = size
            paint.isFakeBoldText = bold
            for (line in text.split("\n")) {
                @Suppress("DEPRECATION")
                val layout = StaticLayout(line, paint, W - 2 * M, Layout.Alignment.ALIGN_NORMAL, 1.15f, 0f, false)
                for (i in 0 until layout.lineCount) {
                    val h = layout.getLineBottom(i) - layout.getLineTop(i)
                    if (y + h > H - M) newPage()
                    val canvas: Canvas = page.canvas
                    canvas.drawText(line, layout.getLineStart(i), layout.getLineEnd(i), M.toFloat(), (y + size), paint)
                    y += h
                }
            }
        }
        try {
            block("MEASUREX AI : rapport de mesures", 17f, true)
            block("Résultats indicatifs. Cet outil ne remplace pas un instrument de mesure certifié.", 9f, false)
            y += 12
            for (r in records) {
                if (y > H - 130) newPage()
                block(r.title, 13f, true)
                block(r.asText().substringAfter('\n'), 11f, false)
                y += 14
            }
            doc.finishPage(page)
            val file = File(shareDir(context), "MeasureX_rapport_${System.currentTimeMillis()}.pdf")
            FileOutputStream(file).use { doc.writeTo(it) }
            return file
        } finally {
            doc.close()
        }
    }
}
