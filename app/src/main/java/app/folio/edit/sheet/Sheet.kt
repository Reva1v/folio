package app.folio.edit.sheet

import android.util.Log
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import app.folio.edit.office.OfficeCanvasState
import app.folio.edit.office.OfficeTiles
import app.folio.exact.edit.OfficeEvent
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A quarter of a sheet with frozen rows or columns: what of the screen it covers, and where the document stands in it
 * (a place of the zoomed document minus [offset] is the place on the screen).
 */
internal class Pane(val clip: Rect, val offsetX: Float, val offsetY: Float)

/**
 * What the grid knows of the sheet on the screen: its sizes, the selection, what is frozen. Used from the main thread.
 * Places of the screen are pixels of the canvas, whose room begins under the column heads and after the row heads.
 */
@Stable
internal class Sheet(val canvas: OfficeCanvasState) {
    /** Null until the engine has told the sizes. */
    var geometry by mutableStateOf<SheetGeometry?>(null)
        private set

    /** Grows with every new geometry, to draw again. */
    var measured by mutableIntStateOf(0)
        private set

    /** The cell the input goes to, and the merged block it stands in. */
    var cursor by mutableStateOf(Block(0, 0, 0, 0))
        private set

    /** The range as the engine last named it: indices do not move with the zoom, as its areas do. */
    private var named: Block? = null

    /** The last word of the engine about its cursor: the address and the size. */
    private var told: Pair<String, IntRect>? = null

    /** The cursor as the engine last told it, for when a tap turned out to hit an object. */
    private var engineCursor = Block(0, 0, 0, 0)

    /** Frozen panes as the file says, by the name of the sheet; the engine tells only of the sheet it opened on. */
    var fileFrozen by mutableStateOf(emptyMap<String, Pair<Int, Int>>())

    /** The selected range, null while only the cursor is. */
    var range by mutableStateOf<Block?>(null)
        private set

    val selection: Block get() = range ?: cursor

    /** Whether more than one cell is selected: a merged cell alone is one. */
    val ranged: Boolean get() = range.let { it != null && it != cursor }

    /** «Сумма 12», «Среднее 4» and how many numbers of a range. */
    var sum by mutableStateOf<String?>(null)
        private set
    var average by mutableStateOf<String?>(null)
        private set
    var numbers by mutableIntStateOf(0)
        private set

    /** Frozen columns and rows of every part. */
    private val frozenColumns = mutableStateMapOf<Int, Int>()
    private val frozenRows = mutableStateMapOf<Int, Int>()

    /** A finger drags the selection: what the engine says about older ones does not count. */
    var held = false

    private var asked: Job? = null
    private var again = false
    private var counting: Job? = null
    private var addressed: Block? = null

    /** The selection the bar is to show. */
    var onSelected: (String) -> Unit = {}

    // Geometry

    /** Pixels of a twip in the tiles, computed as the engine does: screen dots per twip times the zoom. */
    private fun pixelsPerTwip(level: Int): Double = (96.0 / 1440.0) * (OfficeTiles.SHARP * 15.0 / level)

    /** The sizes laid out for the zoom of the tiles on the screen. */
    fun measure(level: Int = canvas.view.level): SheetGeometry? {
        val now = geometry ?: return null
        if (level <= 0) return null
        val ppt = pixelsPerTwip(level)
        now.columns.scale(ppt)
        now.rows.scale(ppt)
        return now
    }

    /** Asks the engine for the sizes again: rows or columns changed, or another sheet is on the screen. */
    fun reload() {
        if (asked?.isActive == true) {
            again = true
            return
        }
        asked = canvas.scope.launch {
            do {
                again = false
                val part = canvas.part
                try {
                    val answer = canvas.session.ask(SheetGeometry.QUESTION) ?: break
                    val read = withContext(Dispatchers.Default) { SheetGeometry.parse(answer) }
                    if (read == null) {
                        Log.w("FolioEdit", "the sizes of the sheet cannot be read")
                    } else if (part == canvas.part) {
                        geometry = read
                        measured++
                        remeasureCursor()
                    } else {
                        again = true
                    }
                } catch (e: OfficeException) {
                    Log.w("FolioEdit", "no sizes of the sheet", e)
                    break
                }
            } while (again)
        }
    }

