package app.folio.edit.sheet

import app.folio.R
import app.folio.edit.office.OfficeCanvasState
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg

// Rows and columns, sorting and filtering, merging and the sheets themselves. All of it is what the engine does with
// its own commands on what is selected.

/** Closes what is open and does [action] whole: see [SheetEditor.carryOut] for what it returns. */
private fun SheetEditor.act(action: suspend (OfficeCanvasState) -> String?) {
    val canvas = canvas ?: return
    // The sheet the menu was opened on, before the input that ends here turns back to its own.
    val part = canvas.part
    bar?.accept()
    ui.menu = null
    ui.renaming = false
    ui.context = false
    ui.fill = false
    carryOut(part, action)
}

private fun SheetEditor.words(text: Int, vararg values: Any): String = context.getString(text, *values)

/** What needs no «Отменить»: nothing was changed. */
private fun SheetEditor.say(text: Int, vararg values: Any) = state.say(context.getString(text, *values))

// Rows and columns

internal fun SheetEditor.insertRows(after: Boolean) {
    val block = sheet.selection
    val frozen = sheet.frozenRowCount
    act { canvas ->
        sheet.goto(block.address)
        canvas.run(Uno(if (after) "InsertRowsAfter" else "InsertRowsBefore"))
        if ((if (after) block.bottom + 1 else block.top) < frozen) {
            sheet.refreeze(sheet.frozenColumnCount, frozen + block.bottom - block.top + 1)
        }
        sheet.reload()
        ""
    }
}

internal fun SheetEditor.insertColumns(after: Boolean) {
    val block = sheet.selection
    val frozen = sheet.frozenColumnCount
    act { canvas ->
        sheet.goto(block.address)
        canvas.run(Uno(if (after) "InsertColumnsAfter" else "InsertColumnsBefore"))
        if ((if (after) block.right + 1 else block.left) < frozen) {
            sheet.refreeze(frozen + block.right - block.left + 1, sheet.frozenRowCount)
        }
        sheet.reload()
        ""
    }
}

internal fun SheetEditor.deleteRows() {
    val block = sheet.selection
    val frozen = sheet.frozenRowCount
    act { canvas ->
        sheet.goto(block.address)
        canvas.run(Uno("DeleteRows"))
        if (block.top < frozen) sheet.refreeze(sheet.frozenColumnCount, frozen - (minOf(block.bottom + 1, frozen) - block.top))
        sheet.reload()
        val count = block.bottom - block.top + 1
        if (count == 1) words(R.string.sheet_row_deleted) else words(R.string.sheet_rows_deleted, count)
    }
}

internal fun SheetEditor.deleteColumns() {
    val block = sheet.selection
    val frozen = sheet.frozenColumnCount
    act { canvas ->
        sheet.goto(block.address)
        canvas.run(Uno("DeleteColumns"))
        if (block.left < frozen) sheet.refreeze(frozen - (minOf(block.right + 1, frozen) - block.left), sheet.frozenRowCount)
        sheet.reload()
        val count = block.right - block.left + 1
        if (count == 1) words(R.string.sheet_column_deleted) else words(R.string.sheet_columns_deleted, count)
    }
}

internal fun SheetEditor.hideRows() {
    val block = sheet.selection
    act { canvas ->
        sheet.goto(block.address)
        canvas.run(Uno("HideRow"))
        sheet.reload()
        if (block.top == block.bottom) words(R.string.sheet_row_hidden)
        else words(R.string.sheet_rows_hidden, block.bottom - block.top + 1)
    }
}

internal fun SheetEditor.hideColumns() {
    val block = sheet.selection
    act { canvas ->
        sheet.goto(block.address)
        canvas.run(Uno("HideColumn"))
        sheet.reload()
        words(R.string.sheet_column_hidden)
    }
}

internal fun SheetEditor.showAll() {
    val back = sheet.selection
    act { canvas ->
        sheet.goto(Block(0, 0, Cells.LAST_COLUMN, Cells.LAST_ROW).address)
        canvas.run(Uno("ShowRow"))
        canvas.run(Uno("ShowColumn"))
        sheet.select(back)
        sheet.reload()
        ""
    }
}

// Sorting and filtering

/** The engine finds the table around the one cell and keeps its head. */
internal fun SheetEditor.sort(ascending: Boolean) {
    val back = sheet.selection
    val wholeColumn = back.top == 0 && back.bottom == Cells.LAST_ROW
    val row = if (wholeColumn) 0 else sheet.cursor.top
    act { canvas ->
        sheet.goto(Cells.name(back.left, row))
        canvas.run(Uno(if (ascending) "SortAscending" else "SortDescending"))
        sheet.select(back)
        sheet.reload()
        words(R.string.sheet_sorted, Cells.column(back.left))
    }
}

