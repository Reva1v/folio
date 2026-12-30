package app.folio.viewer

import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.folio.data.Format

/** The file being shown. [page] and [place] are where the reader stopped last time. */
data class OpenedFile(
    val uri: Uri, val name: String, val size: Long, val key: String, val format: Format, val page: Int, val place: String?,
)

enum class ViewerError { DAMAGED, GONE, MEMORY, UNKNOWN }

/** What the glass bars ask of whichever engine shows the document. */
interface ViewerCommands {
    fun find(text: String)
    fun nextMatch()
    fun previousMatch()
    fun clearFind()
    fun goToPage(page: Int)
    fun setNight(on: Boolean)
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
    var commands: ViewerCommands? = null
}
