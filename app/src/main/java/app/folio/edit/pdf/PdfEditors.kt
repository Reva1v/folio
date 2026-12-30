package app.folio.edit.pdf

import android.content.Context
import app.folio.R
import app.folio.data.Format
import app.folio.edit.CopyReason
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorFactory
import app.folio.edit.Precheck
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PdfEditors : EditorFactory {
    override fun edits(name: String, format: Format) = format == Format.PDF

    override suspend fun check(context: Context, file: File): Precheck = withContext(Dispatchers.IO) {
        PDFBoxResourceLoader.init(context.applicationContext)
        try {
            openPdf(file, null).use { Precheck(copyOnly = if (it.isEncrypted) CopyReason.PASSWORD else null) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: InvalidPasswordException) {
            // The editor asks for the password itself
            Precheck(copyOnly = CopyReason.PASSWORD)
        } catch (_: OutOfMemoryError) {
            Precheck(refuse = R.string.pdf_too_big)
        } catch (_: Exception) {
            Precheck(refuse = R.string.pdf_damaged)
        }
    }

    override fun create(host: EditHost): Editor = PdfEditor(host)
}