/** What a cell shows, as a number: «2 000,00 ₽», «45%». */
internal fun numberOf(text: String): Double? {
    var digits = false
    val plain = StringBuilder()
    for (c in text) {
        when {
            c.isDigit() -> {
                digits = true
                plain.append(c)
            }
            c == ',' || c == '.' -> plain.append('.')
            c == '-' || c == '−' -> plain.append('-')
            c == ':' || c == '/' -> return null
        }
    }
    return if (digits) plain.toString().toDoubleOrNull() else null
}

/**
 * Hides the rows under the head of the column whose cells do not fit: [keep] is made of all the values first. Rows are
 * hidden a run at a time, so a column that is all holes is refused.
 */
private fun SheetEditor.filter(keep: (values: List<String>) -> (String) -> Boolean) {
    val back = sheet.selection
    act { canvas ->
        val column = back.left
        val used = sheet.geometry?.rows?.indexOfSize(canvas.size.height.toLong()) ?: return@act null
        val last = used.coerceAtMost(FILTER_MOST - 1)
        sheet.held = true
        // The head is the first filled cell of the column; the table ends where its first columns end.
        val head: Int?
        var lines = emptyList<String>()
        var end = -1
        try {
            head = sheet.firstFilled(0, last) { from, to -> Block(column, from, column, to) }
            if (head != null) {
                lines = sheet.textOf(Block(column, head, column, last)).split('\n')
                val wide = maxOf(column, TABLE_COLUMNS)
                val table = sheet.textOf(Block(0, head, wide, last))
                val top = sheet.firstFilled(head, last) { from, to -> Block(0, from, wide, to) } ?: head
                end = maxOf(top + table.split('\n').size - 1, head + lines.size - 1).coerceAtMost(last)
            }
        } finally {
            sheet.held = false
            sheet.select(back)
        }
        if (head == null) {
            say(R.string.sheet_nothing_hidden)
            return@act null
        }
        val fits = keep(lines.drop(1))
        val runs = ArrayList<IntRange>()
        var from = -1
        for (row in head + 1..end + 1) {
            val out = row <= end && !fits(lines.getOrElse(row - head) { "" }) && sheet.geometry?.rows?.hidden(row) == false
            if (out && from < 0) from = row
            if (!out && from >= 0) {
                runs.add(from until row)
                from = -1
            }
        }
        if (runs.isEmpty() || runs.size > RUNS_MOST) {
            say(if (runs.isEmpty()) R.string.sheet_nothing_hidden else R.string.sheet_too_scattered)
            return@act null
        }
        for (run in runs) {
            sheet.goto(Block(0, run.first, 0, run.last).address)
            canvas.run(Uno("HideRow"))
        }
        sheet.select(back)
        sheet.reload()
        words(R.string.sheet_rows_hidden, runs.sumOf { it.count() })
    }
}

internal fun SheetEditor.filterFilled() = filter { { it.isNotBlank() } }

/** Above [least]; above the average of the column when it is null. */
internal fun SheetEditor.filterAbove(least: Double?) = filter { values ->
    val bound = least ?: values.mapNotNull(::numberOf).average()
    val above: (String) -> Boolean = { text -> numberOf(text).let { it != null && it > bound } }
    above
}

// Cells

internal fun SheetEditor.clearCells() {
    val block = sheet.selection
    act { canvas ->
        sheet.goto(block.address)
        canvas.run(Uno("ClearContents"))
        words(R.string.sheet_cleared)
    }
}

/** Merges the selection, asking first when values would be lost; a merged cell is taken apart. */
internal fun SheetEditor.toggleMerge() {
    val block = sheet.selection
    if (block.single) return
    if (!sheet.ranged) {
        act { canvas ->
            sheet.goto(block.address)
            canvas.run(Uno("ToggleMergeCells"))
            sheet.select(Block(block.left, block.top, block.left, block.top))
            sheet.reload()
            ""
        }
        return
    }
    if ((block.right - block.left + 1L) * (block.bottom - block.top + 1) > MERGE_MOST) return
    act { _ ->
        sheet.goto(block.address)
        val filled = sheet.selectedText()?.split('\n', '\t')?.count { it.isNotBlank() } ?: return@act null
        // The merge waits for its turn behind this question to the engine.
        if (filled > 1) ui.merge = block else merge(block)
        null
    }
}

