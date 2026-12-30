package app.folio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.LruCache
import android.util.Size
import androidx.pdf.SandboxedPdfLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.zip.ZipFile

/** First pages for the library: one at a time, small, kept on disk. */
class Thumbnails(private val context: Context) {
    private val memory = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val none: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val turn = Semaphore(1)
    private val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }

    fun cached(file: DocFile): Bitmap? = memory[id(file)]

    suspend fun load(file: DocFile): Bitmap? {
        val id = id(file)
        memory[id]?.let { return it }
        if (id in none) return null
        return withContext(Dispatchers.IO) {
            val saved = File(dir, digest(id))
            val picture = BitmapFactory.decodeFile(saved.path) ?: turn.withPermit {
                val made = try {
                    make(file)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                made?.also { b -> saved.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 85, it) } }
            }
            if (picture == null) none += id else memory.put(id, picture)
            picture
        }
    }

    private suspend fun make(file: DocFile): Bitmap? = when (file.format) {
        Format.PDF -> if (file.size > BIGGEST_PDF) null else firstPage(file)
        Format.DOCX, Format.SLIDES, Format.SHEET -> savedInside(file)
        else -> null
    }

    private suspend fun firstPage(file: DocFile): Bitmap = SandboxedPdfLoader(context).openDocument(file.uri).use { doc ->
        val page = doc.getPageInfo(0)
        doc.getPageBitmapSource(0).use { it.getBitmap(Size(WIDTH, (WIDTH * page.height / page.width).coerceIn(1, WIDTH * 2))) }
    }

    /** Office can save a picture of the first page inside the file. */
    private fun savedInside(file: DocFile): Bitmap? = ZipFile(file.path).use { zip ->
        val entry = zip.getEntry("docProps/thumbnail.jpeg") ?: return null
        zip.getInputStream(entry).use { BitmapFactory.decodeStream(it) }?.takeUnless(::blank)
    }

    /** Some programs save an empty white picture, which says less than the format's own card. */
    private fun blank(picture: Bitmap): Boolean {
        val small = Bitmap.createScaledBitmap(picture, 16, 16, true)
        val greens = (0 until 256).map { Color.green(small.getPixel(it % 16, it / 16)) }
        return greens.max() - greens.min() < 12
    }

    private fun id(file: DocFile) = "${file.path}|${file.size}|${file.modified}"

    private fun digest(id: String) =
        MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val WIDTH = 480
        const val BIGGEST_PDF = 100L * 1024 * 1024
    }
}