    /** Keeps the cell in the middle of the free room there when the tiles change their zoom. */
    fun relevel(from: Int, to: Int, offset: Offset): Offset {
        val zoom = canvas.zoom
        val middle = Offset(
            (canvas.roomLeft + canvas.width - canvas.roomRight) / 2,
            (canvas.roomTop + canvas.height - canvas.roomBottom) / 2,
        )
        val x = (offset.x + middle.x) / zoom.toDouble()
        val y = (offset.y + middle.y) / zoom.toDouble()
        val old = measure(from) ?: return offset
        // Above and before the sheet there are no cells that could move.
        val column = if (x > 0) old.columns.at(x) else -1
        val row = if (y > 0) old.rows.at(y) else -1
        val alongColumn = if (column < 0) 0.0 else share(x, old.columns.begin(column), old.columns.end(column))
        val alongRow = if (row < 0) 0.0 else share(y, old.rows.begin(row), old.rows.end(row))
        val new = measure(to) ?: return offset
        val toX = if (column < 0) offset.x else {
            val begin = new.columns.begin(column)
            ((begin + (new.columns.end(column) - begin) * alongColumn) * zoom - middle.x).toFloat()
        }
        val toY = if (row < 0) offset.y else {
            val begin = new.rows.begin(row)
            ((begin + (new.rows.end(row) - begin) * alongRow) * zoom - middle.y).toFloat()
        }
        return Offset(toX, toY)
    }

    private fun share(at: Double, begin: Double, end: Double) =
        if (end > begin) ((at - begin) / (end - begin)).coerceIn(0.0, 1.0) else 0.0

    // Frozen panes and places

    val frozenColumnCount: Int get() = frozenColumns[canvas.part] ?: fileFrozen[partName]?.first ?: 0
    val frozenRowCount: Int get() = frozenRows[canvas.part] ?: fileFrozen[partName]?.second ?: 0

    private val partName: String? get() = canvas.parts.getOrNull(canvas.part)?.name

    /** Rows or columns were put in or taken out among the frozen ones: so many stay put now. */
    fun refreeze(columns: Int, rows: Int) {
        frozenColumns[canvas.part] = columns.coerceAtLeast(0)
        frozenRows[canvas.part] = rows.coerceAtLeast(0)
    }

    /** How many columns stay put: none when they would take most of the screen. */
    fun keptColumns(): Int {
        val count = frozenColumnCount
        val now = measure() ?: return 0
        if (count <= 0) return 0
        val wide = now.columns.begin(count) * canvas.zoom
        return if (wide > (canvas.width - canvas.roomLeft - canvas.roomRight) * MOST_FROZEN) 0 else count
    }

    fun keptRows(): Int {
        val count = frozenRowCount
        val now = measure() ?: return 0
        if (count <= 0) return 0
        val high = now.rows.begin(count) * canvas.zoom
        return if (high > (canvas.height - canvas.roomTop - canvas.roomBottom) * MOST_FROZEN) 0 else count
    }

    /** The screen width and height of what stays put. */
    fun frozen(): Offset {
        val now = measure() ?: return Offset.Zero
        val columns = keptColumns()
        val rows = keptRows()
        return Offset(
            if (columns == 0) 0f else (now.columns.begin(columns) * canvas.zoom).toFloat(),
            if (rows == 0) 0f else (now.rows.begin(rows) * canvas.zoom).toFloat(),
        )
    }

    /** Where the left edge of [column] stands on the screen. */
    fun screenX(column: Int): Float {
        val now = measure() ?: return 0f
        val at = (now.columns.begin(column) * canvas.zoom).toFloat()
        return if (column < keptColumns()) at + canvas.roomLeft else at - canvas.offset.x
    }

    fun screenY(row: Int): Float {
        val now = measure() ?: return 0f
        val at = (now.rows.begin(row) * canvas.zoom).toFloat()
        return if (row < keptRows()) at + canvas.roomTop else at - canvas.offset.y
    }

    /** The column under [x] of the screen, the frozen ones first. */
    fun columnAt(x: Float): Int {
        val now = measure() ?: return 0
        val frozen = frozen().x
        val at = if (frozen > 0 && x < canvas.roomLeft + frozen) x - canvas.roomLeft else x + canvas.offset.x
        return now.columns.at(at / canvas.zoom.toDouble())
    }

    fun rowAt(y: Float): Int {
        val now = measure() ?: return 0
        val frozen = frozen().y
        val at = if (frozen > 0 && y < canvas.roomTop + frozen) y - canvas.roomTop else y + canvas.offset.y
        return now.rows.at(at / canvas.zoom.toDouble())
    }

    /** The place of the zoomed document, in twips, that [screen] shows: for the engine. */
    fun documentAt(screen: Offset): Pair<Double, Double> {
        val frozen = frozen()
        val zoom = canvas.zoom.toDouble()
        val x = if (frozen.x > 0 && screen.x < canvas.roomLeft + frozen.x) screen.x - canvas.roomLeft
        else screen.x + canvas.offset.x
        val y = if (frozen.y > 0 && screen.y < canvas.roomTop + frozen.y) screen.y - canvas.roomTop
        else screen.y + canvas.offset.y
        return x / zoom to y / zoom
    }

