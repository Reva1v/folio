package app.folio.edit.sheet

import android.content.Context
import app.folio.data.Format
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

    /** Pivot tables, slicers, macros and the like are listed, with a copy as the first choice. */
    override suspend fun check(context: Context, file: File): Precheck = OfficeFiles.check(context, file)

    override fun create(host: EditHost): Editor = SheetEditor(host)
}
