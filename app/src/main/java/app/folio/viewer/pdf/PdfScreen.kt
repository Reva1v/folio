@file:OptIn(ExperimentalPdfApi::class)

package app.folio.viewer.pdf

import android.graphics.Bitmap
import android.util.Size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.pdf.ExperimentalPdfApi
import androidx.pdf.Highlight
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPasswordException
import androidx.pdf.PdfPoint
import androidx.pdf.PdfRect
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.compose.PdfViewer
import androidx.pdf.compose.PdfViewerState
import androidx.pdf.compose.rememberPdfViewerState
import app.folio.viewer.OpenedFile
import app.folio.viewer.ViewerCommands
import app.folio.viewer.ViewerState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Turns the page dark and keeps every colour's hue: invert, then rotate the hue by half a turn. */
private val nightFilter = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            .574f, -1.43f, -.144f, 0f, 255f,
            -.426f, -.43f, -.144f, 0f, 255f,
            -.426f, -1.43f, .856f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

/** Google's PDF engine. [onFallback] hands the file to the web viewer when this engine cannot open it. */
@Composable
fun PdfScreen(
    file: OpenedFile, state: ViewerState, night: Boolean, room: PaddingValues, modifier: Modifier,
    onFallback: () -> Unit, askPassword: @Composable (wrong: Boolean, onPassword: (String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewer = rememberPdfViewerState()
    var document by remember { mutableStateOf<PdfDocument?>(null) }
    var password by remember { mutableStateOf<String?>(null) }
    var locked by remember { mutableStateOf(false) }

    LaunchedEffect(password) {
        if (locked && password == null) return@LaunchedEffect
        try {
            val opened = SandboxedPdfLoader(context).openDocument(file.uri, password)
            locked = false
            document = opened
            state.pages = opened.pageCount
            state.pagePicture = { page -> runCatching { opened.picture(page) }.getOrNull() }
            state.commands = PdfCommands(opened, viewer, state, scope)
        } catch (e: CancellationException) {
            throw e
        } catch (_: PdfPasswordException) {
            locked = true
            state.loading = false
        } catch (_: Exception) {
            onFallback()
        }
    }
    DisposableEffect(document) {
        val shown = document
        onDispose { shown?.close() }
    }
    LaunchedEffect(document) {
        if (document == null) return@LaunchedEffect
        snapshotFlow { viewer.firstVisiblePage }.distinctUntilChanged().collect { if (!state.loading) state.page = it + 1 }
    }
    if (locked) askPassword(password != null) { password = it }
    PdfViewer(
        document, viewer,
        modifier.graphicsLayer { colorFilter = if (night) nightFilter else null },
        contentPadding = room,
        onFirstContentLoad = {
            scope.launch {
                if (file.page > 1) viewer.scrollToPage(file.page - 1)
                state.loading = false
            }
        },
    )
}

private suspend fun PdfDocument.picture(page: Int): Bitmap {
    val info = getPageInfo(page - 1)
    return getPageBitmapSource(page - 1).use { it.getBitmap(Size(PICTURE, (PICTURE * info.height / info.width).coerceIn(1, PICTURE * 2))) }
}

private const val PICTURE = 240

private class PdfCommands(
    private val document: PdfDocument, private val viewer: PdfViewerState, private val state: ViewerState,
    private val scope: CoroutineScope,
) : ViewerCommands {
    private var found: List<List<PdfRect>> = emptyList()
    private var search: Job? = null

    override fun find(text: String) {
        search?.cancel()
        reset()
        if (text.isBlank()) return
        state.searching = true
        search = scope.launch {
            // In parts, so that the first matches show before a long book is read to the end
            for (start in 0 until document.pageCount step PART) {
                val part = document.searchDocument(text, start..minOf(start + PART, document.pageCount) - 1)
                val rects = (0 until part.size()).flatMap { i ->
                    part.valueAt(i).map { match -> match.bounds.map { PdfRect(part.keyAt(i), it) } }
                }.filter { it.isNotEmpty() }
                if (rects.isEmpty()) continue
                val first = found.isEmpty()
                found = found + rects
                state.matches = found.size
                if (first) show(found.indexOfFirst { it[0].pageNum >= state.page - 1 }.coerceAtLeast(0)) else paint()
            }
            state.searching = false
        }
    }

    override fun nextMatch() = step(1)
    override fun previousMatch() = step(-1)

    private fun step(by: Int) {
        if (found.isNotEmpty()) scope.launch { show((state.match - 1 + by).mod(found.size)) }
    }

    private suspend fun show(index: Int) {
        state.match = index + 1
        paint()
        val at = found[index][0]
        viewer.scrollToPosition(PdfPoint(at.pageNum, at.left, at.top))
    }

    private fun paint() = viewer.setHighlights(
        found.flatMapIndexed { i, rects -> rects.map { Highlight(it, if (i == state.match - 1) CURRENT else OTHER) } },
    )

    override fun clearFind() {
        search?.cancel()
        reset()
    }

    private fun reset() {
        found = emptyList()
        state.match = 0
        state.matches = 0
        state.searching = false
        viewer.setHighlights(emptyList())
    }

    override fun goToPage(page: Int) {
        scope.launch { viewer.scrollToPage(page - 1) }
    }

    /** The colour filter of the layer does it. */
    override fun setNight(on: Boolean) = Unit

    private companion object {
        const val PART = 20
        const val CURRENT = 0xFFFFA726.toInt()
        const val OTHER = 0xFFFFEE8C.toInt()
    }
}
