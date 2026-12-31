package app.folio.exact.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.util.Locale

/** Draws a [Grid] as the card of the library shows it: large enough to read, with light grid lines. */
internal object GridPainter {
    private const val WIDTH = 480

    /** Narrower than any card's picture, so that cutting it to a card never cuts its sides. */
    private const val HEIGHT = 740

    /** How much the sheet is enlarged: more for narrow columns, less to get wide ones in. */
    private const val SMALLEST = 1.2f
    private const val LARGEST = 1.9f
    private const val PAD = 3f

    /** The smallest part of its size that a number is written in before it becomes ###. */
    private const val SHRINK = 0.72f
    private const val GRID = 0xFFD5DAE0.toInt()

    fun paint(grid: Grid, locale: Locale): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        Drawing(Canvas(bitmap), grid, locale).draw()
        return bitmap
    }

    private class Drawing(private val canvas: Canvas, private val grid: Grid, private val locale: Locale) {
        private val scale = run {
            val lead = grid.widths.asSequence().filter { it > 0 }.take(4).sum()
            (WIDTH / maxOf(lead, 200f)).coerceIn(SMALLEST, LARGEST)
        }

        /** Where each column begins, one more than there are columns; the same for rows. */
        private val columns = edges(grid.widths, grid.usualWidth, WIDTH)
        private val rows = edges(grid.heights, grid.usualHeight, HEIGHT)

        private val cells = grid.cells.associateBy { it.row to it.column }
        private val fill = Paint()
        private val line = Paint().apply { strokeWidth = 1.5f }
        private val text = TextPaint(Paint.ANTI_ALIAS_FLAG)

        private fun edges(sizes: FloatArray, usual: Float, enough: Int): FloatArray {
            val edges = ArrayList<Float>()
            var at = 0f
            var index = 0
            edges += at
            while (at < enough && index < 1000) {
                at += (sizes.getOrNull(index) ?: usual) * scale
                edges += at
                index++
            }
            return edges.toFloatArray()
        }

        private fun column(index: Int) = columns[index.coerceIn(0, columns.size - 1)]
        private fun row(index: Int) = rows[index.coerceIn(0, rows.size - 1)]

        /** A rectangle of the sheet, mirrored in a sheet that is written from the right. */
        private fun area(left: Float, top: Float, right: Float, bottom: Float) =
            if (grid.rightToLeft) RectF(WIDTH - right, top, WIDTH - left, bottom) else RectF(left, top, right, bottom)

        private fun area(row: Int, column: Int) = area(column(column), row(row), column(column + 1), row(row + 1))

        private fun area(merge: Merge) = area(column(merge.left), row(merge.top), column(merge.right + 1), row(merge.bottom + 1))

        private fun merged(row: Int, column: Int) =
            grid.merges.any { row in it.top..it.bottom && column in it.left..it.right }

        fun draw() {
            lines()
            // A fill covers the lines around its cell, as in Excel.
            for (cell in grid.cells) {
                if (cell.look.fill != 0 && !merged(cell.row, cell.column)) fill(area(cell.row, cell.column), cell.look.fill)
            }
            // A merged area covers the lines inside it.
            for (merge in grid.merges) {
                val rectangle = area(merge)
                val look = cells[merge.top to merge.left]?.look
                fill(rectangle, look?.fill?.takeIf { it != 0 } ?: Color.WHITE)
                line.color = GRID
                border(rectangle, Look.LEFT or Look.TOP or Look.RIGHT or Look.BOTTOM)
            }
            line.color = Color.BLACK
            for (cell in grid.cells) {
                if (cell.look.borders != 0 && !merged(cell.row, cell.column)) border(area(cell.row, cell.column), cell.look.borders)
            }
            for (merge in grid.merges) {
                val look = cells[merge.top to merge.left]?.look ?: continue
                border(area(merge), look.borders)
            }
            for (cell in grid.cells) {
                if (cell.text.isEmpty()) continue
                val merge = grid.merges.firstOrNull { cell.row in it.top..it.bottom && cell.column in it.left..it.right }
                if (merge == null) write(cell, area(cell.row, cell.column), free = true)
                else if (cell.row == merge.top && cell.column == merge.left) write(cell, area(merge), free = false)
            }
        }

        private fun fill(rectangle: RectF, color: Int) {
            fill.color = color
            canvas.drawRect(rectangle, fill)
        }

        private fun lines() {
            line.color = GRID
            for (x in columns) {
                val at = if (grid.rightToLeft) WIDTH - x else x
                canvas.drawLine(at, 0f, at, HEIGHT.toFloat(), line)
            }
            for (y in rows) canvas.drawLine(0f, y, WIDTH.toFloat(), y, line)
        }

        private fun border(r: RectF, sides: Int) {
            // Left and right change places with the columns.
            val left = if (grid.rightToLeft) Look.RIGHT else Look.LEFT
            val right = if (grid.rightToLeft) Look.LEFT else Look.RIGHT
            if (sides and left != 0) canvas.drawLine(r.left, r.top, r.left, r.bottom, line)
            if (sides and Look.TOP != 0) canvas.drawLine(r.left, r.top, r.right, r.top, line)
            if (sides and right != 0) canvas.drawLine(r.right, r.top, r.right, r.bottom, line)
            if (sides and Look.BOTTOM != 0) canvas.drawLine(r.left, r.bottom, r.right, r.bottom, line)
        }

        private fun write(cell: Cell, box: RectF, free: Boolean) {
            if (box.width() <= 0 || box.height() <= 0) return
            val look = cell.look
            val style = (if (look.bold) Typeface.BOLD else 0) or (if (look.italic) Typeface.ITALIC else 0)
            text.typeface = Typeface.create(Typeface.SANS_SERIF, style)
            text.isUnderlineText = look.underline
            text.textSize = look.size * 96 / 72 * scale
            text.color = look.color
            val pad = PAD * scale
            val room = box.width() - 2 * pad
            val across = when {
                look.across != Across.GENERAL -> look.across
                cell.centred -> Across.CENTER
                cell.number != null -> Across.RIGHT
                grid.rightToLeft -> Across.RIGHT
                else -> Across.LEFT
            }
            val number = cell.number
            var shown = if (number == null) cell.text else {
                CellFormat.format(number, look.format, locale, grid.date1904) ?: CellFormat.general(number, locale)
            }
            if (number != null && look.format == "General") {
                var digits = 9
                while (text.measureText(shown) > room && digits > 1) shown = CellFormat.general(number, locale, digits--)
            }
            // A number is never cut: a part of it would read as another number. Excel writes ### as soon as it does not
            // fit; on a preview a slightly smaller number says more.
            if (number != null) {
                val fits = (box.width() - pad) / text.measureText(shown)
                if (fits < SHRINK) shown = "###" else if (fits < 1) text.textSize *= fits
            }

            if (look.wrap && number == null) return writeWrapped(shown, box, pad, across, look)
            shown = shown.replace('\n', ' ')
            val width = text.measureText(shown)
            var x = when (across) {
                Across.RIGHT -> maxOf(box.right - pad - width, if (number == null) -Float.MAX_VALUE else box.left)
                Across.CENTER -> box.centerX() - width / 2
                else -> box.left + pad
            }
            // A centred title that is too long keeps its beginning in sight: of the merged area, or of the picture.
            if (across == Across.CENTER && number == null && width > room) {
                x = if (grid.rightToLeft) minOf(x, (if (free) WIDTH.toFloat() else box.right) - pad - width)
                else maxOf(x, (if (free) 0f else box.left) + pad)
            }
            val metrics = text.fontMetrics
            val baseline = when (look.down) {
                Down.TOP -> box.top + pad / 2 - metrics.ascent
                Down.CENTER -> box.centerY() - (metrics.ascent + metrics.descent) / 2
                Down.BOTTOM -> box.bottom - metrics.descent
            }
            canvas.save()
            val clip = if (free && number == null && width > room) spill(cell, box, across, width + pad) else box
            canvas.clipRect(clip)
            canvas.drawText(shown, x, baseline, text)
            canvas.restore()
        }

        /** Long text runs over the empty cells beside it, as in Excel. */
        private fun spill(cell: Cell, box: RectF, across: Across, needed: Float): RectF {
            fun empty(column: Int) = column in 0 until columns.size - 1 &&
                cells[cell.row to column]?.text.isNullOrEmpty() && !merged(cell.row, column)

            var first = cell.column
            var last = cell.column
            // In a mirrored sheet the next column is the one on the left.
            val forward = across != if (grid.rightToLeft) Across.LEFT else Across.RIGHT
            val back = across != if (grid.rightToLeft) Across.RIGHT else Across.LEFT
            if (forward) while (column(last + 1) - column(cell.column) < needed && empty(last + 1)) last++
            if (back) while (column(cell.column + 1) - column(first) < needed && empty(first - 1)) first--
            return area(column(first), box.top, column(last + 1), box.bottom)
        }

        private fun writeWrapped(shown: String, box: RectF, pad: Float, across: Across, look: Look) {
            val room = (box.width() - 2 * pad).toInt()
            if (room <= 0) return
            // Alignment of the layout follows the direction of the text, which is what «left» and «right» mean here.
            val alignment = when {
                across == Across.CENTER -> Layout.Alignment.ALIGN_CENTER
                across == Across.RIGHT && !grid.rightToLeft -> Layout.Alignment.ALIGN_OPPOSITE
                else -> Layout.Alignment.ALIGN_NORMAL
            }
            val layout = StaticLayout.Builder.obtain(shown, 0, shown.length, text, room).setAlignment(alignment).build()
            val spare = box.height() - layout.height
            val y = box.top + when {
                // The beginning of the text is what is worth seeing when it does not fit.
                spare < 0 || look.down == Down.TOP -> 0f
                look.down == Down.CENTER -> spare / 2
                else -> spare
            }
            canvas.save()
            canvas.clipRect(box)
            canvas.translate(box.left + pad, y)
            layout.draw(canvas)
            canvas.restore()
        }
    }
}
