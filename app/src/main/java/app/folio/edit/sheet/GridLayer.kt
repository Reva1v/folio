package app.folio.edit.sheet

import android.content.Context
import android.graphics.Typeface
import android.text.TextPaint
import android.util.SparseArray
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.edit.office.OfficeCanvasState
import app.folio.edit.office.Viewed
import app.folio.edit.office.officeNight
import app.folio.edit.office.paperColour
import app.folio.ui.EditTokens

/** How wide the heads are, in pixels. */
internal class HeadSizes(val row: Float, val column: Float)

/**
 * Everything the grid draws over the engine's picture, in the same pass as the picture itself, so that heads, frozen
 * panes and outlines never lag behind the cells. Allocates nothing for a frame.
 */
internal class GridLayer(context: Context, density: Density, private val sheet: Sheet, private val ui: GridUi) {
    private val dp = density.density
    private val regular: Typeface
    private val bold: Typeface
    private val head: TextPaint
    private val headBold: TextPaint
    private val cell: TextPaint
    private val pane = Viewed()
    private val names = SparseArray<String>()
    private val digits = CharArray(8)
    private var stripes: Brush? = null
    private var stripesColour = Color.Unspecified

    /** Set each pass of composition. */
    var night = false
    var ground = Color.White
    var fillIcon: Painter? = null

    init {
        val font = runCatching { context.resources.getFont(R.font.onest) }.getOrNull() ?: Typeface.DEFAULT
        regular = Typeface.create(font, 500, false)
        bold = Typeface.create(font, 700, false)
        fun paint(size: Float, face: Typeface) = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply {
            textSize = size * density.density * density.fontScale.coerceAtMost(MOST_FONT)
            typeface = face
            fontFeatureSettings = "tnum"
        }
        head = paint(12f, regular)
        headBold = paint(12f, bold)
        cell = paint(14f, regular)
    }

    private val colours get() = if (night) EditTokens.gridNight else EditTokens.gridDay

    /** The heads of a sheet with [rows] rows. */
    fun sizes(rows: Int): HeadSizes {
        val number = head.measureText("0") * maxOf(rows, 1).toString().length
        return HeadSizes(maxOf(36 * dp, number + 14 * dp), 30 * dp)
    }

    fun DrawScope.draw(canvas: OfficeCanvasState, bar: FormulaBar?, heads: HeadSizes) {
        sheet.measured
        val grid = sheet.measure() ?: return
        val zoom = canvas.zoom
        if (zoom <= 0f) return
        val frozen = sheet.frozen()
        if (frozen.x > 0 || frozen.y > 0) frozenPanes(canvas, frozen)
        val editing = bar != null && bar.editing
        if (editing) references(canvas, bar, grid, frozen) else selection(canvas, grid, frozen)
        if (editing && canvas.part == bar.formulaPart) editedCell(canvas, bar, grid, frozen)
        ui.fillTo?.let { fill(canvas, grid, it, frozen) }
        heads(canvas, grid, heads, frozen, editing)
        if (!editing && !ui.format && canvas.target == null) handles(canvas, grid, frozen)
        if (ui.resized != null) {
            drawLine(
                colours.outline, Offset(ui.resizeEdge, canvas.roomTop - heads.column),
                Offset(ui.resizeEdge, size.height - canvas.roomBottom), 2 * dp,
            )
        }
    }

    /**
     * Calls [draw] for each quarter the frozen panes cut the free room into, with the offset the document has there and
     * clipped to it. Without frozen panes there is one.
     */
    private inline fun DrawScope.panes(canvas: OfficeCanvasState, frozen: Offset, draw: DrawScope.(Float, Float) -> Unit) {
        val left = canvas.roomLeft
        val top = canvas.roomTop
        val right = size.width - canvas.roomRight
        val offset = canvas.offset
        for (kept in 0..3) {
            val keptX = kept and 1 != 0
            val keptY = kept and 2 != 0
            if (keptX && frozen.x <= 0 || keptY && frozen.y <= 0) continue
            val fromX = if (keptX) left else left + frozen.x
            val toX = if (keptX) left + frozen.x else right
            val fromY = if (keptY) top else top + frozen.y
            val toY = if (keptY) top + frozen.y else size.height
            if (toX <= fromX || toY <= fromY) continue
            clipRect(fromX, fromY, toX, toY) { draw(if (keptX) -left else offset.x, if (keptY) -top else offset.y) }
        }
    }

