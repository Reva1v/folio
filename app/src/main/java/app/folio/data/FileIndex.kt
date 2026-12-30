package app.folio.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

data class DocFile(
    val uri: Uri,
    val name: String,
    val path: String,
    val size: Long,
    val modified: Long,
) {
    val format = Format.ofName(name)
    val key = recordKey(name, size)
    val folder: String get() = path.substringBeforeLast('/', "")
}

/** Documents on the phone, from the system's own index. */
class FileIndex(private val context: Context) {
    private val volume = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    suspend fun load(): List<DocFile> = withContext(Dispatchers.IO) {
        // Pictures, sound and video have their own apps; the library is about documents
        query(
            volume,
            "${FileColumns.MEDIA_TYPE} NOT IN (${FileColumns.MEDIA_TYPE_IMAGE}, ${FileColumns.MEDIA_TYPE_AUDIO}, " +
                "${FileColumns.MEDIA_TYPE_VIDEO}) AND (${FileColumns.SIZE} IS NULL OR ${FileColumns.SIZE} > 0)",
        ).filter { it.format != Format.UNKNOWN && it.format != Format.IMAGE }
    }

    suspend fun find(uri: Uri): DocFile? = withContext(Dispatchers.IO) { query(uri, null).firstOrNull() }

    private fun query(from: Uri, where: String?): List<DocFile> = buildList {
        val columns = arrayOf(
            FileColumns._ID, FileColumns.DISPLAY_NAME, FileColumns.DATA, FileColumns.SIZE, FileColumns.DATE_MODIFIED,
        )
        context.contentResolver.query(from, columns, where, null, null)?.use { c ->
            while (c.moveToNext()) {
                val path = c.getString(2) ?: continue
                val name = c.getString(1) ?: path.substringAfterLast('/')
                // A file copied over USB is listed before the system has read its size and date
                val fresh = if (c.isNull(3)) File(path) else null
                val size = fresh?.length() ?: c.getLong(3)
                val modified = fresh?.lastModified() ?: (c.getLong(4) * 1000)
                add(DocFile(ContentUris.withAppendedId(volume, c.getLong(0)), name, path, size, modified))
            }
        }
    }

    /** Moves the file to the phone's own bin, which keeps it for 30 days. */
    suspend fun trash(file: DocFile): Boolean = withContext(Dispatchers.IO) {
        val bin = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, 1) }
        runCatching { context.contentResolver.update(file.uri, bin, null, null) > 0 }.getOrDefault(false)
    }

    suspend fun rename(file: DocFile, name: String): Boolean = withContext(Dispatchers.IO) {
        val target = File(file.folder, name)
        val done = !target.exists() && File(file.path).renameTo(target)
        if (done) {
            suspendCancellableCoroutine { go ->
                val paths = arrayOf(file.path, target.path)
                var left = paths.size
                MediaScannerConnection.scanFile(context, paths, null) { _, _ -> synchronized(paths) { if (--left == 0) go.resume(Unit) } }
            }
        }
        done
    }
}
