package app.folio.viewer.pdf

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PointF
import android.util.LruCache
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.pdf.PdfDocument
import androidx.pdf.PdfPasswordException
import androidx.pdf.SandboxedPdfLoader
import androidx.pdf.content.PdfPageTextContent
import app.folio.R
import app.folio.edit.pdf.rememberPdfMarks
import app.folio.ui.MainButton
import app.folio.viewer.OpenedFile
import app.folio.viewer.ViewerCommands
import app.folio.viewer.ViewerState
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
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

/** PDF pages read by Google's engine and shown by ours. [onFallback] hands over a file that this engine cannot open. */
@Composable
fun PdfScreen(
    file: OpenedFile, state: ViewerState, night: Boolean, room: PaddingValues, bars: Boolean, onTap: () -> Unit,
    onFallback: () -> Unit, askPassword: @Composable (wrong: Boolean, onPassword: (String) -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    var pages by remember { mutableStateOf<PagesState?>(null) }
    var password by remember { mutableStateOf<String?>(null) }
    var locked by remember { mutableStateOf(false) }

    LaunchedEffect(password) {
        if (locked && password == null) return@LaunchedEffect
        try {
            val opened = SandboxedPdfLoader(context).openDocument(file.uri, password)
            locked = false
            pages = PagesState(opened, scope, decay)
            state.pagePicture = opened.pictures()
            state.pages = opened.pageCount
        } catch (e: CancellationException) {
            throw e
        } catch (_: PdfPasswordException) {
            locked = true
            state.loading = false
        } catch (_: Exception) {
            onFallback()
        }
    }
    DisposableEffect(pages) {
        val shown = pages
        onDispose { shown?.document?.close() }
    }
    if (locked) askPassword(password != null) { password = it }
    pages?.let { Pages(it, file, password, state, night, room, bars, onTap, onFallback) }
}

@Composable
private fun Pages(
    pages: PagesState, file: OpenedFile, password: String?, state: ViewerState, night: Boolean, room: PaddingValues, bars: Boolean, onTap: () -> Unit, onFallback: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(size, room) {
        if (size != IntSize.Zero) with(density) {
            pages.place(size.width, size.height, room.calculateTopPadding().toPx(), room.calculateBottomPadding().toPx(), 8.dp.toPx())
        }
    }
    LaunchedEffect(pages) {
        try {
            snapshotFlow { pages.width }.first { it > 0 }
            val sizes = launch { pages.measure() }
            snapshotFlow { pages.pageHeight(0) }.first { it > 0f }
            if (file.page > 1) pages.goTo(file.page - 1)
            state.commands = PdfCommands(pages, state, scope)
            state.loading = false
            sizes.join()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            onFallback()
        }
    }
    LaunchedEffect(pages) { pages.paint() }
    LaunchedEffect(pages) { snapshotFlow { pages.current }.distinctUntilChanged().collect { if (!state.loading) state.page = it + 1 } }

    var held by remember { mutableStateOf<Pair<Int, PointF>?>(null) }
    var picking by remember { mutableStateOf<Job?>(null) }
    fun pick(to: Offset) {
        val (page, from) = held ?: return
        val point = pages.pointAt(to)?.takeIf { it.first == page }?.second ?: return
        picking?.cancel()
        picking = scope.launch { pages.pick = pages.document.textBetween(page, from, point) ?: pages.pick }
    }
    val actions = PagesActions(
        tap = { at ->
            if (pages.pick != null) pages.pick = null else scope.launch { if (!follow(pages, at, context)) onTap() }
        },
        hold = { at ->
            pages.pick = null
            held = pages.pointAt(at)
            pick(at)
        },
        holdMove = ::pick,
        shrink = { state.overview = true },
    )
    // Android's renderer leaves out marks made by hand, so they are drawn over the pages
    val marks = rememberPdfMarks(file.uri, password)
    Box(Modifier.fillMaxSize()) {
        PagesView(pages, actions, Modifier.fillMaxSize().onSizeChanged { size = it }.graphicsLayer { colorFilter = if (night) nightFilter else null }, over = marks)
        pages.pick?.let { Copy(pages, it, context) }
        val moving by remember { derivedStateOf { abs(pages.speed) > 1500 } }
        if (pages.scrolls) {
            val handleRoom = PaddingValues(top = room.calculateTopPadding() + 8.dp, bottom = room.calculateBottomPadding() + 170.dp)
            ScrollHandle(
                { pages.progress }, stringResource(R.string.page_of, pages.current + 1, pages.count), bars, moving, handleRoom, onHeld = { pages.held = it },
                onMove = pages::moveToProgress,
            )
        }
        AnimatedVisibility(state.overview, enter = fadeIn() + scaleIn(initialScale = 1.15f), exit = fadeOut() + scaleOut(targetScale = 1.15f)) {
            BackHandler { state.overview = false }
            PageOverview(pages.count, pages.current, room, { state.pagePicture?.invoke(it) }) { page ->
                pages.goTo(page)
                state.overview = false
            }
        }
    }
}

@Composable
private fun Copy(pages: PagesState, pick: TextPick, context: Context) {
    val label = stringResource(R.string.copy)
    MainButton(
        label,
        Modifier.offset {
            val rect = pick.rects.first()
            val scale = pages.scale(pick.page)
            val x = rect.left * scale - pages.x
            val y = pages.top(pick.page) + rect.top * scale - pages.y - 64.dp.toPx()
            IntOffset(x.roundToInt().coerceIn(0, (pages.width - 160.dp.toPx()).roundToInt().coerceAtLeast(0)), y.roundToInt().coerceAtLeast(110.dp.toPx().roundToInt()))
        },
    ) {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, pick.text))
        pages.pick = null
    }
}