    private fun DrawScope.frozenPanes(canvas: OfficeCanvasState, frozen: Offset) {
        val view = canvas.view
        val paper = paperColour(night)
        val filter = if (night) officeNight else null
        pane.zoom = view.zoom
        pane.level = view.level
        pane.part = view.part
        pane.width = view.width
        pane.height = view.height
        pane.left = view.left
        pane.top = view.top
        pane.right = view.right
        pane.bottom = view.bottom
        val left = canvas.roomLeft
        val top = canvas.roomTop
        for (kept in 1..3) {
            val keptX = kept and 1 != 0
            val keptY = kept and 2 != 0
            if (keptX && frozen.x <= 0 || keptY && frozen.y <= 0) continue
            pane.x = if (keptX) -left else view.x
            pane.y = if (keptY) -top else view.y
            val fromX = if (keptX) left else left + frozen.x
            val toX = if (keptX) left + frozen.x else size.width - canvas.roomRight
            val fromY = if (keptY) top else top + frozen.y
            val toY = if (keptY) top + frozen.y else size.height
            if (toX <= fromX || toY <= fromY) continue
            drawRect(paper, Offset(fromX, fromY), Size(toX - fromX, toY - fromY))
            clipRect(fromX, fromY, toX, toY) { canvas.tiles.draw(this, pane, fromX, fromY, toX, toY, filter) }
        }
        val line = colours.line
        if (frozen.x > 0) drawLine(line, Offset(left + frozen.x, top), Offset(left + frozen.x, size.height), 2 * dp)
        if (frozen.y > 0) drawLine(line, Offset(left, top + frozen.y), Offset(size.width, top + frozen.y), 2 * dp)
    }

    private fun DrawScope.block(
        colour: Color, grid: SheetGeometry, block: Block, zoom: Float, offsetX: Float, offsetY: Float,
        style: androidx.compose.ui.graphics.drawscope.DrawStyle = androidx.compose.ui.graphics.drawscope.Fill,
        blend: BlendMode = BlendMode.SrcOver, round: Float = 0f,
    ) {
        val left = (grid.columns.begin(block.left) * zoom - offsetX).toFloat()
        val top = (grid.rows.begin(block.top) * zoom - offsetY).toFloat()
        val width = (grid.columns.end(block.right) * zoom - offsetX).toFloat() - left
        val height = (grid.rows.end(block.bottom) * zoom - offsetY).toFloat() - top
        if (width <= 0 || height <= 0) return
        drawRoundRect(colour, Offset(left, top), Size(width, height), CornerRadius(round), style, blendMode = blend)
    }

    /** The selected cells: a wash that keeps the letters readable, the cursor cell of a range left white. */
    private fun DrawScope.selection(canvas: OfficeCanvasState, grid: SheetGeometry, frozen: Offset) {
        if (canvas.target != null) return
        val zoom = canvas.zoom
        val wash = colours.selected
        val blend = if (night) BlendMode.Screen else BlendMode.Multiply
        val selected = sheet.selection
        val cursor = sheet.cursor
        val ranged = sheet.ranged
        val outline = Stroke(2.5f * dp)
        panes(canvas, frozen) { x, y ->
            if (!ranged) {
                block(wash, grid, selected, zoom, x, y, blend = blend)
            } else {
                // Around the cursor cell: above, below, before and after it, within the selection.
                if (cursor.top > selected.top) {
                    block(wash, grid, Block(selected.left, selected.top, selected.right, cursor.top - 1), zoom, x, y, blend = blend)
                }
                if (cursor.bottom < selected.bottom) {
                    block(wash, grid, Block(selected.left, cursor.bottom + 1, selected.right, selected.bottom), zoom, x, y, blend = blend)
                }
                if (cursor.left > selected.left) {
                    block(wash, grid, Block(selected.left, cursor.top, cursor.left - 1, cursor.bottom), zoom, x, y, blend = blend)
                }
                if (cursor.right < selected.right) {
                    block(wash, grid, Block(cursor.right + 1, cursor.top, selected.right, cursor.bottom), zoom, x, y, blend = blend)
                }
            }
            block(colours.outline, grid, selected, zoom, x, y, outline)
        }
    }

