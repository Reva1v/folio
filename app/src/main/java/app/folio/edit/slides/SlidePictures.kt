package app.folio.edit.slides

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Longer than a slide is ever shown; a camera's picture at its full size would cost the engine its memory. */
private const val LONGEST = 3000

/**
 * [picked] as the engine takes it: upright, in a format every program knows, not huge. The engine does not turn a
 * picture by what the camera wrote about it. Returns [picked] itself when nothing has to be done, null when it is not a
 * picture.
 */
internal suspend fun uprightPicture(picked: File): File? = withContext(Dispatchers.IO) {
    try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(picked.path, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        val usual = bounds.outMimeType in setOf("image/jpeg", "image/png", "image/gif")
        val turned = ExifInterface(picked).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) > 1
        if (usual && !turned && longest in 1..LONGEST) return@withContext picked
        // The decoder turns the picture itself.
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(picked)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val side = maxOf(info.size.width, info.size.height)
            if (side > LONGEST) decoder.setTargetSampleSize((side + LONGEST - 1) / LONGEST)
        }
        val sharp = bitmap.hasAlpha()
        val out = File(picked.parentFile, "${picked.nameWithoutExtension}-up.${if (sharp) "png" else "jpg"}")
        out.outputStream().use {
            bitmap.compress(if (sharp) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 92, it)
        }
        bitmap.recycle()
        out
    } catch (_: IOException) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
