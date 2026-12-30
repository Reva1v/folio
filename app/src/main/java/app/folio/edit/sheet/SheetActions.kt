package app.folio.edit.sheet

import app.folio.R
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
    canvas.scope.launch(start = CoroutineStart.UNDISPATCHED) {
        canvas.run(Uno("Insert", mapOf("Name" to UnoArg.text(name), "Index" to UnoArg.number(index + 1L))))
        canvas.showPart(index)
    }
}

/**
 * «Сумма»: of a selected range into the cells under its columns, otherwise into the cursor cell from the numbers that
 * stand above it or before it, offered for a check before it is written.
 */
internal fun SheetEditor.autoSum() {
    val canvas = canvas ?: return
    val bar = bar ?: return
    ui.context = false
    ui.fill = false
    if (bar.editing) bar.accept()
    val selected = sheet.selection
    val cursor = sheet.cursor
    canvas.scope.launch(start = CoroutineStart.UNDISPATCHED) {
        if (sheet.ranged && selected.bottom > selected.top) {
            val row = (selected.bottom + 1).coerceAtMost(Cells.LAST_ROW)
            val columns = selected.left..minOf(selected.right, selected.left + MOST_SUMS - 1)
            for (column in columns) {
                sheet.goto(Cells.name(column, row))
                val range = Cells.name(column, selected.top) + ":" + Cells.name(column, selected.bottom)
                canvas.run(Uno("EnterString", mapOf("StringName" to UnoArg.text("=SUM($range)"))))
            }
            val result = Block(selected.left, row, columns.last, row)
            sheet.select(result)
            grouped(columns.count())
        } else if (sheet.ranged) {
            val column = (selected.right + 1).coerceAtMost(Cells.LAST_COLUMN)
            sheet.select(Block(column, selected.top, column, selected.top))
            startTyping("=SUM(${selected.address})")
        } else {
            val column = cursor.left
            val row = cursor.top
            suspend fun numbers(from: Block): Int {
                sheet.goto(from.address)
                val texts = sheet.selectedText()?.trimEnd('\n')?.split('\n', '\t') ?: return 0
                // Calc leaves empty cells at the end out of the text.
                val cells = (from.right - from.left + 1) * (from.bottom - from.top + 1)
                if (texts.size < cells) return 0
                return texts.takeLastWhile { it.any(Char::isDigit) }.size
            }
            var argument = ""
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
            sheet.goto(Cells.name(column, row))
            sheet.select(Block(column, row, column, row))
            startTyping("=SUM($argument)")
        }
    }
}

private const val MOST_SUMS = 50
private const val LOOKED = 200
