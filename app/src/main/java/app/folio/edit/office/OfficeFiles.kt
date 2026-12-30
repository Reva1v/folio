package app.folio.edit.office

import android.content.Context
import android.util.Log
import android.widget.Toast
import app.folio.R
import app.folio.edit.ComplexPart
import app.folio.edit.CopyReason
import app.folio.edit.Precheck
import app.folio.edit.ZipParts
import app.folio.exact.edit.OfficeSession
import app.folio.ui.Icons
import dalvik.system.BaseDexClassLoader
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * Whether the engine or this editor went while a picker was on the screen, so that the picture has nowhere to go. Says so
 * then, by a toast: the editor's own messages are gone with it.
 */
internal fun OfficeCanvasState.lostPicture(context: Context): Boolean {
    if (scope.isActive && !session.died.isCompleted) return false
    Toast.makeText(context, R.string.office_picture_lost, Toast.LENGTH_LONG).show()
    return true
}

/** What Word, Excel and slides know about a file before the engine opens it. */
object OfficeFiles {
    /** Whether this build carries the engine for this phone. Without it there is no pencil. */
    val available: Boolean by lazy {
        (OfficeFiles::class.java.classLoader as? BaseDexClassLoader)?.findLibrary("lo-native-code") != null
    }

    /**
     * The check before editing (plan.md): by the names in the package, what saving may change, and whether only a copy
     * may be saved. [file] is the working copy, named with the extension of the original.
     */
    suspend fun check(context: Context, file: File): Precheck = withContext(Dispatchers.IO) {
        if (!available || !OfficeSession.available(context)) return@withContext Precheck(refuse = R.string.office_no_engine)
        val extension = file.extension.lowercase()
        try {
            val head = ByteArray(4)
            file.inputStream().use { it.read(head) }
            when {
                head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte() -> packaged(file, extension)
                head.contentEquals(OLE) && extension in PACKAGES && encrypted(file) ->
                    // The editor asks for the password itself.
                    if (extension in PROTECTED) Precheck(copyOnly = CopyReason.PASSWORD)
                    else Precheck(refuse = R.string.office_password_format)
                extension == "xlsb" -> Precheck(copyOnly = CopyReason.FORMAT_NOT_WRITABLE)
                else -> Precheck()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            Precheck(refuse = R.string.office_too_big)
        } catch (e: Exception) {
            Log.w("FolioEdit", "the file cannot be checked", e)
            Precheck(refuse = R.string.office_damaged)
        }
    }

    private fun packaged(file: File, extension: String): Precheck = ZipParts(file).use { zip ->
        // An encrypted OpenDocument says so in its manifest, and the engine's way with its password was not tried.
        if (zip.text("META-INF/manifest.xml")?.contains("encryption-data") == true) {
            return@use Precheck(refuse = R.string.office_password_format)
        }
        val found = ArrayList<ComplexPart>()
        fun count(part: Regex) = zip.names.count(part::matches)
        fun add(count: Int, name: Int, icon: androidx.compose.ui.graphics.vector.ImageVector) {
            if (count > 0) found += ComplexPart(icon, name, count)
        }
        add(count(Regex(".*/diagrams/data\\d*\\.xml")), R.string.office_smartart, Icons.Shapes)
        add(count(Regex("ppt/embeddings/.+")), R.string.office_embedded, Icons.File)
        add(count(Regex("xl/pivotTables/[^/]+\\.xml")), R.string.office_pivot, Icons.Table)
        add(count(Regex("xl/slicers/[^/]+\\.xml")), R.string.office_slicers, Icons.Filter)
        if (extension.startsWith("xls")) {
            val sheets = zip.names.filter { it.startsWith("xl/worksheets/") && it.endsWith(".xml") }
            add(sheets.sumOf { zip.count(it, "x14:sparklineGroup") }, R.string.office_sparklines, Icons.Sigma)
            add(count(Regex("xl/charts/chart(Ex)?\\d*\\.xml")), R.string.office_charts, Icons.Image)
            // Discussions come back as plain notes: replies and their authors are lost.
            val threads = zip.names.filter { it.startsWith("xl/threadedComments/") && it.endsWith(".xml") }
            add(threads.sumOf { zip.count(it, "threadedComment") }, R.string.office_threads, Icons.Note)
        }
        val macros = zip.names.any { it.endsWith("vbaProject.bin") }
        add(if (macros) 1 else 0, R.string.office_macros, Icons.File)
        add(count(Regex(".*/activeX/activeX\\d*\\.xml")), R.string.office_activex, Icons.Settings)
        add(count(Regex(".*/media/[^/]+\\.(mp4|m4v|mov|avi|wmv|mpe?g|mp3|wav|m4a|wma)", RegexOption.IGNORE_CASE)), R.string.office_video, Icons.Play)
        add(count(Regex("_xmlsignatures/sig\\d*\\.xml")), R.string.office_signature, Icons.Signature)
        Precheck(
            found,
            when {
                extension == "xlsb" -> CopyReason.FORMAT_NOT_WRITABLE
                // The first choice for a file with macros is a copy without them.
                macros && extension in setOf("docm", "xlsm", "pptm") -> CopyReason.MACROS
                else -> null
            },
        )
    }

    /** An OOXML package under a password is an OLE2 file with a stream of this name in its directory. */
    private fun encrypted(file: File): Boolean {
        val name = "EncryptedPackage".toByteArray(Charsets.UTF_16LE)
        val buffer = ByteArray(1 shl 16)
        var matched = 0
        var read = 0L
        file.inputStream().use { input ->
            while (read < MOST) {
                val count = input.read(buffer)
                if (count < 0) return false
                for (i in 0 until count) {
                    // The first letter occurs nowhere else in the name, so a miss never has to step back further.
                    matched = if (buffer[i] == name[matched]) matched + 1 else if (buffer[i] == name[0]) 1 else 0
                    if (matched == name.size) return true
                }
                read += count
            }
        }
        return false
    }

    /** The formats whose password the engine can write back. */
    internal val PROTECTED = setOf("docx", "xlsx", "pptx")
    private val PACKAGES = setOf("docx", "docm", "dotx", "xlsx", "xlsm", "xlsb", "xltx", "pptx", "pptm", "ppsx", "potx")
    private val OLE = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())
    /** The directory of an OLE2 file may stand at its very end. */
    private const val MOST = 512L shl 20
}
