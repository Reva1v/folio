package app.folio.edit.office

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import app.folio.edit.DragHandler
import app.folio.exact.edit.OfficeKind
import app.folio.ui.EditSizes
import app.folio.ui.EditTokens
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * Taps, holds and drags after scrolling and pinching took theirs. Word, Excel and slides differ here; [OfficeTouch]
 * does what a text does.
 */
interface OfficeGestures {
    /** [count] grows while taps follow each other at one place. */
    fun tap(at: IntOffset, count: Int)

    /** The finger stayed where it was put. */
    fun hold(at: IntOffset)

    /** The finger that held moves on; [at] is in pixels of the canvas. */
    fun holdMove(at: Offset) {}
    fun holdEnd() {}

    /** A handler when this finger is to drag something instead of scrolling; [start] is in pixels of the canvas. */
    fun drag(start: Offset): DragHandler?
}

/** The night sheet of the viewer: invert, then turn the hue back by half a turn. */
internal val officeNight = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            .574f, -1.43f, -.144f, 0f, 255f,
            -.426f, -.43f, -.144f, 0f, 255f,
            -.426f, -1.43f, .856f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

/** What the night filter makes of white paper. */
internal fun paperColour(night: Boolean) = if (night) Color.Black else Color.White

/**
 * The document of [canvas] with its cursor, selection, handles, loupe, menu and the frame of a chosen object. [room] is
 * what the bars and the keyboard cover. [over] draws on top of the document, in pixels of the canvas.
 */
@Composable
fun OfficeCanvas(
    canvas: OfficeCanvasState, room: PaddingValues, night: Boolean, gestures: OfficeGestures,
    modifier: Modifier = Modifier, over: DrawScope.() -> Unit = {},
) {
    val act by rememberUpdatedState(gestures)
    val maxSpeed = LocalViewConfiguration.current.maximumFlingVelocity
    var blink by remember { mutableStateOf(true) }
    LaunchedEffect(canvas) {
        snapshotFlow { canvas.cursor }.collectLatest {
            blink = true
            while (it != null) {
                delay(BLINK_MILLIS)
                blink = !blink
            }
        }
    }
    // The place being typed at stays above the keyboard. Only its own moves count: the user may scroll away.
    LaunchedEffect(canvas) {
        snapshotFlow { Triple(canvas.cursor, canvas.roomBottom, canvas.typing) }.collectLatest { (cursor, _, typing) ->
            if (!typing) return@collectLatest
            val at = cursor ?: canvas.cell?.area?.takeIf { canvas.kind == OfficeKind.SHEET }
            if (at != null && !canvas.dragging) canvas.reveal(at)
        }
    }
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        SideEffect {
            with(density) {
                canvas.place(
                    width, height, room.calculateStartPadding(direction).toPx(), room.calculateTopPadding().toPx(),
                    room.calculateEndPadding(direction).toPx(), room.calculateBottomPadding().toPx(),
                )
            }
        }
        Canvas(
            Modifier.fillMaxSize().pointerInput(canvas) {
                val taps = Taps()
                awaitEachGesture { gesture(canvas, { act }, taps, maxSpeed) }
            },
        ) {
            document(canvas, night, blink)
            over()
        }
        OfficeOverlay(canvas, night) {
            document(canvas, night, blink)
            over()
        }
    }
}

internal fun DrawScope.document(canvas: OfficeCanvasState, night: Boolean, caret: Boolean) {
    // Read here, so that each of them draws again without composing anything.
    canvas.drawn
    canvas.offset
    canvas.zoom
    val view = canvas.view
    val filter = if (night) officeNight else null
    val paper = paperColour(night)

    fun sheet(area: IntRect) {
        val box = canvas.toScreen(area)
        val left = box.left.coerceAtLeast(0f)
        val top = box.top.coerceAtLeast(0f)
        val right = box.right.coerceAtMost(canvas.width.toFloat())
        val bottom = box.bottom.coerceAtMost(canvas.height.toFloat())
        if (right <= left || bottom <= top) return
        drawRect(paper, Offset(left, top), Size(right - left, bottom - top))
        clipRect(left, top, right, bottom) { canvas.tiles.draw(this, view, left, top, right, bottom, filter) }
    }

    when (canvas.kind) {
        OfficeKind.TEXT -> {
            val pages = canvas.pages
            if (pages.isEmpty()) sheet(IntRect(0, 0, canvas.size.width, canvas.size.height))
            else for (page in pages) sheet(page)
        }
        OfficeKind.SLIDES -> sheet(IntRect(0, 0, canvas.size.width, canvas.size.height))
        OfficeKind.SHEET -> {
            canvas.part
            val width = canvas.width.toFloat()
            val height = canvas.height.toFloat()
            drawRect(paper, Offset.Zero, Size(width, height))
            canvas.tiles.draw(this, view, 0f, 0f, width, height, filter)
        }
    }

    // The highlight keeps the letters readable: darkens a light sheet, lightens a dark one.
    val mark = if (night) EditTokens.selectionNight else EditTokens.selection
    val blend = if (night) BlendMode.Screen else BlendMode.Multiply
    val selection = if (canvas.unmarked) TextSelection.None else canvas.selection
    // A spreadsheet that draws its own outline washes the selected cells itself.
    for (area in if (canvas.kind == OfficeKind.SHEET && !canvas.drawsCell) emptyList() else selection.areas) {
        val box = canvas.toScreen(area)
        drawRect(mark, box.topLeft, box.size, blendMode = blend)
    }

    if (canvas.kind == OfficeKind.SHEET && canvas.drawsCell) {
        canvas.cellRange?.let {
            val box = canvas.toScreen(it)
            drawRect(mark, box.topLeft, box.size, blendMode = blend)
        }
        val cell = canvas.cell
        if (cell != null) {
            val box = canvas.toScreen(cell.area)
            drawRect(EditTokens.handle, box.topLeft, box.size, style = Stroke(2.dp.toPx()))
        }
    }

    val cursor = canvas.cursor
    if (cursor != null && caret && !canvas.unmarked && selection.isEmpty) {
        val box = canvas.toScreen(cursor)
        drawLine(EditTokens.caret, box.topLeft, Offset(box.left, box.bottom), EditSizes.caret.toPx())
    }
}