/** «Объединить» of the question. The engine would ask in a dialog that is closed: the other values go first. */
internal fun SheetEditor.merge(block: Block) {
    ui.merge = null
    act { canvas ->
        suspend fun clear(part: Block) {
            if (sheet.textOf(part).isNotBlank()) canvas.run(Uno("ClearContents"))
        }
        sheet.held = true
        try {
            // The first value is the one that stays; the engine moves it to the corner of the merged cell.
            val row = sheet.firstFilled(block.top, block.bottom) { from, to -> Block(block.left, from, block.right, to) }
            if (row != null) {
                val column = sheet.firstFilled(block.left, block.right) { from, to -> Block(from, row, to, row) } ?: block.left
                if (column < block.right) clear(Block(column + 1, row, block.right, row))
                if (row < block.bottom) clear(Block(block.left, row + 1, block.right, block.bottom))
            }
        } finally {
            sheet.held = false
        }
        sheet.goto(block.address)
        canvas.run(Uno("MergeCells"))
        sheet.select(Block(block.left, block.top, block.left, block.top))
        sheet.reload()
        words(R.string.sheet_merged)
    }
}

// Sheets. Their index counts from 1 in the engine's commands.

/** After sheets were added, removed or moved the same number may stand for another sheet. */
private suspend fun SheetEditor.turn(canvas: OfficeCanvasState, index: Int) {
    canvas.showPart(index)
    canvas.tiles.dirty(-1, null)
    sheet.turned()
    bar?.onPart(index)
    bar?.refresh()
}

internal fun SheetEditor.renameSheet(name: String) {
    val canvas = canvas ?: return
    val part = canvas.part
    val wanted = name.trim()
    if (wanted == canvas.parts.getOrNull(part)?.name) {
        ui.menu = null
        ui.renaming = false
        return
    }
    val taken = canvas.parts.any { it.name.equals(wanted, ignoreCase = true) }
    if (wanted.isEmpty() || wanted.length > NAME_MOST || taken || wanted.any { it in FORBIDDEN }) {
        say(R.string.sheet_bad_name)
        return
    }
    act {
        it.run(Uno("Name", mapOf("Name" to UnoArg.text(wanted), "Index" to UnoArg.number(part + 1L))))
        ""
    }
}

internal fun SheetEditor.duplicateSheet() = act { canvas ->
    val part = canvas.part
    canvas.run(Uno("DuplicateSheet"))
    turn(canvas, part + 1)
    ""
}

internal fun SheetEditor.moveSheet(step: Int) {
    val canvas = canvas ?: return
    val part = canvas.part
    val to = part + step
    if (to !in canvas.parts.indices) {
        ui.menu = null
        return
    }
    act {
        // Before which sheet, as they stand now.
        val before = if (step < 0) part else part + 3
        val args = mapOf(
            "Copy" to UnoArg.flag(false), "UseCurrentDocument" to UnoArg.flag(true), "Index" to UnoArg.number(before.toLong()),
        )
        it.run(Uno("Move", args))
        turn(it, to)
        ""
    }
}

/** The visible sheet to show when [part] goes: the one before it, else after it. */
private fun OfficeCanvasState.beside(part: Int): Int? =
    (part - 1 downTo 0).firstOrNull { parts[it].visible } ?: (part + 1 until parts.size).firstOrNull { parts[it].visible }

internal fun SheetEditor.hideSheet() {
    val canvas = canvas ?: return
    val part = canvas.part
    val next = canvas.beside(part)
    if (next == null) {
        ui.menu = null
        say(R.string.sheet_only_one)
        return
    }
    val name = canvas.parts[part].name
    act {
        it.run(Uno("Hide"))
        turn(it, next)
        words(R.string.sheet_was_hidden, name)
    }
}

internal fun SheetEditor.deleteSheet() {
    val canvas = canvas ?: return
    val part = canvas.part
    val next = canvas.beside(part)
    if (next == null) {
        ui.menu = null
        say(R.string.sheet_only_one)
        return
    }
    val name = canvas.parts[part].name
    act {
        it.run(Uno("Remove", mapOf("Index" to UnoArg.number(part + 1L))))
        turn(it, if (next > part) next - 1 else next)
        words(R.string.sheet_deleted, name)
    }
}

internal fun SheetEditor.showSheet(index: Int) {
    val name = canvas?.parts?.getOrNull(index)?.name ?: return
    act {
        it.run(Uno("Show", mapOf("aTableName" to UnoArg.text(name))))
        turn(it, index)
        ""
    }
}

private const val FILTER_MOST = 100_000
private const val RUNS_MOST = 300
private const val MERGE_MOST = 20_000L
/** How many columns from the first are looked at for where a table ends. */
private const val TABLE_COLUMNS = 25
private const val NAME_MOST = 31
private const val FORBIDDEN = "[]:*?/\\"
