package app.folio.viewer.pdf

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.util.LruCache
import android.util.Size
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.DecayAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.pdf.PdfDocument
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Marks laid over a page, in points of that page. */
class Mark(val page: Int, val rects: List<RectF>)

class TextPick(val page: Int, val rects: List<RectF>, val text: String)

/**
 * All pages one under another, each as wide as the screen at [zoom] 1.
 * [x] and [y] say which point of the zoomed content is in the top left corner of the screen.
 */
@Stable
class PagesState(val document: PdfDocument, private val scope: CoroutineScope, private val decay: DecayAnimationSpec<Float>) {
    val count = document.pageCount
    var zoom by mutableFloatStateOf(1f)
        private set
    var x by mutableFloatStateOf(0f)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    var width by mutableIntStateOf(0)
        private set
    var height by mutableIntStateOf(0)
        private set

    /** Pixels a second of the running fling; 0 when nothing flies. */
    var speed by mutableFloatStateOf(0f)
        private set
    var held by mutableStateOf(false)
    var matches by mutableStateOf<List<Mark>>(emptyList())
    var match by mutableIntStateOf(-1)
    var pick by mutableStateOf<TextPick?>(null)

    /** Changes with every picture that arrives, so that the pages are drawn again. */
    var drawn by mutableIntStateOf(0)
        private set

    private var roomTop = 0f
    private var roomBottom = 0f
    private var gap = 0f
    private val points = Array(count) { Size(0, 0) }
    private var tops by mutableStateOf(FloatArray(count + 1))
    private var motion: Job? = null

    private val previews = sized(40)
    private val pages = sized(80)
    private val patches = HashMap<Int, Patch>()
    private val failed = HashSet<Pair<Int, Kind>>()

    /** What the last preview and the last whole page took to arrive, in ns; 0 until there was one. */
    private var previewTook = 0L
    private var pageTook = 0L

    class Patch(val zoom: Float, val area: Rect, val image: ImageBitmap)

    private enum class Kind { PREVIEW, PAGE, PATCH }

    private class Job1(val page: Int, val kind: Kind, val zoom: Float = 1f, val area: Rect? = null)

    private fun sized(megabytes: Int) = object : LruCache<Int, ImageBitmap>(megabytes shl 20) {
        override fun sizeOf(key: Int, value: ImageBitmap) = value.width * value.height * 4
    }

    // Layout

    fun place(width: Int, height: Int, roomTop: Float, roomBottom: Float, gap: Float) {
        if (width == this.width && height == this.height && roomTop == this.roomTop && roomBottom == this.roomBottom) return
        val first = this.width == 0
        if (this.width != width) {
            previews.evictAll()
            pages.evictAll()
            patches.clear()
        }
        keepPlace {
            this.width = width
            this.height = height
            this.roomTop = roomTop
            this.roomBottom = roomBottom
            this.gap = gap
        }
        if (first) moveTo(0f, -roomTop)
    }

    /**
     * Shows [page] as soon as its size and those next to it are known. Asking for hundreds of sizes takes longer than
     * all the rest of opening a file; until [measureAll] has them, the other pages are taken to be like this one.
     */
    suspend fun openAt(page: Int) {
        val near = withContext(Dispatchers.Default) { document.getPageInfos(maxOf(0, page - 2)..minOf(count - 1, page + 2)) }
        val here = near.first { it.pageNum == page }
        keepPlace {
            points.fill(Size(here.width, here.height))
            for (info in near) points[info.pageNum] = Size(info.width, info.height)
        }
        if (page > 0) goTo(page)
    }

    /** The sizes of all the others. The engine does one thing at a time, so the pages in sight are drawn first. */
    suspend fun measureAll() {
        withTimeoutOrNull(1_000) { snapshotFlow { drawn to visible }.first { (_, seen) -> seen.all { pages[it] != null } } }
        for (start in 0 until count step 50) {
            take(withContext(Dispatchers.Default) { document.getPageInfos(start until minOf(start + 50, count)) })
        }
    }

    private fun take(part: List<PdfDocument.PageInfo>) {
        if (part.all { points[it.pageNum] == Size(it.width, it.height) }) return
        keepPlace {
            for (info in part) {
                val size = Size(info.width, info.height)
                if (points[info.pageNum] == size) continue
                points[info.pageNum] = size
                previews.remove(info.pageNum)
                pages.remove(info.pageNum)
            }
        }
    }