    /** [block] in twips of the zoomed document. */
    fun area(block: Block): IntRect? {
        val now = measure() ?: return null
        return IntRect(
            now.columns.begin(block.left).toInt(), now.rows.begin(block.top).toInt(),
            now.columns.end(block.right).toInt(), now.rows.end(block.bottom).toInt(),
        )
    }

    // The selection

    fun on(event: OfficeEvent) {
        when (event) {
            is OfficeEvent.Cell -> if (':' in event.address) onNamed(event.address) else onCursor(event.address, event.area)
            is OfficeEvent.CellRange -> onRange(event.area)
            is OfficeEvent.Object -> if (event.area != null && !held) {
                cursor = engineCursor
                range = null
                report()
            }
            is OfficeEvent.Geometry -> reload()
            // The engine sends the size after rows were hidden or grew, not always the word about the geometry.
            is OfficeEvent.Size -> reload()
            is OfficeEvent.Parts -> reload()
            is OfficeEvent.State -> when (event.command) {
                ".uno:FreezePanesColumn" -> freeze(frozenColumns, event.value)
                ".uno:FreezePanesRow" -> freeze(frozenRows, event.value)
                ".uno:FreezePanes" -> if (event.value == "false") {
                    frozenColumns.remove(canvas.part)
                    frozenRows.remove(canvas.part)
                }
                ".uno:StateTableCell" -> totals(event.value)
                else -> Unit
            }
            else -> Unit
        }
    }

    /** «1 / 0»: so many are frozen on that part. */
    private fun freeze(of: MutableMap<Int, Int>, value: String) {
        val count = value.substringBefore('/').trim().toIntOrNull() ?: return
        val part = value.substringAfter('/', "").trim().toIntOrNull() ?: canvas.part
        of[part] = count
    }

    /** The cell at [address] with the size of its cursor, [area]: a merged one takes more columns and rows. */
    private fun extent(address: String, area: IntRect): Block? {
        val (column, row) = Cells.parse(address) ?: return null
        var right = column
        var bottom = row
        // By the size alone: the place may be of the zoom before.
        val now = measure()
        if (now != null) {
            val slack = SLACK_PIXELS / pixelsPerTwip(canvas.view.level)
            right = across(now.columns, column, area.width - slack)
            bottom = across(now.rows, row, area.height - slack)
        }
        return Block(column, row, right, bottom)
    }

    /** The cursor may be told before the sizes it was measured with, as after undo brings hidden rows back. */
    private fun remeasureCursor() {
        val (address, area) = told ?: return
        if (cursor != engineCursor) return
        val block = extent(address, area) ?: return
        if (block.left != cursor.left || block.top != cursor.top || block == cursor) return
        cursor = block
        engineCursor = block
    }

    private fun onCursor(address: String, area: IntRect) {
        if (held) return
        told = address to area
        cursor = extent(address, area) ?: return
        engineCursor = cursor
        report()
    }

    private fun onRange(area: IntRect?) {
        if (held) return
        val now = measure()
        range = when {
            area == null -> null
            named != null -> named
            now == null -> null
            else -> Block(
                now.columns.at(area.left + EDGE_SLACK), now.rows.at(area.top + EDGE_SLACK),
                now.columns.at(area.right - EDGE_SLACK), now.rows.at(area.bottom - EDGE_SLACK),
            )
        }
        report()
    }

    /** The last of the visible ones from [first] that together are not longer than [length] twips. */
    private fun across(axis: Axis, first: Int, length: Double): Int {
        var last = first
        while (axis.end(last) - axis.begin(first) < length) {
            val next = axis.next(last, 1)
            if (next == last) break
            last = next
        }
        return last
    }

    private fun onNamed(address: String) {
        if (held) return
        named = Block.parse(address) ?: return
        // The name of a new range may come after its area. A merged cell has a name of this kind too, but no area.
        if (range != null) {
            range = named
            report()
        }
    }

    private fun report() {
        val now = selection
        if (now == addressed) return
        addressed = now
        val name = if (ranged) now.address else Cells.name(cursor.left, cursor.top)
        if (!ranged) {
            counting?.cancel()
            sum = null
            average = null
            numbers = 0
        }
        onSelected(name)
        if (ranged) count(now)
    }

    /** Reports the address again, after the bar was told something else. */
    fun repeat() {
        addressed = null
        report()
    }

