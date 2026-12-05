package cm.measurex.app

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

/** Écran capable d'obtenir une photo (appareil photo ou galerie) dans [photoFile]. */
abstract class PhotoSource : Activity() {
    protected abstract val photoFile: File
    protected abstract fun onPhoto()
    private val captureFile get() = File(shareDir(this), "capture.jpg")

    protected fun takePhoto() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
            return
        }
        val f = captureFile
        f.delete(); f.createNewFile()
        val uri = ShareProvider.uri(f)
        val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
        intent.clipData = ClipData.newRawUri("photo", uri)
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivityForResult(intent, 2) } catch (e: Exception) { alert("Appareil photo indisponible", "Choisissez une photo dans la galerie.") }
    }

    protected fun pick() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        try { startActivityForResult(i, 3) } catch (e: Exception) { alert("Galerie indisponible", "Aucune application ne peut fournir d'image.") }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) takePhoto()
        else alert("Caméra non autorisée", "Vous pouvez choisir une photo avec « Galerie », ou autoriser la caméra dans les réglages Android de l'application.")
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode != RESULT_OK) { if (requestCode == 2) captureFile.delete(); return }
        val uri = if (requestCode == 3) data?.data ?: return else null
        // Copie hors du fil principal, vers un fichier temporaire : la photo en cours reste intacte en cas d'échec.
        Thread {
            val tmp = File(cacheDir, photoFile.name + ".tmp")
            val error = try {
                if (uri == null) {
                    require(captureFile.length() > 0) { "La photo est vide." }
                    captureFile.copyTo(tmp, true)
                    captureFile.delete()
                } else contentResolver.openInputStream(uri)!!.use { input -> FileOutputStream(tmp).use { input.copyTo(it) } }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(tmp.path, o)
                require(o.outWidth > 0) { "Ce fichier n'est pas une image lisible." }
                require(tmp.renameTo(photoFile)) { "Impossible d'enregistrer l'image." }
                null
            } catch (e: Exception) {
                e.message ?: "Impossible de lire cette image."
            } finally { tmp.delete() }
            runOnUiThread {
                if (isFinishing) { photoFile.delete(); return@runOnUiThread }
                if (isDestroyed) return@runOnUiThread
                if (error == null) onPhoto() else alert("Image illisible", error)
            }
        }.start()
    }
}

/** Efface les photos de travail laissées par une fermeture brutale. Les photos de l'historique ne sont pas touchées. */
fun clearWorkPhotos(context: android.content.Context) {
    context.cacheDir.listFiles()?.filter { f -> listOf("photo.jpg", "reco", "analyse", "ar.jpg", "scan.jpg", "direct.jpg", "transfert.jpg").any { f.name.startsWith(it) } }?.forEach { it.delete() }
    File(shareDir(context), "capture.jpg").delete()
}

/** Charge une image réduite à [max] px au plus et redressée selon ses données EXIF. */
fun decodeUpright(f: File, max: Int): Bitmap? {
    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, o)
    var sample = 1
    while (Math.max(o.outWidth, o.outHeight) / sample > max) sample *= 2
    val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val orientation = ExifInterface(f.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    val m = Matrix()
    when (orientation) {
        2 -> m.setScale(-1f, 1f)
        3 -> m.setRotate(180f)
        4 -> m.setScale(1f, -1f)
        5 -> { m.setRotate(90f); m.postScale(-1f, 1f) }
        6 -> m.setRotate(90f)
        7 -> { m.setRotate(270f); m.postScale(-1f, 1f) }
        8 -> m.setRotate(270f)
        else -> return b
    }
    return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
}