    private inline fun keepPlace(change: () -> Unit) {
        val page = pageAt(y + roomTop)
        val within = if (tops[count] > 0f) (y + roomTop - top(page)) / pageHeight(page).coerceAtLeast(1f) else 0f
        change()
        val next = FloatArray(count + 1)
        for (i in 0 until count) {
            val size = points[i]
            next[i + 1] = next[i] + (if (size.width > 0) width.toFloat() * size.height / size.width else 0f) + gap
        }
        tops = next
        moveTo(x, top(page) + within * pageHeight(page) - roomTop)
    }

    fun top(page: Int) = tops[page] * zoom
    fun pageHeight(page: Int) = (tops[page + 1] - tops[page] - gap).coerceAtLeast(0f) * zoom
    private val contentHeight get() = (tops[count] - gap).coerceAtLeast(0f) * zoom

    /** The page under a height of the zoomed content. */
    fun pageAt(at: Float): Int {
        val found = tops.binarySearch(at / zoom)
        return (if (found >= 0) found else -found - 2).coerceIn(0, count - 1)
    }

    val visible: IntRange get() = pageAt(y)..pageAt(y + height)
    val current: Int get() = pageAt(y + height * .45f)

    private val lowest: Float
        get() {
            val free = (height - contentHeight) / 2
            // A short document stands in the middle, unless its top would go under the bar
            return if (free >= roomTop) -free else -roomTop
        }
    private val highest: Float get() = maxOf(lowest, contentHeight + roomBottom - height)

    private fun moveTo(toX: Float, toY: Float) {
        val wide = width * zoom - width
        x = if (wide <= 0) wide / 2 else toX.coerceIn(0f, wide)
        y = toY.coerceIn(lowest, highest)
    }

    /** From 0 at the start to 1 at the end. */
    val progress: Float get() = if (highest > lowest) (y - lowest) / (highest - lowest) else 0f

    fun moveToProgress(part: Float) {
        halt()
        moveTo(x, lowest + part.coerceIn(0f, 1f) * (highest - lowest))
    }

    val scrolls: Boolean get() = highest > lowest + height

    // Movement

    /** Stops a fling and tells how fast it was. */
    fun halt(): Float {
        val was = speed
        motion?.cancel()
        speed = 0f
        return was
    }

    fun drag(by: Offset) = moveTo(x - by.x, y - by.y)

    fun zoomBy(factor: Float, at: Offset, by: Offset) {
        val next = (zoom * factor).coerceIn(MIN_ZOOM, MAX_ZOOM)
        val scale = next / zoom
        val toX = (x + at.x) * scale - at.x - by.x
        val toY = (y + at.y) * scale - at.y - by.y
        zoom = next
        moveTo(toX, toY)
    }

    /** Several swipes one after another add up, as in any Android list. */
    fun fling(velocity: Offset, carried: Float) {
        val down = -velocity.y + if (sign(carried) == sign(-velocity.y)) carried else 0f
        motion = scope.launch {
            if (zoom > 1f && abs(velocity.x) > 200f) {
                launch {
                    var last = 0f
                    AnimationState(0f, -velocity.x).animateDecay(decay) {
                        moveTo(x + value - last, y)
                        last = value
                    }
                }
            }
            var last = 0f
            AnimationState(0f, down.coerceIn(-MAX_SPEED, MAX_SPEED)).animateDecay(decay) {
                val before = y
                val step = value - last
                moveTo(x, y + step)
                last = value
                speed = this.velocity
                if (y == before && abs(step) > 1f) cancelAnimation()
            }
            speed = 0f
        }
    }

    fun zoomTo(target: Float, at: Offset) {
        halt()
        motion = scope.launch { animate(zoom, target, animationSpec = tween(250)) { value, _ -> zoomBy(value / zoom, at, Offset.Zero) } }
    }

    fun goTo(page: Int) {
        halt()
        moveTo(x, top(page.coerceIn(0, count - 1)) - roomTop)
    }

    fun show(mark: Mark) {
        halt()
        val rect = mark.rects.first()
        val scale = scale(mark.page)
        moveTo(rect.centerX() * scale - width / 2f, top(mark.page) + rect.centerY() * scale - height * .4f)
    }

    // Places on a page

    /** Pixels in one point of the page. */
    fun scale(page: Int) = width * zoom / points[page].width.coerceAtLeast(1)

