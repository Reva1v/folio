package app.folio.edit.sheet

import android.content.Context
import app.folio.data.Format
import app.folio.edit.CopyReason
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorFactory
import app.folio.edit.Precheck
import app.folio.edit.office.OfficeFiles
import java.io.File

/** Excel workbooks and their relatives, edited in the engine (package G of specs/003-editing). */
object SheetEditors : EditorFactory {
    private val extensions = setOf("xlsx", "xlsm", "xltx", "xls", "xlsb", "ods")

    override fun edits(name: String, format: Format) = Format.extensionOf(name) in extensions && OfficeFiles.available

    /**
     * Pivot tables, slicers, macros and the like are listed, with a copy as the first choice. The engine has no filter
     * that writes a template, so like xlsb it is only saved as a copy in xlsx.
     */
    override suspend fun check(context: Context, file: File): Precheck {
        val found = OfficeFiles.check(context, file)
        val template = file.extension.equals("xltx", ignoreCase = true)
        if (!template || found.refuse != null) return found
        return Precheck(found.complex, CopyReason.FORMAT_NOT_WRITABLE)
    }

    override fun create(host: EditHost): Editor = SheetEditor(host)
}
