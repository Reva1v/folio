package app.folio.exact.preview

/** The top left part of a sheet, as much as a preview can show. Sizes are pixels at 96 dpi, as Excel counts them. */
internal class Grid(
    /** Of the columns from the first shown one; 0 is a hidden column. */
    val widths: FloatArray,
    /** Of the rows from the first shown one; 0 is a hidden row. Rows and columns past the arrays have the usual size. */
    val heights: FloatArray,
    val usualWidth: Float,
    val usualHeight: Float,
    val cells: List<Cell>,
    val merges: List<Merge>,
    val rightToLeft: Boolean,
    val date1904: Boolean = false,
)

/** [number] is set for numbers and dates, which are written by their format when they are drawn. */
internal class Cell(val row: Int, val column: Int, val text: String, val number: Double?, val centred: Boolean, val look: Look)

/** Cells drawn as one, corners included. A merge that starts left of or above the shown part has negative corners. */
internal class Merge(val top: Int, val left: Int, val bottom: Int, val right: Int)

internal enum class Across { GENERAL, LEFT, CENTER, RIGHT }

internal enum class Down { TOP, CENTER, BOTTOM }

internal data class Look(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    /** In points. */
    val size: Float = 11f,
    val color: Int = BLACK,
    /** 0 is no fill. */
    val fill: Int = 0,
    val across: Across = Across.GENERAL,
    val down: Down = Down.BOTTOM,
    val wrap: Boolean = false,
    /** Bits of [LEFT], [TOP], [RIGHT], [BOTTOM]. */
    val borders: Int = 0,
    val format: String = "General",
) {
    /** Seen even in an empty cell. */
    val marked get() = fill != 0 || borders != 0

    companion object {
        const val BLACK = 0xFF000000.toInt()
        const val LEFT = 1
        const val TOP = 2
        const val RIGHT = 4
        const val BOTTOM = 8
    }
}