    /** The references of the typed formula, each in its colour. */
    private fun DrawScope.references(canvas: OfficeCanvasState, bar: FormulaBar, grid: SheetGeometry, frozen: Offset) {
        val name = canvas.parts.getOrNull(canvas.part)?.name
        val refs = bar.ranges
        val zoom = canvas.zoom
        val outline = Stroke(2.5f * dp)
        panes(canvas, frozen) { x, y ->
            for (i in refs.indices) {
                val ref = refs[i]
                val here = if (ref.sheet == null) canvas.part == bar.formulaPart else ref.sheet.equals(name, ignoreCase = true)
                if (!here) continue
                val block = Block(ref.columns.first - 1, ref.rows.first - 1, ref.columns.last - 1, ref.rows.last - 1)
                val colour = EditTokens.ranges[i % EditTokens.ranges.size]
                block(colour.copy(alpha = .16f), grid, block, zoom, x, y, round = 5 * dp)
                block(colour, grid, block, zoom, x, y, outline, round = 5 * dp)
            }
        }
    }

    /** What is being typed stands in its cell, over the neighbours when it is longer. */
    private fun DrawScope.editedCell(canvas: OfficeCanvasState, bar: FormulaBar, grid: SheetGeometry, frozen: Offset) {
        val at = Cells.parse(bar.label) ?: return
        val block = if (sheet.cursor.has(at.first, at.second)) sheet.cursor else Block(at.first, at.second, at.first, at.second)
        val zoom = canvas.zoom
        val text = bar.input.text.toString().replace('\n', ' ')
        cell.color = colours.ink.toArgb()
        val wide = cell.measureText(text) + 12 * dp
        val ground = if (night) EditTokens.cellEditingNight else EditTokens.cellEditing
        panes(canvas, frozen) { x, y ->
            val left = (grid.columns.begin(block.left) * zoom - x).toFloat()
            val top = (grid.rows.begin(block.top) * zoom - y).toFloat()
            val own = (grid.columns.end(block.right) * zoom - x).toFloat() - left
            val width = maxOf(own, minOf(wide, size.width - canvas.roomRight - left))
            val height = (grid.rows.end(block.bottom) * zoom - y).toFloat() - top
            drawRect(ground, Offset(left, top), Size(width, height))
            drawRect(EditTokens.handle, Offset(left, top), Size(width, height), style = Stroke(2 * dp))
            clipRect(left, top, left + width, top + height) {
                // The end of a long input is what is being typed.
                val start = left + minOf(6 * dp, width - wide + 6 * dp)
                drawIntoCanvas {
                    it.nativeCanvas.drawText(text, start, top + height / 2 - (cell.ascent() + cell.descent()) / 2, cell)
                }
            }
        }
    }

    private fun DrawScope.fill(canvas: OfficeCanvasState, grid: SheetGeometry, to: Block, frozen: Offset) {
        val zoom = canvas.zoom
        val wash = colours.selected
        if (stripes == null || stripesColour != wash) {
            stripesColour = wash
            stripes = Brush.linearGradient(
                0f to wash, .5f to wash, .5f to Color.Transparent, 1f to Color.Transparent,
                start = Offset.Zero, end = Offset(9 * dp, 9 * dp), tileMode = TileMode.Repeated,
            )
        }
        val source = sheet.selection
        val brush = stripes ?: return
        val blend = if (night) BlendMode.Screen else BlendMode.Multiply
        val added = if (to.bottom > source.bottom) Block(to.left, source.bottom + 1, to.right, to.bottom)
        else if (to.right > source.right) Block(source.right + 1, to.top, to.right, to.bottom)
        else return
        panes(canvas, frozen) { x, y ->
            val left = (grid.columns.begin(added.left) * zoom - x).toFloat()
            val top = (grid.rows.begin(added.top) * zoom - y).toFloat()
            val width = (grid.columns.end(added.right) * zoom - x).toFloat() - left
            val height = (grid.rows.end(added.bottom) * zoom - y).toFloat() - top
            drawRect(brush, Offset(left, top), Size(width, height), blendMode = blend)
            block(colours.outline, grid, to, zoom, x, y, Stroke(2 * dp))
        }
    }