    fun pointAt(at: Offset): Pair<Int, PointF>? {
        val page = pageAt(y + at.y)
        val scale = scale(page)
        val point = PointF((x + at.x) / scale, (y + at.y - top(page)) / scale)
        return if (point.x in 0f..points[page].width.toFloat() && point.y in 0f..points[page].height.toFloat()) page to point else null
    }

    // Pictures

    fun picture(page: Int): ImageBitmap? = pages[page] ?: previews[page]
    fun patch(page: Int): Patch? = patches[page]

    /** Draws what is needed most, one picture at a time, for as long as the document is shown. */
    suspend fun paint() {
        while (true) {
            val job = snapshotFlow { drawn; next() }.first { it != null } ?: continue
            try {
                val from = System.nanoTime()
                val full = Size((width * job.zoom).roundToInt(), (pageHeight(job.page) / zoom * job.zoom).roundToInt().coerceAtLeast(1))
                val image = document.getPageBitmapSource(job.page).use { source ->
                    when (job.kind) {
                        Kind.PREVIEW -> source.getBitmap(Size(full.width / 4, (full.height / 4).coerceAtLeast(1)))
                        Kind.PAGE -> source.getBitmap(full)
                        Kind.PATCH -> source.getBitmap(full, job.area)
                    }
                }.also(Bitmap::prepareToDraw).asImageBitmap()
                when (job.kind) {
                    Kind.PREVIEW -> {
                        previews.put(job.page, image)
                        previewTook = System.nanoTime() - from
                    }
                    Kind.PAGE -> {
                        pages.put(job.page, image)
                        pageTook = System.nanoTime() - from
                    }
                    Kind.PATCH -> {
                        patches.keys.retainAll { it in visible }
                        patches[job.page] = Patch(job.zoom, job.area!!, image)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed += job.page to job.kind
            }
            drawn++
        }
    }

    private fun next(): Job1? {
        // Before the first size is known every page has no height, and would be drawn as one line
        if (width == 0 || pageHeight(0) == 0f) return null
        val seen = visible
        fun lacks(page: Int, kind: Kind) = page to kind !in failed && when (kind) {
            Kind.PREVIEW -> picture(page) == null
            else -> pages[page] == null
        }
        val calm = !held && abs(speed) < 3 * height
        val sharp = calm && zoom > .7f
        // A preview of a scan decodes the same picture and costs nearly what the page does: where the page is drawn
        // next anyway, it goes without. Held and flying pages keep their previews, and so do pages that failed.
        val straight = sharp && pageTook > 0 && previewTook * 2 > pageTook
        seen.find { lacks(it, Kind.PREVIEW) && (!straight || it to Kind.PAGE in failed) }?.let { return Job1(it, Kind.PREVIEW) }
        if (sharp) seen.find { lacks(it, Kind.PAGE) }?.let { return Job1(it, Kind.PAGE) }
        if (calm && speed == 0f && zoom > 1.05f) {
            for (page in seen) {
                val top = top(page) - y
                val area = Rect(
                    floor(x).toInt(), floor(maxOf(0f, -top)).toInt(),
                    minOf(ceil(x + width).toInt(), (width * zoom).toInt()), ceil(minOf(pageHeight(page), height - top)).toInt(),
                )
                val have = patches[page]
                val good = have != null && have.zoom == zoom && have.area.contains(area)
                if (!good && !area.isEmpty && page to Kind.PATCH !in failed) return Job1(page, Kind.PATCH, zoom, area)
            }
        }
        // The neighbours are sharp before they come into sight, unless the pages fly
        if (calm) {
            val near = if (speed < 0) listOf(seen.first - 1, seen.last + 1) else listOf(seen.last + 1, seen.first - 1)
            near.find { it in 0 until count && lacks(it, Kind.PAGE) }?.let { return Job1(it, Kind.PAGE) }
        }
        val ahead = if (speed < 0) seen.first - 1 downTo seen.first - 4 else seen.last + 1..seen.last + 4
        ahead.find { it in 0 until count && lacks(it, Kind.PREVIEW) }?.let { return Job1(it, Kind.PREVIEW) }
        return null
    }

    companion object {
        const val MIN_ZOOM = .4f
        const val MAX_ZOOM = 8f
        private const val MAX_SPEED = 60_000f
    }
}
