package app.folio.edit.office

import android.content.Context
import app.folio.data.Format
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorFactory
import app.folio.edit.Precheck
import java.io.File

/**
 * [OfficeEditor] as it is, for Word, Excel and slides without their tools, to try the canvas on a phone. Only debug
 * builds list it (`debugOffice`), and only until the editors of packages F, G and H take the files: they come first.
 */
internal object PlainOfficeEditors : EditorFactory {
    private val extensions = setOf(
        "docx", "docm", "doc", "odt", "rtf", "xlsx", "xlsm", "xls", "xlsb", "ods", "pptx", "pptm", "ppt", "odp",
    )

    override fun edits(name: String, format: Format) =
        Format.extensionOf(name) in extensions && OfficeFiles.available

    override suspend fun check(context: Context, file: File): Precheck = OfficeFiles.check(context, file)

    override fun create(host: EditHost): Editor = OfficeEditor(host)
}