    private fun DrawScope.heads(
        canvas: OfficeCanvasState, grid: SheetGeometry, sizes: HeadSizes, frozen: Offset, editing: Boolean,
    ) {
        val left = canvas.roomLeft
        val top = canvas.roomTop
        val zoom = canvas.zoom
        val offset = canvas.offset
        val selected = sheet.selection
        val paint = colours
        val line = paint.line
        head.color = paint.ink.toArgb()
        headBold.color = paint.ink.toArgb()
        val columnTop = top - sizes.column
        val rowLeft = left - sizes.row
        // Above the heads the cells that scrolled away are hidden, as under any bar.
        drawRect(ground, Offset.Zero, Size(size.width, columnTop))
        if (rowLeft > 0) drawRect(ground, Offset.Zero, Size(rowLeft, size.height))

        // Columns: the frozen ones at their places, then those that scrolled into view.
        drawRect(paint.head, Offset(left, columnTop), Size(size.width - left, sizes.column))
        val kept = if (frozen.x > 0) sheet.keptColumns() else 0
        for (pass in 0..1) {
            val scrolled = pass == 1
            if (!scrolled && kept == 0) continue
            var column = if (scrolled) grid.columns.at((left + frozen.x + offset.x) / zoom.toDouble()) else 0
            val offsetX = if (scrolled) offset.x else -left
            val from = if (scrolled) left + frozen.x else left
            val to = if (scrolled) size.width else left + frozen.x
            clipRect(from, columnTop, to, top) {
                while (column < grid.columns.count) {
                    if (!scrolled && column >= kept) break
                    if (!grid.columns.hidden(column)) {
                        val x = (grid.columns.begin(column) * zoom - offsetX).toFloat()
                        if (x >= to) break
                        val end = (grid.columns.end(column) * zoom - offsetX).toFloat()
                        val active = !editing && column in selected.left..selected.right
                        if (active) drawRect(paint.selected, Offset(x, columnTop), Size(end - x, sizes.column))
                        val text = if (active) headBold else head
                        val name = names[column] ?: Cells.column(column).also { names.put(column, it) }
                        val wide = text.measureText(name)
                        if (wide < end - x) {
                            drawIntoCanvas {
                                it.nativeCanvas.drawText(
                                    name, (x + end - wide) / 2, columnTop + sizes.column / 2 - (text.ascent() + text.descent()) / 2, text,
                                )
                            }
                        }
                        drawLine(line, Offset(end, columnTop), Offset(end, top), dp)
                        if (grid.columns.gapBefore(column)) drawRect(paint.outline, Offset(x, columnTop), Size(3 * dp, sizes.column))
                    }
                    column++
                    // A hidden run is passed in one step.
                    if (column < grid.columns.count && grid.columns.hidden(column)) column = grid.columns.next(column - 1, 1)
                        .let { if (it < column) grid.columns.count else it }
                }
            }
        }

        // Rows, the same way.
        drawRect(paint.head, Offset(rowLeft, top), Size(sizes.row, size.height - top))
        val keptRows = if (frozen.y > 0) sheet.keptRows() else 0
        for (pass in 0..1) {
            val scrolled = pass == 1
            if (!scrolled && keptRows == 0) continue
            var row = if (scrolled) grid.rows.at((top + frozen.y + offset.y) / zoom.toDouble()) else 0
            val offsetY = if (scrolled) offset.y else -top
            val from = if (scrolled) top + frozen.y else top
            val to = if (scrolled) size.height else top + frozen.y
            clipRect(rowLeft, from, left, to) {
                while (row < grid.rows.count) {
                    if (!scrolled && row >= keptRows) break
                    if (!grid.rows.hidden(row)) {
                        val y = (grid.rows.begin(row) * zoom - offsetY).toFloat()
                        if (y >= to) break
                        val end = (grid.rows.end(row) * zoom - offsetY).toFloat()
                        val active = !editing && row in selected.top..selected.bottom
                        if (active) drawRect(paint.selected, Offset(rowLeft, y), Size(sizes.row, end - y))
                        val text = if (active) headBold else head
                        if (end - y > text.textSize * .8f) number(row + 1, rowLeft + sizes.row / 2, (y + end) / 2, text)
                        drawLine(line, Offset(rowLeft, end), Offset(left, end), dp)
                        if (grid.rows.gapBefore(row)) drawRect(paint.outline, Offset(rowLeft, y), Size(sizes.row, 3 * dp))
                    }
                    row++
                    if (row < grid.rows.count && grid.rows.hidden(row)) row = grid.rows.next(row - 1, 1)
                        .let { if (it < row) grid.rows.count else it }
                }
            }
        }

        // The corner and the edges between heads and cells.
        drawRect(paint.head, Offset(rowLeft, columnTop), Size(sizes.row, sizes.column))
        drawLine(line, Offset(rowLeft, top), Offset(size.width, top), dp)
        drawLine(line, Offset(left, columnTop), Offset(left, size.height), dp)
    }

