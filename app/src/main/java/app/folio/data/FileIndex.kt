package app.folio.data

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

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
        val columns = arrayOf(
            FileColumns._ID, FileColumns.DISPLAY_NAME, FileColumns.DATA, FileColumns.SIZE, FileColumns.DATE_MODIFIED,
        )
        // Pictures, sound and video have their own apps; the library is about documents
        val documents = "${FileColumns.MEDIA_TYPE} NOT IN (${FileColumns.MEDIA_TYPE_IMAGE}, " +
            "${FileColumns.MEDIA_TYPE_AUDIO}, ${FileColumns.MEDIA_TYPE_VIDEO}) AND ${FileColumns.SIZE} > 0"
        buildList {
            context.contentResolver.query(volume, columns, documents, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(2) ?: continue
                    val name = c.getString(1) ?: path.substringAfterLast('/')
                    if (Format.ofName(name) == Format.UNKNOWN) continue
                    add(
                        DocFile(
                            ContentUris.withAppendedId(volume, c.getLong(0)), name, path, c.getLong(3),
                            c.getLong(4) * 1000,
                        ),
                    )
                }
            }
        }
    }

    suspend fun delete(file: DocFile): Boolean = withContext(Dispatchers.IO) {
        val gone = File(file.path).delete()
        if (gone) runCatching { context.contentResolver.delete(file.uri, null, null) }
        gone
    }
}