/** Counts taps that follow each other at one place. */
internal class Taps {
    private var at = Offset.Zero
    private var time = 0L
    private var count = 0

    fun next(position: Offset, uptime: Long, within: Long, near: Float): Int {
        count = if (uptime - time <= within && (position - at).getDistance() <= near) count % 3 + 1 else 1
        at = position
        time = uptime
        return count
    }
}

private suspend fun AwaitPointerEventScope.gesture(
    canvas: OfficeCanvasState, gestures: () -> OfficeGestures, taps: Taps, maxSpeed: Float,
) {
    val down = awaitFirstDown()
    val carried = canvas.halt()
    down.consume()
    canvas.held = true
    try {
        follow(canvas, gestures, taps, maxSpeed, down, carried)
    } finally {
        canvas.held = false
        canvas.stopEdge()
    }
}

private suspend fun AwaitPointerEventScope.follow(
    canvas: OfficeCanvasState, gestures: () -> OfficeGestures, taps: Taps, maxSpeed: Float,
    down: PointerInputChange, carried: Float,
) {
    val tracker = VelocityTracker()
    tracker.addPointerInputChange(down)
    var travelled = Offset.Zero
    var pinched = false
    // A touch that only stops a fling asks for nothing else.
    val stops = abs(carried) > 100f
    val handler = if (stops) null else gestures().drag(down.position)

    // Until the finger moves, lifts or stays long enough
    var lifted: PointerInputChange? = null
    val trail = ArrayList<Offset>()
    val decided = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.first()
            tracker.addPointerInputChange(change)
            if (event.changes.count { it.pressed } > 1) {
                pinched = true
                break
            }
            if (!change.pressed) {
                lifted = change
                break
            }
            travelled += change.position - change.previousPosition
            trail += change.position
            if (travelled.getDistance() > viewConfiguration.touchSlop) break
        }
        true
    }

    if (decided == null && handler == null && !stops) {
        gestures().hold(canvas.toDocument(down.position))
        var moved = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.first()
                change.consume()
                if (!change.pressed) return
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) moved = true
                if (moved && change.position != change.previousPosition) gestures().holdMove(change.position)
            }
        } finally {
            gestures().holdEnd()
        }
    }
    if (lifted != null) {
        handler?.cancel()
        if (stops) return
        val count = taps.next(
            down.position, down.uptimeMillis, viewConfiguration.doubleTapTimeoutMillis, viewConfiguration.touchSlop * 3,
        )
        gestures().tap(canvas.toDocument(down.position), count)
        return
    }

    if (handler != null) {
        if (!pinched) {
            if (drag(handler, if (decided == null) emptyList() else trail)) return
            pinched = true
        } else {
            handler.cancel()
        }
    }

    // A page is mostly read up and down: a swipe that is nearly upright does not slide it sideways.
    val upright = !pinched && canvas.kind == OfficeKind.TEXT && abs(travelled.y) > 2 * abs(travelled.x)
    var locked = upright
    canvas.pinching = pinched
    if (!pinched) canvas.drag(if (locked) Offset(0f, travelled.y) else travelled)
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.count { it.pressed }
        if (pressed > 1) {
            pinched = true
            canvas.pinching = true
            locked = false
            tracker.resetTracking()
            canvas.zoomBy(event.calculateZoom(), event.calculateCentroid(useCurrent = false), event.calculatePan())
        } else {
            event.changes.firstOrNull { it.pressed || it.previousPressed }?.let {
                tracker.addPointerInputChange(it)
                if (it.pressed && it.previousPressed) {
                    val step = it.position - it.previousPosition
                    canvas.drag(if (locked) Offset(0f, step.y) else step)
                }
            }
        }
        event.changes.forEach { it.consume() }
        if (pressed == 0) break
    }
    // Pinched below the width of the screen: back to it.
    if (canvas.kind != OfficeKind.SHEET && canvas.zoom < canvas.fit) {
        canvas.zoomTo(canvas.fit, Offset(canvas.width / 2f, canvas.height / 2f))
        return
    }
    canvas.settle()
    val velocity = tracker.calculateVelocity(Velocity(maxSpeed, maxSpeed))
    if (abs(velocity.y) > viewConfiguration.minimumFlingVelocity || abs(velocity.x) > viewConfiguration.minimumFlingVelocity) {
        canvas.fling(Offset(if (locked) 0f else velocity.x, velocity.y), carried)
    }
}

/** One finger dragging. False when a second one came: what it did is taken back and the two of them move the canvas. */
private suspend fun AwaitPointerEventScope.drag(handler: DragHandler, sofar: List<Offset>): Boolean {
    sofar.forEach(handler::move)
    var finished = false
    try {
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } > 1) return false
            val change = event.changes.first()
            change.consume()
            if (!change.pressed) {
                handler.end()
                finished = true
                return true
            }
            if (change.position != change.previousPosition) handler.move(change.position)
        }
    } finally {
        if (!finished) handler.cancel()
    }
}

private const val BLINK_MILLIS = 530L
