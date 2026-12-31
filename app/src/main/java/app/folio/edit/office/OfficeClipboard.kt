package app.folio.edit.office

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.OfficeKind
import app.folio.exact.edit.OfficeSession
import app.folio.exact.edit.Uno

/** Cut, copy and paste between the document and the phone's clipboard, as plain text and HTML both ways. */
class OfficeClipboard(private val context: Context, private val canvas: OfficeCanvasState) {
    private val session get() = canvas.session
    private val clipboard get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    /** False when nothing is selected or it does not fit the clipboard. */
    suspend fun copy(): Boolean {
        canvas.input.commit()
        return try {
            val plain = session.selected()?.decodeToString().orEmpty()
            if (plain.isEmpty()) return false
            val html = session.selected(HTML)?.decodeToString().orEmpty()
            // What goes to the clipboard crosses processes in one piece of at most a megabyte.
            val clip = if (html.isNotEmpty() && html.length + plain.length < MOST) ClipData.newHtmlText(LABEL, plain, html)
            else ClipData.newPlainText(LABEL, plain)
            if (plain.length >= MOST) return false
            clipboard.setPrimaryClip(clip)
            true
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "nothing was copied", e)
            false
        } catch (e: RuntimeException) {
            Log.w("FolioEdit", "the clipboard did not take the text", e)
            false
        }
    }

    suspend fun cut() {
        if (!copy()) return
        // In a spreadsheet the key would ask what to delete, in a dialog nobody sees.
        if (canvas.kind == OfficeKind.SHEET && !canvas.cellOpen) canvas.run(Uno("ClearContents"))
        else canvas.key(OfficeKey.DELETE)
    }

    suspend fun paste() {
        if (canvas.refusesPaste()) return
        val item = runCatching { clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) }.getOrNull() ?: return
        // A cell that is being typed in takes text only.
        val html = item.htmlText?.takeUnless { canvas.cellOpen }
        val plain = item.coerceToText(context)?.toString().orEmpty()
        if (html.isNullOrEmpty() && plain.isEmpty()) return
        canvas.input.jumped()
        try {
            val done = !html.isNullOrEmpty() && session.paste(HTML, inUtf8(html).toByteArray())
            if (!done) {
                if (plain.isEmpty() || !session.paste(OfficeSession.TEXT, plain.toByteArray())) return
            }
            canvas.onEdited()
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "nothing was pasted", e)
        }
    }

    suspend fun selectAll() {
        canvas.run(Uno("SelectAll"))
    }

    /** Without the charset LibreOffice reads the bytes in a western code page. */
    private fun inUtf8(html: String): String =
        if (html.contains("charset", ignoreCase = true)) html
        else "<html><head><meta http-equiv=\"content-type\" content=\"text/html; charset=utf-8\"></head><body>$html</body></html>"

    private companion object {
        const val HTML = "text/html"
        const val LABEL = "Folio"
        const val MOST = 300_000
    }
}
