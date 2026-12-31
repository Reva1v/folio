package app.folio.viewer

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.folio.data.DocFile
import app.folio.data.Format
import app.folio.viewer.pdf.EarlyPdf
import app.folio.viewer.web.DocumentWebView

/** The file being shown. [page] and [place] are where the reader stopped last time. */
data class OpenedFile(
    val uri: Uri, val name: String, val size: Long, val key: String, val format: Format, val page: Int, val place: String?,
    /** The same file in the library, when it is on the phone and not only in another app. */
    val doc: DocFile?,
)

/** A line of the table of contents. [page] is 0 where the document counts no pages. */
data class ContentsLine(val title: String, val depth: Int, val page: Int)

/** The exact view shows the document as a PDF made by LibreOffice. */
sealed interface Exact {
    data object Off : Exact
    data object Working : Exact
    data class On(val pdf: Uri) : Exact
}

enum class ViewerError { DAMAGED, GONE, MEMORY, UNKNOWN }

/** What the glass bars ask of whichever engine shows the document. */
interface ViewerCommands {
    fun find(text: String)
    fun nextMatch()
    fun previousMatch()
    fun clearFind()
    fun goToPage(page: Int)
    fun setNight(on: Boolean)
    fun openContents(line: Int) = Unit
}

/** What an engine tells the bars. Pages count from 1. */
class ViewerState(file: OpenedFile) {
    var loading by mutableStateOf(true)
    var error by mutableStateOf<ViewerError?>(null)
    var page by mutableIntStateOf(file.page)
    var pages by mutableIntStateOf(0)
    var place by mutableStateOf(file.place)
    var match by mutableIntStateOf(0)
    var matches by mutableIntStateOf(0)
    var searching by mutableStateOf(false)
    var contents by mutableStateOf<List<ContentsLine>>(emptyList())
    /** Draws a small picture of a page, for engines that can. */
    var pagePicture by mutableStateOf<(suspend (Int) -> Bitmap?)?>(null)
    /** All pages are shown small, to look through them quickly. */
    var overview by mutableStateOf(false)
    var commands: ViewerCommands? = null
    /** The document opened before there was a screen. */
    var web: DocumentWebView? = null
    /** The PDF asked for before there was a screen. */
    var early: EarlyPdf? = null
}
