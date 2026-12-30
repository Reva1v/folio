package app.folio.edit.word

import android.content.Context
import app.folio.data.Format
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorFactory
import app.folio.edit.Precheck
import app.folio.edit.office.OfficeFiles
import java.io.File

/** Word documents and their relatives. */
object WordEditors : EditorFactory {
    private val extensions = setOf("docx", "docm", "doc", "odt", "rtf")

    override fun edits(name: String, format: Format) =
        Format.extensionOf(name) in extensions && OfficeFiles.available

    override suspend fun check(context: Context, file: File): Precheck = OfficeFiles.check(context, file)

    override fun create(host: EditHost): Editor = WordEditor(host)
}