    /** [value] centred at [x], [y] without making a string of it. */
    private fun DrawScope.number(value: Int, x: Float, y: Float, paint: TextPaint) {
        var rest = value
        var start = digits.size
        do {
            digits[--start] = '0' + rest % 10
            rest /= 10
        } while (rest > 0 && start > 0)
        val count = digits.size - start
        val wide = paint.measureText(digits, start, count)
        drawIntoCanvas {
            it.nativeCanvas.drawText(digits, start, count, x - wide / 2, y - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    /** The round handles of the selection, or the square that fills. */
    private fun DrawScope.handles(canvas: OfficeCanvasState, grid: SheetGeometry, frozen: Offset) {
        val selected = sheet.selection
        if (sheet.ranged && !ui.fill) {
            val at = startCorner(canvas, grid, selected)
            if (visible(canvas, at, frozen, selected.left, selected.top)) knob(at)
        }
        val at = endCorner(canvas, grid, selected)
        if (!visible(canvas, at, frozen, selected.right, selected.bottom)) return
        if (ui.fill) {
            val half = 15 * dp
            drawRoundRect(EditTokens.handle, at - Offset(half, half), Size(2 * half, 2 * half), CornerRadius(10 * dp))
            val icon = fillIcon ?: return
            translate(at.x - 10 * dp, at.y - 10 * dp) {
                with(icon) { draw(Size(20 * dp, 20 * dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(EditTokens.onHandle)) }
            }
        } else {
            knob(at)
        }
    }

    private fun DrawScope.knob(at: Offset) {
        drawCircle(EditTokens.handle, 10 * dp, at)
        drawCircle(EditTokens.knob, 6 * dp, at)
    }

    /** Whether the corner of the cell [column], [row] is not under the heads or a frozen pane. */
    private fun visible(canvas: OfficeCanvasState, at: Offset, frozen: Offset, column: Int, row: Int): Boolean {
        val left = canvas.roomLeft + if (column < sheet.keptColumns()) 0f else frozen.x
        val top = canvas.roomTop + if (row < sheet.keptRows()) 0f else frozen.y
        return at.x >= left - dp && at.y >= top - dp && at.x <= canvas.width && at.y <= canvas.height
    }

    fun startCorner(canvas: OfficeCanvasState, grid: SheetGeometry, block: Block) =
        Offset(sheet.screenX(block.left), sheet.screenY(block.top))

    fun endCorner(canvas: OfficeCanvasState, grid: SheetGeometry, block: Block) = Offset(
        sheet.screenX(block.right) + ((grid.columns.end(block.right) - grid.columns.begin(block.right)) * canvas.zoom).toFloat(),
        sheet.screenY(block.bottom) + ((grid.rows.end(block.bottom) - grid.rows.begin(block.bottom)) * canvas.zoom).toFloat(),
    )

    private companion object {
        const val MOST_FONT = 1.3f
    }
}
