package app.folio.edit

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.Process
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import app.folio.viewer.OpenedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume

/** What a file looked like: to notice that another program changed it. */
data class Fingerprint(val size: Long, val modified: Long, val sha256: String)

/** Where the changes can go. */
sealed interface SaveTarget {
    data class OnPhone(val path: String) : SaveTarget
    data class Provider(val uri: Uri) : SaveTarget
    data class CopyOnly(val reason: CopyReason) : SaveTarget
    data object NewFile : SaveTarget
}

sealed interface SaveResult {
    data class Saved(val fingerprint: Fingerprint) : SaveResult

    /** Another program changed or removed the original since editing began. Nothing was written. */
    data object Changed : SaveResult
    data class NoSpace(val missing: Long) : SaveResult

    /** [intact]: the original holds its old bytes. When false, the draft and its backup must stay. */
    data class Failed(val intact: Boolean, val cause: Throwable) : SaveResult
}

/**
 * The only code that writes over a user's file. The rule of all of it: whatever fails and wherever the process dies, a
 * complete old or new version stays on the phone.
 */
class SaveStore(private val context: Context) {
    private val resolver get() = context.contentResolver

    /** Where [file] can be saved. [copyOnly] is what the editor's check found. */
    suspend fun target(file: OpenedFile, copyOnly: CopyReason?): SaveTarget = withContext(Dispatchers.IO) {
        val path = file.doc?.path ?: file.uri.takeIf { it.scheme == "file" }?.path
        when {
            copyOnly != null -> SaveTarget.CopyOnly(copyOnly)
            path != null && Environment.isExternalStorageManager() && File(path).canWrite() -> SaveTarget.OnPhone(path)
            writable(file.uri) -> SaveTarget.Provider(file.uri)
            else -> SaveTarget.CopyOnly(CopyReason.READ_ONLY)
        }
    }

    private fun writable(uri: Uri): Boolean = runCatching {
        if (uri.scheme != "content") return false
        val granted = context.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        if (granted != PackageManager.PERMISSION_GRANTED) return false
        if (!DocumentsContract.isDocumentUri(context, uri)) return true
        resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use {
            it.moveToFirst() && it.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0
        } == true
    }.getOrDefault(false)

    /** Copies the original into [into], the editor's working copy, and says what it looked like. */
    suspend fun copyIn(file: OpenedFile, target: SaveTarget, into: File): Fingerprint = withContext(Dispatchers.IO) {
        val path = (target as? SaveTarget.OnPhone)?.path
        // Read before the bytes: a change during the copy then shows as a difference
        val modified = path?.let { File(it).lastModified() } ?: 0
        val source = if (path != null) FileInputStream(path) else read(file.uri)
        val hash = source.use { copy(it, into) }
        Fingerprint(into.length(), modified, hash)
    }

    /**
     * Puts [written], a checked file, in the place of the original. [backup] is where the old bytes go when the place
     * cannot be replaced at once. [force] saves over another program's change, after the user said so. [replacing] is
     * told true just before the original itself is written and false when it is whole again.
     */
    suspend fun replace(
        target: SaveTarget, written: File, original: Fingerprint, backup: File, force: Boolean = false,
        replacing: (Boolean) -> Unit = {},
    ): SaveResult = withContext(Dispatchers.IO + NonCancellable) {
        try {
            when (target) {
                is SaveTarget.OnPhone -> onPhone(File(target.path), written, original, backup, force, replacing)
                is SaveTarget.Provider -> inPlace(uriPlace(target.uri), written, original, backup, force, replacing)
                else -> SaveResult.Failed(true, IllegalStateException("no original to replace"))
            }
        } catch (e: Exception) {
            // Everything that writes the original catches its own failures: here it was not touched
            SaveResult.Failed(true, e)
        }
    }

    private suspend fun onPhone(
        target: File, written: File, original: Fingerprint, backup: File, force: Boolean, replacing: (Boolean) -> Unit,
    ): SaveResult {
        fun unchanged() = target.isFile &&
            (target.length() == original.size && target.lastModified() == original.modified || hash(target) == original.sha256)
        if (!force && !unchanged()) return SaveResult.Changed
        val folder = target.parentFile ?: return SaveResult.Failed(true, IOException("no folder"))
        val missing = written.length() * 2 - folder.usableSpace
        if (missing > 0) return SaveResult.NoSpace(missing)
        val temp = File(folder, tempName(target.name))
        try {
            val hash = FileInputStream(written).use { copy(it, temp) }
            if (temp.length() != written.length()) throw IOException("short write")
            // Writing took time: look once more just before the swap
            if (!force && !unchanged()) return SaveResult.Changed
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (e: IOException) {
                // Some cards refuse to rename over a file
                temp.delete()
                return inPlace(filePlace(target), written, original, backup, force, replacing)
            }
            // The phone's storage goes on showing the time of the file that was replaced
            target.setLastModified(System.currentTimeMillis())
            syncFolder(folder)
            val saved = Fingerprint(target.length(), target.lastModified(), hash)
            scan(target.path)
            return SaveResult.Saved(saved)
        } finally {
            temp.delete()
        }
    }

