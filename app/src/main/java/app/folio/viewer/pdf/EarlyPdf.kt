package app.folio.viewer.pdf

import android.content.Context
import android.net.Uri
import androidx.pdf.PdfDocument
import androidx.pdf.SandboxedPdfLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async

/**
 * A PDF asked for before there is a screen to show it on. The engine lives in a process of its own, and starting that
 * takes as long as drawing the first frame, so both go on at once.
 */
class EarlyPdf(context: Context, val uri: Uri) {
    private val opening: Deferred<PdfDocument> = scope.async { SandboxedPdfLoader(context.applicationContext).openDocument(uri, null) }
    private var taken = false

    /** The document, once: whoever takes it closes it. Null when it was taken or let go before. */
    suspend fun take(): PdfDocument? {
        synchronized(this) {
            if (taken) return null
            taken = true
        }
        return try {
            opening.await()
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    /** Lets go of a document that nobody took. */
    fun drop() {
        synchronized(this) {
            if (taken) return
            taken = true
        }
        close()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun close() {
        opening.invokeOnCompletion { if (it == null) runCatching { opening.getCompleted().close() } }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
