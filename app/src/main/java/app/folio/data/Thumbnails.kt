package app.folio.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.PowerManager
import android.util.LruCache
import android.util.Size
import androidx.pdf.SandboxedPdfLoader
import app.folio.exact.preview.Previewer
import app.folio.exact.preview.Previewer.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile

/**
 * Pictures of the beginnings of files for the library: one drawn at a time, small, kept on disk. PDF pages are drawn
 * here; Office files by [Previewer], in a process of its own and only while the library is in front (specs/005).
 */
class Thumbnails(private val context: Context) {
    private val memory = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val none: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val dir = File(context.cacheDir, "thumbs").apply { mkdirs() }

    fun cached(file: DocFile): Bitmap? = memory[id(file)]

    suspend fun load(file: DocFile): Bitmap? {
        val id = id(file)
        memory[id]?.let { return it }
        if (id in none) return null
        return withContext(Dispatchers.IO) {
            tidy()
            // PDF pictures keep their old names; the rest are drawn anew when the drawing changes.
            val saved = File(dir, digest(if (file.format == Format.PDF) id else "$id|$DRAWING"))
            val picture = read(saved) ?: when (file.format) {
                Format.PDF -> pdf(file, saved)
                Format.DOCX, Format.SLIDES -> savedInside(file, saved) ?: drawn(file, saved)
                Format.PROSE, Format.OLD_SLIDES, Format.SHEET -> drawn(file, saved)
                else -> null
            }
            if (picture != null) memory.put(id, picture)
            // A file that is only waiting for the battery saver to end is asked for again.
            else if (!saving()) none += id
            picture
        }
    }

    private fun read(saved: File): Bitmap? {
        if (!saved.isFile) return null
        // The cache drops what was not shown for the longest.
        saved.setLastModified(System.currentTimeMillis())
        return BitmapFactory.decodeFile(saved.path)
    }

    private fun keep(picture: Bitmap, saved: File) {
        saved.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        stored.incrementAndGet()
    }

    private suspend fun pdf(file: DocFile, saved: File): Bitmap? = if (file.size > BIGGEST_PDF) null else turn.withPermit {
        try {
            firstPage(file).also { keep(it, saved) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun firstPage(file: DocFile): Bitmap = SandboxedPdfLoader(context).openDocument(file.uri).use { doc ->
        val page = doc.getPageInfo(0)
        doc.getPageBitmapSource(0).use { it.getBitmap(Size(WIDTH, (WIDTH * page.height / page.width).coerceIn(1, WIDTH * 2))) }
    }

    /** Office can save a picture of the first page inside the file: taken when it is good, as it costs next to nothing. */
    private fun savedInside(file: DocFile, saved: File): Bitmap? = try {
        ZipFile(file.path).use { zip ->
            val entry = zip.getEntry("docProps/thumbnail.jpeg")
            val picture = entry?.let { zip.getInputStream(it).use(BitmapFactory::decodeStream) }
            picture?.takeIf { maxOf(it.width, it.height) >= SMALLEST_INSIDE && !blank(it) }?.also { keep(it, saved) }
        }
    } catch (_: Exception) {
        null
    }

    /** Some programs save an empty white picture, which says less than the format's own card. */
    private fun blank(picture: Bitmap): Boolean {
        val small = Bitmap.createScaledBitmap(picture, 16, 16, true)
        val greens = (0 until 256).map { Color.green(small.getPixel(it % 16, it / 16)) }
        return greens.max() - greens.min() < 12
    }

    private suspend fun drawn(file: DocFile, saved: File): Bitmap? {
        // A file that failed once is not tried again until it changes: its name here holds its size and date.
        val refused = File(dir, saved.name + REFUSED)
        if (refused.exists()) {
            refused.setLastModified(System.currentTimeMillis())
            return null
        }
        val source = File(file.path)
        if (!source.canRead()) return null
        // Cards flung past are gone before this ends, and cost nothing.
        delay(LINGER_MILLIS)
        val previewer = Previewer.of(context)
        while (true) {
            Previewer.allowed.first { it }
            if (saving()) return null
            val outcome = turn.withPermit {
                // Once begun it is finished and kept, also when the card has left the screen meanwhile.
                withContext(NonCancellable) {
                    val part = File(dir, saved.name + PART)
                    previewer.draw(source, part).also {
                        if (it == Outcome.DRAWN && part.renameTo(saved)) stored.incrementAndGet() else part.delete()
                        if (it == Outcome.NEVER) refused.createNewFile()
                    }
                }
            }
            if (outcome != Outcome.INTERRUPTED) return read(saved)
        }
    }

    private fun saving() = context.getSystemService(PowerManager::class.java).isPowerSaveMode

    /** Keeps the cache within its limits: once in a run of the app and then after every so many new pictures. */
    private fun tidy() {
        if (stored.get() < TIDY_EVERY) return
        stored.set(0)
        val old = System.currentTimeMillis() - 60 * 60 * 1000
        val files = dir.listFiles().orEmpty()
            .filter { !(it.name.endsWith(PART) && it.lastModified() < old && it.delete()) }
            .map { Triple(it, it.lastModified(), it.length()) }
            .sortedByDescending { it.second }
        var bytes = 0L
        files.forEachIndexed { index, (file, _, length) ->
            bytes += length
            if (bytes > CACHE_BYTES || index >= CACHE_FILES) file.delete()
        }
    }

    private fun id(file: DocFile) = "${file.path}|${file.size}|${file.modified}"

    private fun digest(id: String) =
        MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

    private companion object {
        const val WIDTH = 480
        const val BIGGEST_PDF = 100L * 1024 * 1024
        const val SMALLEST_INSIDE = 200

        /** To be raised when the pictures of Office files are drawn differently: then failed files are tried again. */
        const val DRAWING = 1
        const val REFUSED = ".no"
        const val PART = ".part"
        const val LINGER_MILLIS = 250L
        const val CACHE_BYTES = 48L * 1024 * 1024
        const val CACHE_FILES = 2000
        const val TIDY_EVERY = 100

        /** One file at a time, whichever screen asks. */
        val turn = Semaphore(1)

        /** Pictures written since the cache was last looked through; it is looked through at the first load. */
        val stored = AtomicInteger(TIDY_EVERY)
    }
}
