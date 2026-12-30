package app.folio.edit

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.vector.ImageVector
import app.folio.data.Format
import app.folio.edit.office.debugOffice
import app.folio.edit.pdf.PdfEditors
import app.folio.edit.sheet.SheetEditors
import app.folio.edit.slides.SlidesEditors
import app.folio.edit.text.TextEditors
import app.folio.edit.word.WordEditors
import app.folio.viewer.OpenedFile
import kotlinx.coroutines.CoroutineScope
import java.io.File

/** Knows a kind of files before anything is opened. One object per package, listed in [Editors]. */
interface EditorFactory {
    fun edits(name: String, format: Format): Boolean

    /** Reads [file] quickly, off the main thread. Runs before editing starts. */
    suspend fun check(context: Context, file: File): Precheck

    fun create(host: EditHost): Editor
}

/** [refuse] is the string that says why the file cannot be edited at all. */
class Precheck(val complex: List<ComplexPart> = emptyList(), val copyOnly: CopyReason? = null, val refuse: Int? = null)

/** An element of the file that editing may change, for the sheet shown before it. [name] is a string resource. */
class ComplexPart(val icon: ImageVector, val name: Int, val count: Int)

enum class CopyReason { READ_ONLY, PASSWORD, GUESSED_ENCODING, FORMAT_NOT_WRITABLE, MACROS }

/** What the shell gives an editor. */
interface EditHost {
    val context: Context
    val scope: CoroutineScope          // cancelled on close
    val file: OpenedFile

    /** The system photo picker; the picture is copied into the draft folder. */
    suspend fun pickImage(): File?

    suspend fun pickFile(vararg mimes: String): Uri?

    /** Saves a file the editor made (pages of a PDF) through the copy sheet. */
    suspend fun saveAside(file: File, name: String): Boolean
}

object Editors {
    // The plain office editor of debug builds comes last: it only gets what no package takes yet.
    private val all: List<EditorFactory> =
        listOf(TextEditors, PdfEditors, WordEditors, SheetEditors, SlidesEditors) + listOfNotNull(debugOffice)

    /** Null: the file cannot be edited, and the viewer shows no pencil. */
    fun of(name: String, format: Format): EditorFactory? = all.firstOrNull { it.edits(name, format) }
}
