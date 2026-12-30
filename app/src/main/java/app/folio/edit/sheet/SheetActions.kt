package app.folio.edit.sheet

import android.util.Log
import app.folio.R
import app.folio.edit.office.OfficeCanvasState
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** The sheet [index] comes on screen. While a formula is typed this only goes there for its cells. */
internal fun SheetEditor.turnTo(index: Int) {
    val canvas = canvas ?: return
    val bar = bar
    if (bar != null && bar.editing && !bar.formulas.isFormula(bar.input.text)) bar.accept()
    ui.context = false
    canvas.scope.launch(start = CoroutineStart.UNDISPATCHED) { canvas.showPart(index) }
}

internal fun SheetEditor.openTab() {
    bar?.accept()
    ui.context = false
    ui.renaming = false
    ui.menu = SheetMenu.TAB
}

internal fun SheetEditor.addSheet() {
    val canvas = canvas ?: return
    bar?.accept()
    ui.context = false
    val names = canvas.parts.map { it.name.lowercase() }.toSet()
    var number = canvas.parts.size + 1
    while (context.getString(R.string.sheet_new_name, number).lowercase() in names) number++
    val name = context.getString(R.string.sheet_new_name, number)
    val index = canvas.parts.size
    carryOut(canvas.part) {
        it.run(Uno("Insert", mapOf("Name" to UnoArg.text(name), "Index" to UnoArg.number(index + 1L))))
        it.showPart(index)
        ""
    }
}

/**
 * «Сумма»: of a selected range into the first empty cells under its columns, never over anything; otherwise into the
 * cursor cell (or past the end of a selected row) from the numbers that stand above it or before it, offered for a
 * check before it is written.
 */
internal fun SheetEditor.autoSum() {
    val canvas = canvas ?: return
    val bar = bar ?: return
    val part = canvas.part
    ui.context = false
    ui.fill = false
    if (bar.editing) bar.accept()
    val selected = sheet.selection
    val cursor = sheet.cursor
    val ranged = sheet.ranged
    carryOut(part) {
        when {
            ranged && selected.bottom > selected.top -> return@carryOut sumColumns(it, selected)
            ranged -> offerSumOfRow(it, selected)
            else -> offerSum(cursor.left, cursor.top)
        }
        null
    }
}

/** The sums of [selected], written under what it holds. */
private suspend fun SheetEditor.sumColumns(canvas: OfficeCanvasState, selected: Block): String? {
    val used = usedRows(canvas) ?: return null
    val left = selected.left
    val right = minOf(selected.right, left + MOST_SUMS - 1)
    var last = -1
    var row = -1
    // The reading moves the engine's selection: the grid stays as it is meanwhile.
    sheet.held = true
    try {
        val bottom = minOf(selected.bottom, used)
        val first = sheet.firstFilled(selected.top, bottom) { from, to -> Block(left, from, right, to) }
        if (first != null) {
            // The engine leaves out the empty rows around what is filled.
            last = first + sheet.textOf(Block(left, first, right, bottom)).split('\n').size - 1
            row = emptyRow(canvas, left..right, last + 1) ?: -1
        }
    } finally {
        sheet.held = false
        sheet.select(selected)
    }
    if (row < 0) {
        state.say(context.getString(if (last < 0) R.string.sheet_sum_nothing else R.string.sheet_sum_no_room))
        return null
    }
    // Not over itself when the empty row is inside the selection.
    val end = minOf(selected.bottom, row - 1)
    for (column in left..right) {
        sheet.goto(Cells.name(column, row))
        val range = Cells.name(column, selected.top) + ":" + Cells.name(column, end)
        canvas.run(Uno("EnterString", mapOf("StringName" to UnoArg.text("=SUM($range)"))))
    }
    sheet.select(Block(left, row, right, row))
    return if (left == right) context.getString(R.string.sheet_sum_written, Cells.name(left, row))
    else context.getString(R.string.sheet_sums_written, row + 1)
}

/** How far down the sheet is in use; null until its sizes are known. */
private fun SheetEditor.usedRows(canvas: OfficeCanvasState): Int? =
    sheet.measure()?.rows?.indexOfSize(canvas.size.height.toLong())

/** The first row from [from] in which [columns] hold nothing, not even a formula that shows nothing. */
private suspend fun SheetEditor.emptyRow(canvas: OfficeCanvasState, columns: IntRange, from: Int): Int? {
    for (row in from..minOf(Cells.LAST_ROW, from + LOOKED)) {
        // Not into a row that is not seen.
        if (sheet.geometry?.rows?.hidden(row) == true) continue
        if (sheet.textOf(Block(columns.first, row, columns.last, row)).isNotBlank()) continue
        if (columns.all { isEmpty(canvas, it, row) }) return row
    }
    return null
}

private suspend fun SheetEditor.isEmpty(canvas: OfficeCanvasState, column: Int, row: Int): Boolean {
    sheet.goto(Cells.name(column, row))
    return try {
        canvas.session.cell().formula.isEmpty()
    } catch (e: OfficeException) {
        Log.w("FolioEdit", "the cell cannot be read", e)
        false
    }
}

/** The sum of one selected row, offered in the first empty cell past what it holds. */
private suspend fun SheetEditor.offerSumOfRow(canvas: OfficeCanvasState, selected: Block) {
    val row = selected.top
    var last = -1
    var column = -1
    sheet.held = true
    try {
        if (sheet.textOf(Block(selected.left, row, selected.right, row)).isNotBlank()) {
            // The engine leaves out the empty cells around what is filled, so the last filled one is found by halving.
            var low = selected.left
            var high = selected.right
            while (low < high) {
                val middle = (low + high + 1) ushr 1
                if (sheet.textOf(Block(middle, row, selected.right, row)).isNotBlank()) low = middle else high = middle - 1
            }
            last = low
            column = (low + 1..minOf(Cells.LAST_COLUMN, low + LOOKED)).firstOrNull { isEmpty(canvas, it, row) } ?: -1
        }
    } finally {
        sheet.held = false
        sheet.select(selected)
    }
    if (column < 0) {
        state.say(context.getString(if (last < 0) R.string.sheet_sum_nothing else R.string.sheet_sum_no_room))
        return
    }
    val end = minOf(selected.right, column - 1)
    sheet.select(Block(column, row, column, row))
    startTyping("=SUM(${Block(selected.left, row, end, row).address})")
}

private suspend fun SheetEditor.offerSum(column: Int, row: Int) {
    // The numbers that end right beside the cursor cell. The text of an empty edge would be cut off.
    suspend fun numbers(from: Block): Int {
        if (numberOf(sheet.textOf(Block(from.right, from.bottom, from.right, from.bottom))) == null) return 0
        return sheet.textOf(from).split('\n', '\t').takeLastWhile { numberOf(it) != null }.size
    }
    var argument = ""
    sheet.held = true
    try {
        if (row > 0) {
            val above = Block(column, maxOf(0, row - LOOKED), column, row - 1)
            val count = numbers(above)
            if (count > 0) argument = Cells.name(column, row - count) + ":" + Cells.name(column, row - 1)
        }
        if (argument.isEmpty() && column > 0) {
            val before = Block(maxOf(0, column - LOOKED), row, column - 1, row)
            val count = numbers(before)
            if (count > 0) argument = Cells.name(column - count, row) + ":" + Cells.name(column - 1, row)
        }
    } finally {
        sheet.held = false
    }
    sheet.select(Block(column, row, column, row))
    startTyping("=SUM($argument)")
}

private const val MOST_SUMS = 50
private const val LOOKED = 200
