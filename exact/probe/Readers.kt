// The readers of app.folio.exact.preview on a PC: what kind of preview a file gets and, for tables, what the grid
// would hold. Compile with the sources they test (all of exact/preview that has nothing of Android) and run with files.
import app.folio.exact.preview.CellFormat
import app.folio.exact.preview.CsvReader
import app.folio.exact.preview.Grid
import app.folio.exact.preview.Sources
import app.folio.exact.preview.XlsxReader
import java.io.File
import java.util.Locale

private fun show(grid: Grid?) {
    if (grid == null) return println("    nothing to show")
    val russian = Locale.forLanguageTag("ru-RU")
    println("    rtl=${grid.rightToLeft} columns=${grid.widths.take(5)} rows=${grid.heights.size} cells=${grid.cells.size} " +
        "merges=${grid.merges.map { listOf(it.top, it.left, it.bottom, it.right) }}")
    for (cell in grid.cells.filter { it.row < 4 && it.column < 4 }) {
        val number = cell.number
        val text = if (number == null) cell.text else {
            CellFormat.format(number, cell.look.format, russian, grid.date1904) ?: CellFormat.general(number, russian)
        }
        val look = cell.look
        println("    [${cell.row},${cell.column}] «${text.take(30)}» bold=${look.bold} fill=${Integer.toHexString(look.fill)} " +
            "color=${Integer.toHexString(look.color)} borders=${look.borders} ${look.across}")
    }
}

fun main(arguments: Array<String>) {
    for (path in arguments) {
        val file = File(path)
        val began = System.nanoTime()
        try {
            val kind = Sources.kind(file)
            println("${file.name}: $kind")
            when (kind) {
                Sources.Kind.BOOK -> show(XlsxReader.read(file))
                Sources.Kind.TEXT -> show(CsvReader.read(file))
                else -> Unit
            }
        } catch (error: Exception) {
            println("${file.name}: $error")
        }
        println("    ${(System.nanoTime() - began) / 1_000_000} ms")
    }
}