private suspend fun PdfDocument.textBetween(page: Int, from: PointF, to: PointF): TextPick? {
    val found = try {
        getSelectionBounds(page, from, to)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } ?: return null
    val texts = found.selectedContents.filterIsInstance<PdfPageTextContent>()
    val rects = texts.flatMap { it.bounds }
    return if (rects.isEmpty()) null else TextPick(page, rects, texts.joinToString("") { it.text })
}

/** Opens the link under the finger, if there is one. */
private suspend fun follow(pages: PagesState, at: Offset, context: Context): Boolean {
    val (page, point) = pages.pointAt(at) ?: return false
    val links = try {
        pages.document.getPageLinks(page)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        return false
    }
    links.gotoLinks.find { link -> link.bounds.any { it.contains(point.x, point.y) } }?.let {
        pages.goTo(it.destination.pageNumber)
        return true
    }
    val link = links.externalLinks.find { l -> l.bounds.any { it.contains(point.x, point.y) } } ?: return false
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, link.uri))
    } catch (_: ActivityNotFoundException) {
        return false
    }
    return true
}

/** Small pictures of pages for the strip and the overview, the latest of them kept. */
private fun PdfDocument.pictures(): suspend (Int) -> Bitmap? {
    val kept = LruCache<Int, Bitmap>(80)
    return { page ->
        kept[page] ?: try {
            val info = getPageInfo(page - 1)
            getPageBitmapSource(page - 1).use { it.getBitmap(Size(PICTURE, (PICTURE * info.height / info.width).coerceIn(1, PICTURE * 2))) }
                .also { kept.put(page, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

private const val PICTURE = 280

private class PdfCommands(private val pages: PagesState, private val state: ViewerState, private val scope: CoroutineScope) : ViewerCommands {
    private var search: Job? = null

    override fun find(text: String) {
        search?.cancel()
        reset()
        if (text.isBlank()) return
        state.searching = true
        search = scope.launch {
            // In parts, so that the first matches show before a long book is read to the end
            for (start in 0 until pages.count step PART) {
                val part = pages.document.searchDocument(text, start..minOf(start + PART, pages.count) - 1)
                val marks = (0 until part.size()).flatMap { i -> part.valueAt(i).map { Mark(part.keyAt(i), it.bounds) } }.filter { it.rects.isNotEmpty() }
                if (marks.isEmpty()) continue
                val first = pages.matches.isEmpty()
                pages.matches += marks
                state.matches = pages.matches.size
                if (first) show(pages.matches.indexOfFirst { it.page >= state.page - 1 }.coerceAtLeast(0))
            }
            state.searching = false
        }
    }

    override fun nextMatch() = step(1)
    override fun previousMatch() = step(-1)

    private fun step(by: Int) {
        if (pages.matches.isNotEmpty()) show((pages.match + by).mod(pages.matches.size))
    }

    private fun show(index: Int) {
        pages.match = index
        state.match = index + 1
        pages.show(pages.matches[index])
    }

    override fun clearFind() {
        search?.cancel()
        reset()
    }

    private fun reset() {
        pages.matches = emptyList()
        pages.match = -1
        state.match = 0
        state.matches = 0
        state.searching = false
    }

    override fun goToPage(page: Int) = pages.goTo(page - 1)

    /** The colour filter of the layer does it. */
    override fun setNight(on: Boolean) = Unit

    private companion object {
        const val PART = 20
    }
}
