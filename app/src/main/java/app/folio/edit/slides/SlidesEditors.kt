package app.folio.edit.slides

import android.content.Context
import app.folio.data.Format
import app.folio.edit.EditException
import app.folio.edit.EditFailure
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorFactory
import app.folio.edit.Precheck
import java.io.File

/** A stub until package H of specs/003-editing: it edits nothing yet, so no file gets a pencil from it. */
object SlidesEditors : EditorFactory {
    override fun edits(name: String, format: Format) = false

    override suspend fun check(context: Context, file: File) = Precheck()

    override fun create(host: EditHost): Editor = throw EditException(EditFailure.UNAVAILABLE)
}
