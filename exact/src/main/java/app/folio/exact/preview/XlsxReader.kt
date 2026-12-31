package app.folio.exact.preview

import org.xml.sax.Attributes
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.SAXParserFactory
import kotlin.math.abs

/**
 * The top left of an xlsx workbook, read as far as a preview needs it: the first rows of one sheet, and of the shared
 * strings and styles what those rows use. The file is only read.
 */
internal object XlsxReader {
    /** Rows that can be seen; hidden ones are passed over. */
    private const val SHOWN_ROWS = 40

    /** How far below the first row a filtered sheet is followed. */
    private const val FAR_ROWS = 2000
    private const val SHOWN_COLUMNS = 30
    private const val LAST_COLUMN = 16_383
    private const val SHEETS_TRIED = 10

    /** Merged cells stand after the rows. Past this size of the sheet's XML they are not worth the reading. */
    private const val MERGES_LIMIT = 6L * 1024 * 1024
    private const val LONGEST = 500

    /** The first visible sheet with a value in it, from its first used row and column; null when no sheet has one. */
    fun read(file: File): Grid? = ZipFile(file).use { zip ->
        val book = Book().also { parse(zip, "xl/workbook.xml", it) }
        val targets = Relations().also { parse(zip, "xl/_rels/workbook.xml.rels", it) }.targets
        book.sheets.asSequence()
            .filter { !it.hidden }
            .mapNotNull { targets[it.relation] }
            .filter { "worksheets/" in it }
            .take(SHEETS_TRIED)
            .mapNotNull { sheet(zip, if (it.startsWith("/")) it.drop(1) else "xl/$it") }
            .firstOrNull()
            ?.let { grid(zip, it, book.date1904) }
    }

    private class Raw(val row: Int, val column: Int, val type: String, val style: Int) {
        var value = StringBuilder()
    }

    private class Sheet {
        var rightToLeft = false
        var usualWidth = 64f
        var usualHeight = 20f
        val widths = HashMap<Int, Float>()
        val heights = HashMap<Int, Float>()
        val cells = ArrayList<Raw>()
        val merges = ArrayList<IntArray>()

        /** The first row with a value, -1 while there is none. */
        var first = -1
    }

    private class Stop : SAXException("enough")

    private fun sheet(zip: ZipFile, path: String): Sheet? {
        val entry = zip.getEntry(path) ?: return null
        val handler = SheetHandler(merges = entry.size in 0..MERGES_LIMIT)
        parse(zip, entry, handler)
        return handler.sheet.takeIf { it.first >= 0 }
    }

    private class SheetHandler(private val merges: Boolean) : DefaultHandler() {
        val sheet = Sheet()
        private val hiddenColumns = HashSet<Int>()
        private var row = -1
        private var column = -1
        private var rowHidden = false
        private var seen = 0
        private var past = false
        private var viewRead = false
        private var cell: Raw? = null
        private var text = false

        override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
            when (name) {
                "sheetView" -> if (!viewRead) {
                    viewRead = true
                    sheet.rightToLeft = attributes.flag("rightToLeft")
                }
                "sheetFormatPr" -> {
                    val width = attributes.number("defaultColWidth")
                    val base = attributes.number("baseColWidth")
                    if (width != null) sheet.usualWidth = columnPixels(width)
                    else if (base != null) sheet.usualWidth = columnPixels(base) + 8
                    attributes.number("defaultRowHeight")?.let { sheet.usualHeight = rowPixels(it) }
                }
                "col" -> {
                    val from = (attributes.number("min")?.toInt() ?: return) - 1
                    val to = minOf((attributes.number("max")?.toInt() ?: return) - 1, from + 256, LAST_COLUMN)
                    val hidden = attributes.flag("hidden")
                    val width = if (hidden) 0f else attributes.number("width")?.let(::columnPixels) ?: return
                    for (index in maxOf(from, 0)..to) {
                        sheet.widths[index] = width
                        if (hidden) hiddenColumns += index
                    }
                }
                "row" -> {
                    row = attributes.number("r")?.toInt()?.minus(1) ?: (row + 1)
                    column = -1
                    if (past) return
                    rowHidden = attributes.flag("hidden")
                    if (sheet.first >= 0 && (seen >= SHOWN_ROWS || row - sheet.first > FAR_ROWS)) {
                        if (!merges) throw Stop()
                        past = true
                        return
                    }
                    if (rowHidden) sheet.heights[row] = 0f
                    else attributes.number("ht")?.let { sheet.heights[row] = rowPixels(it) }
                }
                "c" -> {
                    if (past) return
                    column = attributes.getValue("r")?.let(::columnOf) ?: (column + 1)
                    cell = if (rowHidden || column > LAST_COLUMN || column in hiddenColumns) null
                    else Raw(row, column, attributes.getValue("t").orEmpty(), attributes.number("s")?.toInt() ?: 0)
                }
                "v", "t" -> text = cell != null
                "mergeCell" -> if (sheet.merges.size < 200) {
                    attributes.getValue("ref")?.let(::range)?.let { sheet.merges += it }
                }
            }
        }

