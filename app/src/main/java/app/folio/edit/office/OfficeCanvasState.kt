package app.folio.edit.office

import android.util.Log
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.splineBasedDecay
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.folio.exact.edit.OfficeEvent
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.OfficeKind
import app.folio.exact.edit.OfficePart
import app.folio.exact.edit.OfficeSession
import app.folio.exact.edit.Uno
import app.folio.ui.Motion
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The selected text: the boxes of its lines and the places of its two ends. */
class TextSelection(val areas: List<IntRect>, val start: IntRect?, val end: IntRect?) {
    val isEmpty get() = areas.isEmpty()

    companion object {
        val None = TextSelection(emptyList(), null, null)
    }
}

/** The current cell, or «B2:B10» while a range is selected. */
class OfficeCell(val address: String, val area: IntRect)

/**
 * One document on the canvas: where the screen looks, what the engine says about the cursor, the selection and the
 * rest, and the input that goes to it. Used from the main thread. Made and listened to by [OfficeEditor].
 */
@Stable
class OfficeCanvasState(val session: OfficeSession, internal val density: Density) {
    val kind: OfficeKind = session.kind

    /** Lives until [close]: what an editor starts for the document belongs here. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val view = Viewed()
    internal val tiles = OfficeTiles(session, scope, previews = kind != OfficeKind.SHEET) { drawn++ }
    val input = OfficeInput(this)

    /** Grows with every picture that arrives, so that the canvas is drawn again. */
    internal var drawn by mutableIntStateOf(0)
        private set

    private var scale by mutableFloatStateOf(0f)
    private var x by mutableFloatStateOf(0f)
    private var y by mutableFloatStateOf(0f)

    /** Pixels in one twip. Setting it zooms about the middle of the screen. */
    var zoom: Float
        get() = scale
        set(value) {
            if (scale <= 0f) return
            halt()
            zoomBy(value / scale, Offset(width / 2f, height / 2f), Offset.Zero)
            settle()
        }

    /** The point of the zoomed document in the top left corner of the canvas. */
    val offset: Offset get() = Offset(x, y)

    var width by mutableIntStateOf(0)
        private set
    var height by mutableIntStateOf(0)
        private set

    /** What the bars, the panel and the keyboard cover, in pixels. */
    var roomLeft = 0f
        private set
    var roomTop by mutableFloatStateOf(0f)
        private set
    var roomRight = 0f
        private set
    var roomBottom by mutableFloatStateOf(0f)
        private set

    /** The zoom that shows the document as wide as the screen; for a spreadsheet its usual size. */
    var fit = 0f
        private set

    // The document

    var size by mutableStateOf(IntSize.Zero)
        private set

    /** Word: the pages. */
    var pages by mutableStateOf(emptyList<IntRect>())
        private set
    var parts by mutableStateOf(emptyList<OfficePart>())
        private set

    /** The sheet or slide on the screen. */
    var part by mutableIntStateOf(0)
        private set

    // What the engine says

    /** The text cursor, null while there is none. */
    var cursor by mutableStateOf<IntRect?>(null)
        private set
    var selection by mutableStateOf(TextSelection.None)
        private set
    var target by mutableStateOf<ObjectTarget?>(null)
        private set
    var cell by mutableStateOf<OfficeCell?>(null)
        private set
    var cellRange by mutableStateOf<IntRect?>(null)
        private set
    var fillHandle by mutableStateOf<IntRect?>(null)
        private set
    /**
     * True when nothing may be pasted where the cursor is, and that was said. The engine answers a paste into a protected
     * cell or into an array with a dialog that nobody can close, and never comes back.
     */
    var refusesPaste: () -> Boolean = { false }

    var formula by mutableStateOf("")
        private set
    var shown by mutableStateOf("")
        private set
    private val states = mutableStateMapOf<String, String>()

    /** The last value of «.uno:Bold» and the like, null when the engine has not said. */
    fun state(command: String): String? = states[command]

    /** A cell is being typed in. */
    val cellOpen: Boolean get() = kind == OfficeKind.SHEET && cursor != null

    // What the user does

    /** The keyboard is wanted. */
    var typing by mutableStateOf(false)
        private set

    /** Grows with every wish to see the keyboard, also when it is wanted already and was hidden. */
    var keyboardAsked by mutableIntStateOf(0)
        private set

    fun showKeyboard() {
        typing = true
        keyboardAsked++
    }

