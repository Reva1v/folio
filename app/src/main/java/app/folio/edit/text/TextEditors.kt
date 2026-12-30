package app.folio.edit.text

import android.content.Context
import app.folio.R
import app.folio.data.Format
import app.folio.edit.CopyReason
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorFactory
import app.folio.edit.Precheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object TextEditors : EditorFactory {
    override fun edits(name: String, format: Format) =
        format == Format.MARKDOWN || format == Format.TEXT || Format.extensionOf(name) in setOf("csv", "tsv")

    override suspend fun check(context: Context, file: File): Precheck = withContext(Dispatchers.IO) {
        if (file.length() > TextFile.MAX_BYTES) return@withContext Precheck(refuse = R.string.edit_text_too_large)
        val text = TextFile.read(file.readBytes()) ?: return@withContext Precheck(refuse = R.string.edit_text_not_text)
        Precheck(copyOnly = if (text.guessed) CopyReason.GUESSED_ENCODING else null)
    }

    override fun create(host: EditHost): Editor = TextEditor(host)
}