    /** «Average: 3000; Sum: 27000» */
    private fun totals(value: String) {
        var total: String? = null
        var mean: String? = null
        value.split(';').forEach {
            val name = it.substringBefore(':').trim()
            val number = it.substringAfter(':', "").trim()
            if (number.isEmpty()) return@forEach
            when (name) {
                "Sum", "Сумма" -> total = number
                "Average", "Среднее" -> mean = number
            }
        }
        sum = total
        average = mean
    }

    private fun count(block: Block) {
        counting?.cancel()
        numbers = 0
        val cells = (block.right - block.left + 1).toLong() * (block.bottom - block.top + 1)
        if (cells > COUNT_MOST) return
        counting = canvas.scope.launch {
            delay(COUNT_AFTER)
            if (held) return@launch
            val text = selectedText() ?: return@launch
            numbers = withContext(Dispatchers.Default) { text.split('\t', '\n').count(::isNumber) }
        }
    }

    suspend fun selectedText(): String? = try {
        canvas.session.selected()?.decodeToString()
    } catch (e: OfficeException) {
        Log.w("FolioEdit", "the selection cannot be read", e)
        null
    }

    /**
     * The text of [block], lines for its rows and tabs between its columns, hidden ones too; empty when nothing is
     * there. The engine leaves out the empty rows and columns around what is filled, so where a line stood is known
     * only from [firstFilled]. Moves the engine's selection.
     */
    suspend fun textOf(block: Block): String {
        goto(block.address)
        return selectedText()?.removeSuffix("\n").orEmpty()
    }

    /** The first of [from]..[to] that has something in the block [make] spans, null when none has; by halving. */
    suspend fun firstFilled(from: Int, to: Int, make: (Int, Int) -> Block): Int? {
        if (from > to) return null
        // Tables mostly begin at once: one short question then.
        if (textOf(make(from, from)).isNotBlank()) return from
        if (textOf(make(from, to)).isBlank()) return null
        var low = from
        var high = to
        while (low < high) {
            val middle = (low + high) ushr 1
            if (textOf(make(low, middle)).isNotBlank()) high = middle else low = middle + 1
        }
        return low
    }

    /** Shows [block] as selected at once and tells the engine; [cursorAt] keeps the cursor in a corner of it. */
    fun select(block: Block) {
        cursor = Block(block.left, block.top, block.left, block.top)
        range = if (block.single) null else block
        named = range
        report()
        send(block)
    }

    /**
     * The engine's cursor is on [address] and the grid shows another cell: the grid follows, so that what is shown is
     * what gets changed. By the first cell: a range may be a merged cell, and a real one the engine tells by itself.
     */
    fun adopt(address: String) {
        if (held) return
        val block = Block.parse(address) ?: return
        cursor = Block(block.left, block.top, block.left, block.top)
        engineCursor = cursor
        range = null
        named = null
        // Said again even if the grid was here already: it is the bar that stands elsewhere.
        addressed = null
        report()
    }

    fun send(block: Block) {
        canvas.scope.launch(start = CoroutineStart.UNDISPATCHED) { goto(block.address) }
    }

    /** A tap in the engine's own way, which knows merged cells, pictures and charts; the cell is shown at once. */
    fun tap(screen: Offset) {
        val (x, y) = documentAt(screen)
        val column = columnAt(screen.x)
        val row = rowAt(screen.y)
        cursor = Block(column, row, column, row)
        range = null
        named = null
        canvas.tap(androidx.compose.ui.unit.IntOffset(x.toInt().coerceAtLeast(0), y.toInt().coerceAtLeast(0)), 1)
        report()
    }

    suspend fun goto(address: String): Boolean = canvas.run(Uno("GoToCell", mapOf("ToPoint" to UnoArg.text(address))))

    /** What a part change leaves behind. The engine tells the new cursor by itself, maybe before this. */
    fun turned() {
        geometry = null
        measured++
        named = null
        addressed = null
        sum = null
        average = null
        numbers = 0
        reload()
    }

    private fun isNumber(text: String): Boolean {
        var digits = false
        for (c in text) {
            when {
                c.isDigit() -> digits = true
                c.isLetter() && c !in CURRENCY -> return false
                c == ':' || c == '/' -> return false
            }
        }
        return digits
    }

    private companion object {
        /** A sheet with more frozen than this part of the screen scrolls whole. */
        const val MOST_FROZEN = .6f

        /** The engine's areas end a twip or two before the next cell. */
        const val EDGE_SLACK = 4.0

        /** How far two zooms may differ in the size of one cell. */
        const val SLACK_PIXELS = 2.5

        const val COUNT_MOST = 200_000L
        const val COUNT_AFTER = 200L
        const val CURRENCY = "рруболгрнUAHEUR₽₴$€£E"
    }
}