    fun hideKeyboard() {
        typing = false
    }

    /** Whether a selection gets handles; a search switches them off while it shows its finds. */
    var handles by mutableStateOf(true)

    /** Neither selection nor cursor is drawn: a search is going through its finds, one selection after another. */
    var unmarked by mutableStateOf(false)

    /** The menu over the selection, or over the cursor after a long press. */
    var menu by mutableStateOf(false)

    /** The point under the loupe, null while there is none. */
    var loupe by mutableStateOf<Offset?>(null)

    /** A finger is on the canvas. */
    var held by mutableStateOf(false)
        internal set
    internal var pinching = false

    /** A handle or an object is being dragged: the screen does not follow the cursor meanwhile. */
    internal var dragging by mutableStateOf(false)

    /** Where the chosen object is being dragged to, and the guides it clings to (twips). */
    internal var preview by mutableStateOf<ObjectTarget?>(null)
    internal var guideX by mutableStateOf<Float?>(null)
    internal var guideY by mutableStateOf<Float?>(null)

    /** Pixels a second of the running fling; 0 when nothing flies. */
    var speed by mutableFloatStateOf(0f)
        private set

    /** Whether the cell cursor is drawn by the canvas; a spreadsheet with its own outline switches it off. */
    var drawsCell = true

    /** The document was changed by the user: called with every change, also with undo. */
    var onEdited: () -> Unit = {}

    /** Another sheet or slide is on the screen. */
    var onPartChanged: (Int) -> Unit = {}

    /** An action runs that nothing may get into: keys are not taken. Touches do not get this far. */
    var busy: () -> Boolean = { false }

    /**
     * A spreadsheet is laid out anew for the zoom of its tiles, and cells far from the first one move with it. Called
     * when the tiles change from [from] twips each to [to], with the [offset] in the new zoom: returns the offset that
     * keeps the same cells on the screen.
     */
    var relevel: ((from: Int, to: Int, offset: Offset) -> Offset)? = null

    private var motion: Job? = null
    private var edge: Job? = null
    private var pagesAsked: Job? = null

    /**
     * The one collector of the session's events: what came before it is kept for the first and only for it. [handOn]
     * gets every event after the canvas has taken it in.
     */
    internal fun listen(handOn: (OfficeEvent) -> Unit) {
        scope.launch {
            session.events.collect {
                on(it)
                handOn(it)
            }
        }
    }

    /** Reads what the canvas needs before it can show anything. */
    internal suspend fun load() {
        size = session.size()
        parts = session.parts()
        if (kind == OfficeKind.TEXT) pages = session.pages()
        relayout()
    }

    private fun on(event: OfficeEvent) {
        when (event) {
            is OfficeEvent.Dirty -> tiles.dirty(event.part, event.area)
            is OfficeEvent.Cursor -> {
                cursor = event.area.takeIf { event.visible && it != IntRect.Zero }
                input.cursorMoved(cursor)
            }
            is OfficeEvent.Selection -> {
                selection = if (event.areas.isEmpty()) TextSelection.None
                else TextSelection(event.areas, event.start, event.end)
            }
            is OfficeEvent.Object -> {
                target = ObjectTarget.of(event)
                preview = null
            }
            is OfficeEvent.Cell -> cell = OfficeCell(event.address, event.area)
            is OfficeEvent.CellRange -> {
                cellRange = event.area
                fillHandle = event.fillHandle
            }
            is OfficeEvent.Formula -> formula = event.text
            is OfficeEvent.Shown -> shown = event.text
            is OfficeEvent.State -> states[event.command] = event.value
            is OfficeEvent.Size -> {
                size = event.size
                refresh()
            }
            is OfficeEvent.Parts -> readParts(event.current)
            is OfficeEvent.Geometry -> scope.launch {
                attempt { size = session.size() }
                relayout()
            }
            is OfficeEvent.Message -> Log.w("FolioEdit", "the engine: ${event.text}")
            is OfficeEvent.Found -> Unit
        }
    }

    private fun refresh() {
        relayout()
        if (kind != OfficeKind.TEXT) return
        pagesAsked?.cancel()
        pagesAsked = scope.launch {
            attempt { pages = session.pages() }
            relayout()
        }
    }

    private fun readParts(current: Int) {
        scope.launch {
            attempt {
                parts = session.parts()
                if (kind != OfficeKind.TEXT && current != part) turnedTo(current)
            }
        }
    }

