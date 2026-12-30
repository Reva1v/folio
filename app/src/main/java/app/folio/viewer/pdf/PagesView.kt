package app.folio.viewer.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import app.folio.edit.DragHandler
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the fingers did, apart from scrolling and zooming, which the view does itself. */
class PagesActions(
    val tap: (Offset) -> Unit, val hold: (Offset) -> Unit, val holdMove: (Offset) -> Unit,
    /** The pages were pinched well below the width of the screen. */
    val shrink: () -> Unit,
    /** Where it gives a handler, one finger draws instead of scrolling; two still scroll and zoom. */
    val drag: ((down: Offset) -> DragHandler?)? = null,
)

@Composable
fun PagesView(
    pages: PagesState, actions: PagesActions, modifier: Modifier,
    /** Drawn over each page: [corner] is its top left on the screen, [scale] the pixels in one of its points. */
    over: DrawScope.(page: Int, corner: Offset, scale: Float) -> Unit = { _, _, _ -> },
) {
    val act by rememberUpdatedState(actions)
    val maxSpeed = LocalViewConfiguration.current.maximumFlingVelocity
    Canvas(modifier.pointerInput(pages) { awaitEachGesture { gesture(pages, { act }, maxSpeed) } }) {
        pages.drawn
        for (page in pages.visible) drawPage(pages, page, over)
    }
}

private fun DrawScope.drawPage(pages: PagesState, page: Int, over: DrawScope.(Int, Offset, Float) -> Unit) {
    val left = -pages.x
    val top = pages.top(page) - pages.y
    val size = Size(pages.width * pages.zoom, pages.pageHeight(page))
    if (size.height <= 0 || top > this.size.height || top + size.height < 0) return
    val corner = IntOffset(left.roundToInt(), top.roundToInt())
    val whole = IntSize(size.width.roundToInt(), size.height.roundToInt())
    drawRect(Color.White, Offset(corner.x.toFloat(), corner.y.toFloat()), Size(whole.width.toFloat(), whole.height.toFloat()))
    pages.picture(page)?.let { drawImage(it, dstOffset = corner, dstSize = whole) }
    pages.patch(page)?.let {
        val scale = pages.zoom / it.zoom
        drawImage(
            it.image, dstOffset = IntOffset((left + it.area.left * scale).roundToInt(), (top + it.area.top * scale).roundToInt()),
            dstSize = IntSize((it.area.width() * scale).roundToInt(), (it.area.height() * scale).roundToInt()),
        )
    }
    val scale = pages.scale(page)
    fun mark(rects: List<android.graphics.RectF>, color: Color) = rects.forEach {
        drawRect(color, Offset(left + it.left * scale, top + it.top * scale), Size(it.width() * scale, it.height() * scale), blendMode = BlendMode.Multiply)
    }
    pages.matches.forEachIndexed { i, m -> if (m.page == page) mark(m.rects, if (i == pages.match) Color(0xFFFFA932) else Color(0xFFFFE08A)) }
    pages.pick?.let { if (it.page == page) mark(it.rects, Color(0xFFFFD08A)) }
    over(page, Offset(left, top), scale)
}

private suspend fun AwaitPointerEventScope.gesture(pages: PagesState, actions: () -> PagesActions, maxSpeed: Float) {
    val down = awaitFirstDown()
    val carried = pages.halt()
    down.consume()
    val tracker = VelocityTracker()
    tracker.addPointerInputChange(down)
    var travelled = Offset.Zero
    var pinched = false
    var upright = false
    // A touch that only stops a fling draws nothing
    val draws = if (abs(carried) < 100f) actions().drag?.invoke(down.position) else null
    val trail = ArrayList<Offset>()

    // Until the finger moves, lifts or stays long enough
    var lifted: PointerInputChange? = null
    val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.first()
            tracker.addPointerInputChange(change)
            if (event.changes.count { it.pressed } > 1) { pinched = true; break }
            if (!change.pressed) { lifted = change; break }
            travelled += change.position - change.previousPosition
            trail += change.position
            if (travelled.getDistance() > viewConfiguration.touchSlop) break
        }
        true
    }

    if (decided == null && abs(carried) < 100f && draws == null) {
        actions().hold(down.position)
        while (true) {
            val change = awaitPointerEvent().changes.first()
            change.consume()
            if (!change.pressed) return
            if (change.position != change.previousPosition) actions().holdMove(change.position)
        }
    }
    if (lifted != null) {
        // A touch that only stops a fling asks for nothing else
        if (abs(carried) > 100f) return
        val again = withTimeoutOrNull(viewConfiguration.doubleTapTimeoutMillis) { awaitFirstDown() }
        if (again == null) actions().tap(down.position) else {
            again.consume()
            pages.zoomTo(if (pages.zoom > 1.1f) 1f else 2.5f, again.position)
            while (awaitPointerEvent().changes.any { it.pressed }) Unit
        }
        return
    }

    if (draws != null && !pinched) {
        if (draw(draws, if (decided == null) emptyList() else trail)) return
        pinched = true
    }

    upright = !pinched && abs(travelled.y) > 2 * abs(travelled.x)
    pages.held = pinched
    if (!pinched) pages.drag(if (upright) Offset(0f, travelled.y) else travelled)
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.count { it.pressed }
        if (pressed > 1) {
            if (!pinched) pages.held = true
            pinched = true
            upright = false
            tracker.resetTracking()
            pages.zoomBy(event.calculateZoom(), event.calculateCentroid(useCurrent = false), event.calculatePan())
        } else {
            event.changes.firstOrNull { it.pressed || it.previousPressed }?.let {
                tracker.addPointerInputChange(it)
                if (it.pressed && it.previousPressed) {
                    val step = it.position - it.previousPosition
                    pages.drag(if (upright) Offset(0f, step.y) else step)
                }
            }
        }
        event.changes.forEach { it.consume() }
        if (pressed == 0) break
    }
    pages.held = false
    if (pages.zoom < 1f) {
        if (pages.zoom < .8f && pages.count > 1) actions().shrink()
        pages.zoomTo(1f, Offset(pages.width / 2f, pages.height / 2f))
        return
    }
    val velocity = tracker.calculateVelocity(Velocity(maxSpeed, maxSpeed))
    if (abs(velocity.y) > viewConfiguration.minimumFlingVelocity || abs(velocity.x) > viewConfiguration.minimumFlingVelocity) {
        pages.fling(Offset(if (upright) 0f else velocity.x, velocity.y), carried)
    }
}

/** One finger drawing. False when a second one came: what it drew is taken back and the two of them move the pages. */
private suspend fun AwaitPointerEventScope.draw(handler: DragHandler, sofar: List<Offset>): Boolean {
    sofar.forEach(handler::move)
    while (true) {
        val event = awaitPointerEvent()
        if (event.changes.count { it.pressed } > 1) {
            handler.cancel()
            return false
        }
        val change = event.changes.first()
        change.consume()
        if (!change.pressed) {
            handler.end()
            return true
        }
        if (change.position != change.previousPosition) handler.move(change.position)
    }
}