    /** A place whose bytes are read and overwritten: it cannot be replaced at once. */
    private class Place(val read: () -> InputStream, val write: (File) -> Unit, val modified: () -> Long)

    private fun filePlace(file: File) = Place(
        { FileInputStream(file) },
        { source -> FileInputStream(source).use { copy(it, file) } },
        { file.lastModified() },
    )

    private fun uriPlace(uri: Uri) = Place({ read(uri) }, { writeInto(uri, it) }, { 0 })

    private fun inPlace(
        place: Place, written: File, original: Fingerprint, backup: File, force: Boolean, replacing: (Boolean) -> Unit,
    ): SaveResult {
        val room = backup.parentFile?.usableSpace ?: 0
        val missing = original.size + written.length() - room
        if (missing > 0) return SaveResult.NoSpace(missing)
        val old = try {
            place.read().use { copy(it, backup) }
        } catch (e: FileNotFoundException) {
            // Gone: with «replace» there is nothing to lose
            if (!force) return SaveResult.Changed
            null
        }
        if (!force && old != original.sha256) return SaveResult.Changed
        val new = hash(written)
        replacing(true)
        return try {
            place.write(written)
            if (place.read().use { hash(it) } != new) throw IOException("reads back differently")
            replacing(false)
            SaveResult.Saved(Fingerprint(written.length(), place.modified(), new))
        } catch (e: Exception) {
            val restored = old == null || runCatching {
                place.write(backup)
                place.read().use { hash(it) } == old
            }.getOrDefault(false)
            if (restored) replacing(false)
            SaveResult.Failed(restored, e)
        }
    }

    private fun read(uri: Uri): InputStream = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())

    private fun writeInto(uri: Uri, source: File) {
        val descriptor = runCatching { resolver.openFileDescriptor(uri, "rwt") }.getOrNull()
            ?: resolver.openFileDescriptor(uri, "wt") ?: throw IOException("cannot open for writing")
        descriptor.use {
            val out = FileOutputStream(it.fileDescriptor)
            FileInputStream(source).use { input -> input.copyTo(out) }
            out.flush()
            val regular = runCatching { OsConstants.S_ISREG(Os.fstat(it.fileDescriptor).st_mode) }.getOrDefault(false)
            if (regular) {
                // A provider that ignored "t" would leave the old tail
                Os.ftruncate(it.fileDescriptor, source.length())
                out.fd.sync()
            }
            it.checkError()
        }
    }

    /** Writes [written] as a new file in [folder], never over an existing one. Returns where it went. */
    suspend fun copyTo(written: File, folder: File, name: String): File = withContext(Dispatchers.IO + NonCancellable) {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("cannot make $folder")
        val temp = File(folder, tempName(name))
        try {
            FileInputStream(written).use { copy(it, temp) }
            if (temp.length() != written.length()) throw IOException("short write")
            var number = 1
            var target = File(folder, name)
            // Takes the name for ourselves before anything is put there
            while (!target.createNewFile()) target = File(folder, numbered(name, ++number))
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } catch (e: IOException) {
                try {
                    FileInputStream(temp).use { copy(it, target) }
                } catch (failed: IOException) {
                    target.delete()
                    throw failed
                }
            }
            syncFolder(folder)
            scan(target.path)
            target
        } finally {
            temp.delete()
        }
    }

    /** Writes [written] into a document the system picker has just created; removes it when that fails. */
    suspend fun copyTo(written: File, uri: Uri): Unit = withContext(Dispatchers.IO + NonCancellable) {
        try {
            writeInto(uri, written)
            if (read(uri).use { hash(it) } != hash(written)) throw IOException("reads back differently")
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }
            throw e
        }
    }

    /** The system's own uri of a file on the phone, after it was told about it; null when it does not list the file. */
    suspend fun scan(path: String): Uri? = withTimeoutOrNull(5_000) {
        suspendCancellableCoroutine { go ->
            MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, uri -> go.resume(uri) }
        }
    }

    private fun syncFolder(folder: File) {
        runCatching {
            val descriptor = Os.open(folder.path, OsConstants.O_RDONLY, 0)
            try {
                Os.fsync(descriptor)
            } finally {
                Os.close(descriptor)
            }
        }
    }

    companion object {
        /** Copies into a file, to the disk itself, and returns the hash of the bytes. */
        fun copy(from: InputStream, to: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            FileOutputStream(to).use { out ->
                val buffer = ByteArray(1 shl 16)
                while (true) {
                    val n = from.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    out.write(buffer, 0, n)
                }
                out.flush()
                out.fd.sync()
            }
            return digest.digest().hex()
        }

        fun hash(file: File): String = FileInputStream(file).use { hash(it) }

        private fun hash(from: InputStream): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = from.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            return digest.digest().hex()
        }

        private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

        /** «.name.folio-<uuid>», the name cut so that the whole fits the 255 bytes of a file system. */
        private fun tempName(name: String): String {
            var short = name
            while (short.toByteArray().size > 200) short = short.dropLast(1)
            return ".$short.folio-${UUID.randomUUID()}"
        }

        /** «report.docx», 2 → «report 2.docx». */
        fun numbered(name: String, number: Int): String {
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            return name.substring(0, dot) + " " + number + name.substring(dot)
        }
    }
}