    /** Shows the sheet or slide [index]. */
    suspend fun showPart(index: Int) {
        input.commit()
        attempt {
            session.setPart(index)
            turnedTo(index)
        }
    }

    private suspend fun turnedTo(index: Int) {
        val other = index != part
        part = index
        if (other) {
            cursor = null
            selection = TextSelection.None
            target = null
            preview = null
            menu = false
            // Its pictures may have missed changes while another part was shown.
            tiles.dirty(index, null)
            input.jumped()
            onPartChanged(index)
        }
        size = session.size()
        if (other && kind == OfficeKind.SHEET) {
            // Not under the row heads of the spreadsheet editor.
            x = -roomLeft
            y = -roomTop
        }
        relayout()
    }

    /** A dead engine answers nothing: the session tells of it elsewhere. */
    private inline fun attempt(block: () -> Unit) {
        try {
            block()
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "the engine did not answer", e)
        }
    }

    // Layout

    /** The document in twips, as far as the screen may go. */
    private val bounds: IntRect
        get() {
            if (kind == OfficeKind.TEXT && pages.isNotEmpty()) {
                var left = pages.first().left
                var right = pages.first().right
                for (page in pages) {
                    left = minOf(left, page.left)
                    right = maxOf(right, page.right)
                }
                return IntRect(
                    left - PAGE_MARGIN, pages.first().top - PAGE_MARGIN, right + PAGE_MARGIN, pages.last().bottom + PAGE_MARGIN,
                )
            }
            if (kind == OfficeKind.SHEET && scale > 0f) {
                // Room for cells that are still empty.
                return IntRect(0, 0, size.width + (width / scale).roundToInt(), size.height + (height / scale).roundToInt())
            }
            return IntRect(0, 0, size.width, size.height)
        }

    private fun fitted(): Float {
        val available = (width - roomLeft - roomRight).coerceAtLeast(1f)
        val box = bounds
        return when (kind) {
            // 96 pixels of a desktop to an inch of 1440 twips.
            OfficeKind.SHEET -> density.density / 15f
            OfficeKind.TEXT -> available / box.width.coerceAtLeast(1)
            OfficeKind.SLIDES -> min(
                available / box.width.coerceAtLeast(1),
                (height - roomTop - roomBottom).coerceAtLeast(height / 3f) / box.height.coerceAtLeast(1),
            ) * .96f
        }
    }

    internal fun place(toWidth: Int, toHeight: Int, left: Float, top: Float, right: Float, bottom: Float) {
        if (toWidth <= 0 || toHeight <= 0) return
        if (toWidth == width && toHeight == height && left == roomLeft && top == roomTop && right == roomRight &&
            bottom == roomBottom
        ) {
            return
        }
        val resized = toWidth != width
        // What stands in the middle under the top bar stays there when the screen turns.
        val atX = if (scale > 0f) (x + (roomLeft + width - roomRight) / 2) / scale else 0f
        val atY = if (scale > 0f) (y + roomTop) / scale else 0f
        width = toWidth
        height = toHeight
        roomLeft = left
        roomTop = top
        roomRight = right
        roomBottom = bottom
        if (scale > 0f && resized) {
            val next = fitted()
            scale *= next / fit
            fit = next
            x = atX * scale - (roomLeft + width - roomRight) / 2
            y = atY * scale - roomTop
        }
        relayout()
    }

    /** The document or the screen changed its size. */
    private fun relayout() {
        if (width == 0 || size == IntSize.Zero) return
        val first = scale == 0f
        if (first) {
            fit = fitted()
            scale = fit
            x = bounds.left * scale - roomLeft
            y = bounds.top * scale - roomTop
        }
        clamp(x, y)
        if (first) settle() else moved()
    }

    private fun clamp(toX: Float, toY: Float) {
        val box = bounds
        val lowX = box.left * scale - roomLeft
        val highX = box.right * scale + roomRight - width
        x = if (highX <= lowX) (lowX + highX) / 2 else toX.coerceIn(lowX, highX)
        val lowY = box.top * scale - roomTop
        val highY = box.bottom * scale + roomBottom - height
        // A slide stands in the middle of the free room, a short document or sheet under the top bar.
        y = if (highY <= lowY) (if (kind == OfficeKind.SLIDES) (lowY + highY) / 2 else lowY) else toY.coerceIn(lowY, highY)
    }

    /** Tells the engine and the tiles where the screen is. */
    private fun moved() {
        if (scale <= 0f || width == 0) return
        val box = bounds
        view.x = x
        view.y = y
        view.zoom = scale
        view.width = width
        view.height = height
        view.part = part
        view.left = box.left.coerceAtLeast(0)
        view.top = box.top.coerceAtLeast(0)
        view.right = box.right
        view.bottom = box.bottom
        view.fast = pinching || abs(speed) > 2f * height
        view.pinching = pinching
        session.visible(
            IntRect(
                (x / scale).roundToInt().coerceAtLeast(0), (y / scale).roundToInt().coerceAtLeast(0),
                ((x + width) / scale).roundToInt(), ((y + height) / scale).roundToInt(),
            ),
        )
        tiles.update(view)
    }

    // Places

    fun toDocument(at: Offset): IntOffset = if (scale <= 0f) IntOffset.Zero
    else IntOffset(((x + at.x) / scale).roundToInt().coerceAtLeast(0), ((y + at.y) / scale).roundToInt().coerceAtLeast(0))

    fun toScreen(area: IntRect): Rect =
        Rect(area.left * scale - x, area.top * scale - y, area.right * scale - x, area.bottom * scale - y)

    fun toScreen(area: Rect): Rect =
        Rect(area.left * scale - x, area.top * scale - y, area.right * scale - x, area.bottom * scale - y)

    // Movement

    /** Stops a fling and tells how fast it was. */
    internal fun halt(): Float {
        val was = speed
        motion?.cancel()
        speed = 0f
        return was
    }

    internal fun drag(by: Offset) {
        val before = y
        clamp(x - by.x, y - by.y)
        if (y != before) view.down = y > before
        moved()
    }

    internal fun zoomBy(factor: Float, at: Offset, by: Offset) {
        if (scale <= 0f) return
        val most = if (kind == OfficeKind.SHEET) MAX_SHEET_ZOOM else MAX_ZOOM
        val next = (scale * factor).coerceIn(fit * MIN_ZOOM, fit * most)
        val grown = next / scale
        val toX = (x + at.x) * grown - at.x - by.x
        val toY = (y + at.y) * grown - at.y - by.y
        scale = next
        clamp(toX, toY)
        moved()
    }

    /** The end of a movement: the sharp tiles are now painted for this zoom. */
    internal fun settle() {
        pinching = false
        if (scale <= 0f) return
        val level = (OfficeTiles.SHARP / scale).roundToInt().coerceIn(1, 0x7FFFF)
        if (level != view.level) {
            val kept = relevel?.takeIf { view.level > 0 }?.invoke(view.level, level, offset)
            if (kept != null) clamp(kept.x, kept.y)
            view.level = level
            session.zoom(OfficeTiles.SHARP, level)
        }
        moved()
    }

    /** Several swipes one after another add up, as in any Android list. */
    internal fun fling(velocity: Offset, carried: Float) {
        val down = -velocity.y + if (sign(carried) == sign(-velocity.y)) carried else 0f
        val decay = splineBasedDecay<Float>(density)
        motion = scope.launch(AndroidUiDispatcher.Main) {
            if (abs(velocity.x) > 200f) {
                launch {
                    var last = 0f
                    AnimationState(0f, -velocity.x).animateDecay(decay) {
                        clamp(x + value - last, y)
                        last = value
                        moved()
                    }
                }
            }
            var last = 0f
            AnimationState(0f, down.coerceIn(-MAX_SPEED, MAX_SPEED)).animateDecay(decay) {
                val before = y
                val step = value - last
                clamp(x, y + step)
                last = value
                speed = this.velocity
                view.down = step > 0
                moved()
                if (y == before && abs(step) > 1f) cancelAnimation()
            }
            speed = 0f
            moved()
        }
    }

    internal fun zoomTo(target: Float, at: Offset) {
        halt()
        pinching = true
        motion = scope.launch(AndroidUiDispatcher.Main) {
            animate(scale, target, animationSpec = tween(250)) { value, _ -> zoomBy(value / scale, at, Offset.Zero) }
            settle()
        }
    }

    /** Brings [area] (twips) out from under the bars and the keyboard; [room] is what covers the canvas. */
    suspend fun reveal(area: IntRect, room: PaddingValues) {
        with(density) {
            reveal(
                area, room.calculateStartPadding(LayoutDirection.Ltr).toPx(), room.calculateTopPadding().toPx(),
                room.calculateEndPadding(LayoutDirection.Ltr).toPx(), room.calculateBottomPadding().toPx(),
            )
        }
    }

    internal suspend fun reveal(
        area: IntRect, left: Float = roomLeft, top: Float = roomTop, right: Float = roomRight, bottom: Float = roomBottom,
    ) {
        if (scale <= 0f || held) return
        val margin = with(density) { REVEAL_MARGIN.toPx() }
        val box = toScreen(area)
        val lowest = height - bottom - margin
        val furthest = width - right - margin
        // The beginning of what is taller than the free room wins.
        val toY = y + when {
            box.bottom > lowest -> minOf(box.bottom - lowest, box.top - top - margin)
            box.top < top + margin -> box.top - (top + margin)
            else -> 0f
        }
        val toX = x + when {
            box.right > furthest -> minOf(box.right - furthest, box.left - left - margin)
            box.left < left + margin -> box.left - (left + margin)
            else -> 0f
        }
        if (abs(toX - x) < 1f && abs(toY - y) < 1f) return
        halt()
        val fromX = x
        val fromY = y
        withContext(AndroidUiDispatcher.Main) {
            animate(0f, 1f, animationSpec = tween(REVEAL_MILLIS, easing = Motion.Standard)) { done, _ ->
                // A finger that came meanwhile has the last word.
                if (held) return@animate
                clamp(fromX + (toX - fromX) * done, fromY + (toY - fromY) * done)
                moved()
            }
        }
    }

    /**
     * While something is dragged to [at] near the top or the bottom of the free room, the document scrolls under it and
     * [again] repeats the drag for the new place.
     */
    internal fun scrollAtEdge(at: Offset, again: () -> Unit) {
        stopEdge()
        val zone = with(density) { EDGE_ZONE.toPx() }
        val step = with(density) { EDGE_STEP.toPx() }
        val by = when {
            at.y < roomTop + zone -> -step
            at.y > height - roomBottom - zone -> step
            else -> return
        }
        edge = scope.launch(AndroidUiDispatcher.Main) {
            while (isActive) {
                withFrameNanos { }
                val before = y
                clamp(x, y + by)
                if (y == before) break
                moved()
                again()
            }
        }
    }

    internal fun stopEdge() {
        edge?.cancel()
        edge = null
    }

    // Input

    /** A tap for the engine: [count] 2 selects a word or opens the text of an object, 3 selects a paragraph. */
    fun tap(at: IntOffset, count: Int = 1) {
        input.commit()
        session.tap(at, count)
        input.jumped()
    }

    fun key(key: OfficeKey, shift: Boolean = false) {
        input.commit()
        session.key(key, shift)
        input.jumped()
        if (key in CHANGING_KEYS) onEdited()
    }

    /** Runs a command of the catalogue on what is selected. False when the engine did not answer. */
    suspend fun run(command: Uno): Boolean {
        input.commit()
        input.jumped()
        val done = try {
            session.run(command)
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "${command.name} failed", e)
            return false
        }
        if (changes(command)) onEdited()
        return done
    }

    private fun changes(command: Uno): Boolean = when (command.name) {
        "GoToCell", "SelectAll", "GoToStartOfDoc", "GoToEndOfDoc", "Show" -> false
        // 0 finds one, 1 finds all; 2 and 3 replace.
        "ExecuteSearch" -> (command.args["SearchItem.Command"]?.value?.toString()?.toIntOrNull() ?: 0) >= 2
        else -> true
    }

    /**
     * Closes a cell that is being typed in, with what was typed. Saving closes it anyway, so this is done before, and
     * the next letter does not fall into a cell that looks open and is not.
     */
    fun commitCell() {
        if (!cellOpen) return
        key(OfficeKey.ENTER)
        cursor = null
    }

    internal fun close() {
        halt()
        stopEdge()
        tiles.close()
        scope.cancel()
    }

    private companion object {
        const val MIN_ZOOM = .5f
        const val MAX_ZOOM = 8f
        const val MAX_SHEET_ZOOM = 5f
        const val MAX_SPEED = 60_000f
        const val PAGE_MARGIN = 120
        const val REVEAL_MILLIS = 200
        val REVEAL_MARGIN = 24.dp
        val EDGE_ZONE = 56.dp
        val EDGE_STEP = 8.dp
        val CHANGING_KEYS = setOf(OfficeKey.ENTER, OfficeKey.BACKSPACE, OfficeKey.DELETE, OfficeKey.TAB)
    }
}
