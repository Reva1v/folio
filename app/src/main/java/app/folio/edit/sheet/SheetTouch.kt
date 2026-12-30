package app.folio.edit.sheet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import app.folio.edit.DragHandler
import app.folio.edit.office.OfficeGestures
import app.folio.edit.office.objectDrag

/**
 * The touches of a spreadsheet, as in Excel: a tap selects a cell, a tap on the selected one starts to type, a held
 * finger stretches the selection, the handles and the heads do the rest. [ui] knows where the finger came down, in
 * pixels of the canvas; the places the canvas gives in twips are not used, frozen panes put them elsewhere.
 */
internal class SheetTouch(private val editor: SheetEditor) : OfficeGestures {
    private val canvas get() = editor.sheet.canvas
    private val sheet get() = editor.sheet
    private val ui get() = editor.ui

    /** The cell a held finger started from. */
    private var anchor = Block(0, 0, 0, 0)

    private fun inColumnHeads(at: Offset): Boolean {
        val heads = editor.heads
        return at.y < canvas.roomTop && at.y >= canvas.roomTop - heads.column && at.x >= canvas.roomLeft
    }

    private fun inRowHeads(at: Offset): Boolean {
        val heads = editor.heads
        return at.x < canvas.roomLeft && at.x >= canvas.roomLeft - heads.row && at.y >= canvas.roomTop
    }

    private fun inCells(at: Offset) = at.x >= canvas.roomLeft && at.y >= canvas.roomTop

    override fun tap(at: IntOffset, count: Int) {
        val down = ui.down
        if (sheet.geometry == null) return
        val wasMenu = ui.context
        ui.context = false
        when {
            inColumnHeads(down) -> editor.selectColumn(sheet.columnAt(down.x))
            inRowHeads(down) -> editor.selectRow(sheet.rowAt(down.y))
            !inCells(down) -> Unit
            else -> {
                val column = sheet.columnAt(down.x)
                val row = sheet.rowAt(down.y)
                val bar = editor.bar
                if (bar != null && bar.editing) {
                    if (editor.pick(Block(column, row, column, row))) return
                    bar.accept()
                } else if (!ui.fill && !sheet.ranged && sheet.cursor.has(column, row) && canvas.target == null && !wasMenu) {
                    editor.startTyping()
                    return
                }
                ui.fill = false
                sheet.tap(down)
            }
        }
    }

    override fun hold(at: IntOffset) {
        val down = ui.down
        ui.context = false
        if (sheet.geometry == null || !inCells(down)) return
        val column = sheet.columnAt(down.x)
        val row = sheet.rowAt(down.y)
        anchor = Block(column, row, column, row)
        val bar = editor.bar
        if (bar != null && bar.editing) {
            if (editor.pick(anchor)) return
            bar.accept()
        }
        // A held finger on the selection keeps it, for the menu.
        if (!sheet.selection.has(column, row)) {
            ui.fill = false
            sheet.tap(down)
        } else {
            anchor = sheet.selection
        }
    }

    override fun holdMove(at: Offset) {
        if (sheet.geometry == null) return
        sheet.held = true
        stretch(at)
        canvas.scrollAtEdge(at) { stretch(at) }
    }

    private fun stretch(at: Offset) {
        val column = sheet.columnAt(at.x.coerceAtLeast(canvas.roomLeft))
        val row = sheet.rowAt(at.y.coerceAtLeast(canvas.roomTop))
        val block = Block.of(
            minOf(anchor.left, column), minOf(anchor.top, row), maxOf(anchor.right, column), maxOf(anchor.bottom, row),
        )
        if (block == sheet.selection) return
        val bar = editor.bar
        if (bar != null && bar.editing) editor.pick(block) else sheet.select(block)
    }

    override fun holdEnd() {
        canvas.stopEdge()
        if (sheet.held) {
            sheet.held = false
            // What the engine said meanwhile was not listened to.
            if (editor.bar?.editing != true) sheet.send(sheet.selection)
        }
        if (inCells(ui.down) && editor.bar?.editing != true && canvas.target == null && sheet.geometry != null) {
            ui.context = true
        }
    }

