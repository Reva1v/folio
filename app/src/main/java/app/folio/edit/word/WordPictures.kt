package app.folio.edit.word

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.util.Log
import java.io.File

/** Makes a chosen picture fit to be put into a document. */
internal object WordPictures {
    /** More than a printed page shows, and little enough for the file and the phone's memory. */
    private const val MOST = 2400
    private val kept = setOf("image/jpeg", "image/png", "image/gif")

    /**
     * [picked] as it is when Word can show it that way: a JPEG, PNG or GIF of a modest size that needs no turning.
     * Otherwise a new JPEG or PNG beside it, turned as its camera says and scaled down. Null when it cannot be read.
     * Not on the main thread.
     */
    fun prepare(picked: File): File? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(picked.path, bounds)
        val type = bounds.outMimeType
        val turn = if (type == "image/png" || type == "image/gif") ExifInterface.ORIENTATION_NORMAL
        else ExifInterface(picked.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val upright = turn == ExifInterface.ORIENTATION_NORMAL || turn == ExifInterface.ORIENTATION_UNDEFINED
        if (upright && type in kept && maxOf(bounds.outWidth, bounds.outHeight) in 1..MOST) picked
        else redraw(picked, png = type == "image/png" || type == "image/gif")
    } catch (e: Exception) {
        Log.w("FolioEdit", "the picture cannot be read", e)
        null
    } catch (e: OutOfMemoryError) {
        Log.w("FolioEdit", "the picture is too large", e)
        null
    }

    /** The decoder turns the picture as its EXIF says. */
    private fun redraw(picked: File, png: Boolean): File {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(picked)) { decoder, info, _ ->
            val side = maxOf(info.size.width, info.size.height)
            if (side > MOST) {
                decoder.setTargetSize(
                    (info.size.width.toLong() * MOST / side).toInt().coerceAtLeast(1),
                    (info.size.height.toLong() * MOST / side).toInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val clear = png || bitmap.hasAlpha()
        val into = File(picked.parentFile, picked.nameWithoutExtension + if (clear) "-word.png" else "-word.jpg")
        into.outputStream().use { bitmap.compress(if (clear) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
        return into
    }
}
