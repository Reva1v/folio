package app.folio.viewer

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import java.io.FileOutputStream
import kotlin.concurrent.thread

/** Prints a PDF exactly as it is: the system gets the file's own bytes. */
fun Activity.printPdf(uri: Uri, name: String) {
    getSystemService(PrintManager::class.java).print(
        name,
        object : PrintDocumentAdapter() {
            override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal, callback: LayoutResultCallback, extras: Bundle?) {
                val info = PrintDocumentInfo.Builder(name).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build()
                if (cancel.isCanceled) callback.onLayoutCancelled() else callback.onLayoutFinished(info, old != new)
            }

            override fun onWrite(pages: Array<PageRange>, out: ParcelFileDescriptor, cancel: CancellationSignal, callback: WriteResultCallback) {
                thread {
                    val done = runCatching {
                        contentResolver.openInputStream(uri)!!.use { from -> FileOutputStream(out.fileDescriptor).use { from.copyTo(it) } }
                    }
                    if (done.isSuccess) callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES)) else callback.onWriteFailed(null)
                }
            }
        },
        null,
    )
}