    override fun drag(start: Offset): DragHandler? {
        if (sheet.geometry == null) return null
        if (canvas.target != null) return objectDrag(canvas, start)
        if (inColumnHeads(start)) return resize(start)
        if (editor.bar?.editing == true || ui.format) return null
        val grid = sheet.measure() ?: return null
        val selected = sheet.selection
        val end = editor.layer.endCorner(canvas, grid, selected)
        val near = GRAB * canvas.density.density
        if (near(start, end, near)) return if (ui.fill) Fill(selected) else Stretch(Block(selected.left, selected.top, selected.left, selected.top))
        if (sheet.ranged && !ui.fill && near(start, editor.layer.startCorner(canvas, grid, selected), near)) {
            return Stretch(Block(selected.right, selected.bottom, selected.right, selected.bottom))
        }
        return null
    }

    private fun near(a: Offset, b: Offset, within: Float) = (a - b).getDistance() <= within

    /** The column whose right edge is under [start], to change its width. */
    private fun resize(start: Offset): DragHandler? {
        val grid = sheet.measure() ?: return null
        val within = EDGE * canvas.density.density
        val here = sheet.columnAt(start.x)
        for (column in intArrayOf(here, grid.columns.next(here, -1))) {
            val begin = sheet.screenX(column)
            val edge = begin + ((grid.columns.end(column) - grid.columns.begin(column)) * canvas.zoom).toFloat()
            if (kotlin.math.abs(edge - start.x) <= within) return Width(column, begin, edge, start.x)
        }
        return null
    }

    private inner class Width(val column: Int, val begin: Float, val edge: Float, val from: Float) : DragHandler {
        private var moved = false

        override fun move(at: Offset) {
            moved = true
            ui.context = false
            ui.resized = column
            ui.resizeEdge = maxOf(begin + LEAST_WIDTH * canvas.density.density, edge + at.x - from)
        }

        override fun end() {
            val to = ui.resizeEdge
            ui.resized = null
            if (moved) editor.resizeColumn(column, (to - begin) / canvas.zoom)
        }

        override fun cancel() {
            ui.resized = null
        }
    }

    /** A handle of the selection, the opposite corner of which stays at [fixed]. */
    private inner class Stretch(val fixed: Block) : DragHandler {
        private val before = sheet.selection
        private var moved = false

        override fun move(at: Offset) {
            moved = true
            sheet.held = true
            ui.context = false
            apply(at)
            canvas.scrollAtEdge(at) { apply(at) }
        }

        private fun apply(at: Offset) {
            val column = sheet.columnAt(at.x.coerceAtLeast(canvas.roomLeft))
            val row = sheet.rowAt(at.y.coerceAtLeast(canvas.roomTop))
            val block = Block.of(fixed.left, fixed.top, column, row)
            if (block != sheet.selection) sheet.select(block)
        }

        override fun end() {
            canvas.stopEdge()
            sheet.held = false
            if (moved) {
                sheet.send(sheet.selection)
                ui.context = true
            }
        }

        override fun cancel() {
            canvas.stopEdge()
            sheet.held = false
            if (moved) sheet.select(before)
        }
    }

    /** The fill handle: down or to the right of the selection, whichever the finger went further. */
    private inner class Fill(val source: Block) : DragHandler {
        private var moved = false

        override fun move(at: Offset) {
            moved = true
            ui.context = false
            apply(at)
            canvas.scrollAtEdge(at) { apply(at) }
        }

        private fun apply(at: Offset) {
            val column = sheet.columnAt(at.x.coerceAtLeast(canvas.roomLeft))
            val row = sheet.rowAt(at.y.coerceAtLeast(canvas.roomTop))
            val down = row - source.bottom
            val right = column - source.right
            ui.fillTo = when {
                down > 0 && down >= right -> Block(source.left, source.top, source.right, row)
                right > 0 -> Block(source.left, source.top, column, source.bottom)
                else -> null
            }
        }

        override fun end() {
            canvas.stopEdge()
            val to = ui.fillTo
            ui.fillTo = null
            if (moved && to != null) editor.fill(source, to)
        }

        override fun cancel() {
            canvas.stopEdge()
            ui.fillTo = null
        }
    }

    private companion object {
        /** How near a finger must come to a handle, and to the edge of a column head, in dp. */
        const val GRAB = 24f
        const val EDGE = 12f
        const val LEAST_WIDTH = 12f
    }
}