        override fun characters(chars: CharArray, start: Int, length: Int) {
            val value = cell?.value ?: return
            if (text && value.length < LONGEST) value.appendRange(chars, start, start + minOf(length, LONGEST))
        }

        override fun endElement(uri: String, name: String, qName: String) {
            when (name) {
                "v", "t" -> text = false
                "c" -> {
                    val done = cell ?: return
                    cell = null
                    if (done.value.isNotEmpty()) {
                        if (sheet.first < 0) {
                            sheet.first = done.row
                            // Rows above the first value are shown only when the sheet is shown from its top.
                            if (done.row > TOP_ROWS) sheet.cells.clear()
                        }
                        if (sheet.cells.size < 6000) sheet.cells += done
                    } else if (done.style != 0 && sheet.cells.size < 3000 && (sheet.first >= 0 || done.row <= TOP_ROWS)) {
                        sheet.cells += done
                    }
                }
                "row" -> if (!past && sheet.first >= 0 && !rowHidden) seen++
                "sheetData" -> if (!merges) throw Stop()
            }
        }
    }

    /** A sheet that starts this close to A1 is shown from A1, as Excel does. */
    private const val TOP_ROWS = 2
    private const val TOP_COLUMNS = 1

    private fun grid(zip: ZipFile, sheet: Sheet, date1904: Boolean): Grid {
        val top = if (sheet.first <= TOP_ROWS) 0 else sheet.first
        val valueColumns = sheet.cells.filter { it.value.isNotEmpty() && it.row >= top }.minOf { it.column }
        val left = if (valueColumns <= TOP_COLUMNS) 0 else valueColumns

        val widths = ArrayList<Float>()
        var shown = 0
        var index = left
        while (shown < SHOWN_COLUMNS && index <= LAST_COLUMN && widths.size < 300) {
            val width = sheet.widths[index] ?: sheet.usualWidth
            widths += width
            if (width > 0) shown++
            index++
        }
        val heights = ArrayList<Float>()
        shown = 0
        index = top
        while (shown < SHOWN_ROWS && heights.size < 300) {
            val height = sheet.heights[index] ?: sheet.usualHeight
            heights += height
            if (height > 0) shown++
            index++
        }

        val window = sheet.cells.filter {
            it.row >= top && it.row - top < heights.size && it.column >= left && it.column - left < widths.size
        }
        val wanted = window.filter { it.type == "s" }.mapNotNullTo(HashSet()) { it.value.toString().trim().toIntOrNull() }
        val strings = if (wanted.isEmpty()) emptyMap() else {
            Strings(wanted).also { parse(zip, "xl/sharedStrings.xml", it) }.found
        }
        val theme = Theme().also { parse(zip, "xl/theme/theme1.xml", it) }.colors
        val styles = Styles(theme).also { parse(zip, "xl/styles.xml", it) }

        val cells = window.mapNotNull { raw ->
            val value = raw.value.toString()
            var number: Double? = null
            var centred = false
            val text = when (raw.type) {
                "s" -> value.trim().toIntOrNull()?.let(strings::get).orEmpty()
                "str", "inlineStr", "d" -> value
                "b" -> {
                    centred = true
                    if (value.isEmpty()) "" else if (value.trim() == "1") "TRUE" else "FALSE"
                }
                "e" -> {
                    centred = true
                    value
                }
                else -> {
                    number = value.trim().toDoubleOrNull()?.takeIf { it.isFinite() && abs(it) < 1e300 }
                    value
                }
            }
            val look = styles.look(raw.style)
            if (text.isEmpty() && !look.marked) null
            else Cell(raw.row - top, raw.column - left, text, number, centred, look)
        }
        val merges = sheet.merges.mapNotNull { (r1, c1, r2, c2) ->
            Merge(r1 - top, c1 - left, r2 - top, c2 - left).takeIf { it.bottom >= 0 && it.right >= 0 && it.top < heights.size }
        }
        return Grid(
            widths.toFloatArray(), heights.toFloatArray(), sheet.usualWidth, sheet.usualHeight,
            cells, merges, sheet.rightToLeft, date1904,
        )
    }

    private fun columnPixels(characters: Double) = (characters * 7).toFloat().coerceIn(0f, 2000f)

    private fun rowPixels(points: Double) = (points * 96 / 72).toFloat().coerceIn(0f, 700f)

    /** 0 for «A7». */
    private fun columnOf(reference: String): Int? {
        var column = 0
        for (c in reference) {
            if (c !in 'A'..'Z') break
            column = column * 26 + (c - 'A' + 1)
            if (column > LAST_COLUMN + 1) return null
        }
        return (column - 1).takeIf { it >= 0 }
    }

    /** «B2:D4» as top, left, bottom, right. */
    private fun range(reference: String): IntArray? {
        val ends = reference.split(':')
        if (ends.size != 2) return null
        val (first, last) = ends.map { end ->
            val column = columnOf(end) ?: return null
            val row = end.dropWhile { it in 'A'..'Z' }.toIntOrNull()?.minus(1) ?: return null
            row to column
        }
        return intArrayOf(first.first, first.second, last.first, last.second)
    }

    // The other parts of the package

    private class Listed(val relation: String, val hidden: Boolean)

    private class Book : DefaultHandler() {
        val sheets = ArrayList<Listed>()
        var date1904 = false

        override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
            when (name) {
                "workbookPr" -> date1904 = attributes.flag("date1904")
                "sheet" -> {
                    // r:id, the only «id» with a namespace.
                    val relation = (0 until attributes.length).firstOrNull {
                        attributes.getLocalName(it) == "id" && attributes.getURI(it).isNotEmpty()
                    } ?: return
                    sheets += Listed(attributes.getValue(relation), attributes.getValue("state").orEmpty().endsWith("idden"))
                }
            }
        }
    }

    private class Relations : DefaultHandler() {
        val targets = HashMap<String, String>()

        override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
            if (name != "Relationship") return
            val id = attributes.getValue("Id") ?: return
            targets[id] = attributes.getValue("Target") ?: return
        }
    }

    private class Strings(private val wanted: Set<Int>) : DefaultHandler() {
        val found = HashMap<Int, String>()
        private val last = wanted.max()
        private var index = -1
        private val value = StringBuilder()
        private var text = false
        private var phonetic = false

        override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
            when (name) {
                "si" -> {
                    index++
                    value.setLength(0)
                }
                "rPh" -> phonetic = true
                "t" -> text = !phonetic && index in wanted
            }
        }

        override fun characters(chars: CharArray, start: Int, length: Int) {
            if (text && value.length < LONGEST) value.appendRange(chars, start, start + minOf(length, LONGEST))
        }

        override fun endElement(uri: String, name: String, qName: String) {
            when (name) {
                "t" -> text = false
                "rPh" -> phonetic = false
                "si" -> {
                    if (index in wanted) found[index] = value.toString()
                    if (index >= last) throw Stop()
                }
            }
        }
    }

    /** The twelve colours of the workbook's theme, in the order styles count them. */
    private class Theme : DefaultHandler() {
        /** Office's own, for a workbook without a theme. */
        val colors = intArrayOf(
            0xFFFFFF, 0x000000, 0xE7E6E6, 0x44546A, 0x4472C4, 0xED7D31, 0xA5A5A5, 0xFFC000, 0x5B9BD5, 0x70AD47,
            0x0563C1, 0x954F72,
        )
        private var slot = -1

        /** The file lists dark 1, light 1, dark 2, light 2; styles count them light first. */
        private val names = listOf(
            "lt1", "dk1", "lt2", "dk2", "accent1", "accent2", "accent3", "accent4", "accent5", "accent6", "hlink", "folHlink",
        )

        override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
            val named = names.indexOf(name)
            if (named >= 0) slot = named
            else if (slot >= 0 && (name == "srgbClr" || name == "sysClr")) {
                val value = attributes.getValue(if (name == "sysClr") "lastClr" else "val")
                value?.toIntOrNull(16)?.let { colors[slot] = it }
                slot = -1
            }
        }
    }

    private class Font(val bold: Boolean, val italic: Boolean, val underline: Boolean, val size: Float, val color: Int?)

    private class Styles(private val theme: IntArray) : DefaultHandler() {
        private val formats = HashMap<Int, String>()
        private val fonts = ArrayList<Font>()
        private val fills = ArrayList<Int>()
        private val borders = ArrayList<Int>()
        private val styles = ArrayList<Look>()
        private val looks = HashMap<Int, Look>()

        /** The list being read; fonts, fills and borders also occur in the differential styles, which are not wanted. */
        private var list = ""

        private var bold = false
        private var italic = false
        private var underline = false
        private var size = 11f
        private var color: Int? = null
        private var fill = 0
        private var solid = false
        private var border = 0
        private var style: Look? = null

        fun look(index: Int): Look = looks.getOrPut(index) { styles.getOrNull(index) ?: styles.getOrNull(0) ?: Look() }

        override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
            when (name) {
                "numFmts", "fonts", "fills", "borders", "cellXfs", "cellStyleXfs", "dxfs", "colors" -> list = name
                "numFmt" -> if (list == "numFmts") {
                    val id = attributes.number("numFmtId")?.toInt() ?: return
                    formats[id] = attributes.getValue("formatCode") ?: return
                }
                "font" -> {
                    bold = false
                    italic = false
                    underline = false
                    size = 11f
                    color = null
                }
                "b" -> if (list == "fonts") bold = attributes.getValue("val").let { it == null || it != "0" && it != "false" }
                "i" -> if (list == "fonts") italic = attributes.getValue("val").let { it == null || it != "0" && it != "false" }
                "u" -> if (list == "fonts") underline = attributes.getValue("val") != "none"
                "sz" -> if (list == "fonts") attributes.number("val")?.let { size = it.toFloat().coerceIn(4f, 72f) }
                "color" -> if (list == "fonts") color = colorOf(attributes)
                "fill" -> {
                    fill = 0
                    solid = false
                }
                "patternFill" -> solid = attributes.getValue("patternType").let { it != null && it != "none" }
                // A pattern of dots or lines is shown as its colour, a gradient not at all.
                "fgColor" -> if (list == "fills" && solid) fill = colorOf(attributes) ?: 0
                "border" -> border = 0
                "left", "start" -> if (list == "borders" && attributes.line()) border = border or Look.LEFT
                "top" -> if (list == "borders" && attributes.line()) border = border or Look.TOP
                "right", "end" -> if (list == "borders" && attributes.line()) border = border or Look.RIGHT
                "bottom" -> if (list == "borders" && attributes.line()) border = border or Look.BOTTOM
                "xf" -> if (list == "cellXfs") {
                    val font = attributes.number("fontId")?.let { fonts.getOrNull(it.toInt()) }
                    val format = attributes.number("numFmtId")?.toInt() ?: 0
                    style = Look(
                        bold = font?.bold == true, italic = font?.italic == true, underline = font?.underline == true,
                        size = font?.size ?: 11f, color = font?.color ?: Look.BLACK,
                        fill = attributes.number("fillId")?.let { fills.getOrNull(it.toInt()) } ?: 0,
                        borders = attributes.number("borderId")?.let { borders.getOrNull(it.toInt()) } ?: 0,
                        format = formats[format] ?: CellFormat.builtIn(format),
                    )
                }
                "alignment" -> style?.let { now ->
                    style = now.copy(
                        across = when (attributes.getValue("horizontal")) {
                            "left", "fill", "justify" -> Across.LEFT
                            "center", "centerContinuous", "distributed" -> Across.CENTER
                            "right" -> Across.RIGHT
                            else -> Across.GENERAL
                        },
                        down = when (attributes.getValue("vertical")) {
                            "top" -> Down.TOP
                            "center" -> Down.CENTER
                            else -> Down.BOTTOM
                        },
                        wrap = attributes.flag("wrapText"),
                    )
                }
            }
        }

        override fun endElement(uri: String, name: String, qName: String) {
            when (name) {
                "font" -> if (list == "fonts") fonts += Font(bold, italic, underline, size, color)
                "fill" -> if (list == "fills") fills += fill
                "border" -> if (list == "borders") borders += border
                "xf" -> if (list == "cellXfs") {
                    styles += style ?: Look()
                    style = null
                }
                "numFmts", "fonts", "fills", "borders", "cellXfs", "cellStyleXfs", "dxfs", "colors" -> list = ""
            }
        }

        private fun Attributes.line() = getValue("style").let { it != null && it != "none" }

        private fun colorOf(attributes: Attributes): Int? {
            val rgb = attributes.getValue("rgb")?.toLongOrNull(16)?.toInt()
            val base = rgb
                ?: attributes.number("theme")?.let { theme.getOrNull(it.toInt()) }
                ?: attributes.number("indexed")?.let { PALETTE.getOrNull(it.toInt()) }
                ?: return null
            return Colors.tinted(base, attributes.number("tint") ?: 0.0)
        }
    }

    /** The colours that old files name by number. */
    private val PALETTE = intArrayOf(
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x000000, 0xFFFFFF, 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF,
        0x800000, 0x008000, 0x000080, 0x808000, 0x800080, 0x008080, 0xC0C0C0, 0x808080,
        0x9999FF, 0x993366, 0xFFFFCC, 0xCCFFFF, 0x660066, 0xFF8080, 0x0066CC, 0xCCCCFF,
        0x000080, 0xFF00FF, 0xFFFF00, 0x00FFFF, 0x800080, 0x800000, 0x008080, 0x0000FF,
        0x00CCFF, 0xCCFFFF, 0xCCFFCC, 0xFFFF99, 0x99CCFF, 0xFF99CC, 0xCC99FF, 0xFFCC99,
        0x3366FF, 0x33CCCC, 0x99CC00, 0xFFCC00, 0xFF9900, 0xFF6600, 0x666699, 0x969696,
        0x003366, 0x339966, 0x003300, 0x333300, 0x993300, 0x993366, 0x333399, 0x333333,
    )

    // XML

    private fun Attributes.number(name: String): Double? = getValue(name)?.toDoubleOrNull()?.takeIf { it.isFinite() }

    private fun Attributes.flag(name: String): Boolean = getValue(name).let { it == "1" || it == "true" }

    private fun parse(zip: ZipFile, path: String, handler: DefaultHandler) {
        zip.getEntry(path)?.let { parse(zip, it, handler) }
    }

    private fun parse(zip: ZipFile, entry: ZipEntry, handler: DefaultHandler) {
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        try {
            zip.getInputStream(entry).use { factory.newSAXParser().parse(it, handler) }
        } catch (_: Stop) {
            // All that is wanted has been read.
        }
    }
}
