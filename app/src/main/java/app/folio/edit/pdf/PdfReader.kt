package app.folio.edit.pdf

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDChoice
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTerminalField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.File
import java.util.IdentityHashMap

/** Where a mark that was already in the file lives: the page and the place in its list of annotations. */
class Origin(val page: Int, val slot: Int, val mark: PdfMark)

enum class FieldKind { TEXT, CHECK, RADIO, CHOICE }

/**
 * One place of a form on a page. [value] is the field's value in the file, [state] the value a check box or a radio
 * button stands for. [size] 0 means «fit the place». [turn] is how the page must be turned for the words to read upright.
 */
class FieldSpot(
    val name: String, val page: Int, val box: Box, val kind: FieldKind, val value: String, val state: String,
    val multiline: Boolean, val maxLength: Int, val secret: Boolean, val options: List<String>, val labels: List<String>,
    val size: Float, val turn: Int,
)

class PdfContent(
    val shapes: List<PageShape>, val origins: Map<Int, Origin>, val fields: List<FieldSpot>,
    val signed: Boolean, val encrypted: Boolean,
) {
    /** The file as it is: nothing added, nothing changed. */
    val start = PdfModel(shapes.indices.map { PdfPageRef(it, 0, it) }, origins.values.map { it.mark })
}

internal object Keys {
    /** Our own annotations are named so; only these free texts and stamps are taken back for editing. */
    const val OURS = "folio-"
    val ANGLE: COSName = COSName.getPDFName("FolioAngle")
    val SIZE: COSName = COSName.getPDFName("FolioSize")
    val COLOR: COSName = COSName.getPDFName("FolioColor")
    val SIGN: COSName = COSName.getPDFName("FolioSig")
    val QUADS: COSName = COSName.getPDFName("QuadPoints")
    val INK: COSName = COSName.getPDFName("InkList")
    val NAME: COSName = COSName.getPDFName("NM")
    val REPLY: COSName = COSName.getPDFName("IRT")
    val POPUP: COSName = COSName.getPDFName("Popup")
}

/** Keeps PdfBox off the heap: a scanned book is bigger than what an app may hold. */
fun openPdf(file: File, password: String?): PDDocument = PDDocument.load(file, password ?: "", MemoryUsageSetting.setupTempFileOnly())

internal fun PDPage.shape(): PageShape {
    val box = cropBox
    val turn = ((rotation % 360) + 360) % 360
    return PageShape(box.lowerLeftX, box.lowerLeftY, box.width, box.height, if (turn % 90 == 0) turn else 0)
}

internal fun PDDocument.shapes() = (0 until numberOfPages).map { getPage(it).shape() }

internal fun COSDictionary.array(name: COSName) = getDictionaryObject(name) as? COSArray

internal fun COSArray.floats() = FloatArray(size()) { (getObject(it) as? COSNumber)?.floatValue() ?: 0f }

fun readPdf(document: PDDocument): PdfContent {
    val shapes = document.shapes()
    val origins = LinkedHashMap<Int, Origin>()
    var id = shapes.size
    shapes.forEachIndexed { page, shape ->
        val annots = document.getPage(page).cosObject.array(COSName.ANNOTS) ?: return@forEachIndexed
        for (slot in 0 until annots.size()) {
            val dict = annots.getObject(slot) as? COSDictionary ?: continue
            val mark = runCatching { readMark(dict, id, page, shape) }.getOrNull() ?: continue
            origins[id++] = Origin(page, slot, mark)
        }
    }
    val form = runCatching { document.documentCatalog.getAcroForm(null) }.getOrNull()
    val all = form?.let { runCatching { it.fieldTree.toList() }.getOrNull() }.orEmpty()
    return PdfContent(
        shapes, origins, runCatching { readFields(document, shapes, all) }.getOrDefault(emptyList()),
        signed = all.any { it is PDSignatureField && runCatching { it.signature }.getOrNull() != null },
        encrypted = document.isEncrypted,
    )
}

private const val HIDDEN = 2 or 32 or 64 or 128      // hidden, not shown, read only, locked

private fun readMark(dict: COSDictionary, id: Int, page: Int, shape: PageShape): PdfMark? {
    if (dict.getInt(COSName.F, 0) and HIDDEN != 0) return null
    val type = dict.getNameAsString(COSName.SUBTYPE) ?: return null
    val rect = dict.array(COSName.RECT)?.floats()?.takeIf { it.size == 4 } ?: return null
    val area = Box.of(shape.fromFile(rect[0], rect[1]), shape.fromFile(rect[2], rect[3]))
    val ours = dict.getString(Keys.NAME)?.startsWith(Keys.OURS) == true
    return when (type) {
        "Highlight", "Underline", "StrikeOut", "Squiggly" -> {
            val kind = when (type) {
                "Highlight" -> TextKind.HIGHLIGHT
                "StrikeOut" -> TextKind.STRIKE
                else -> TextKind.UNDERLINE
            }
            val quads = dict.array(Keys.QUADS)?.floats() ?: FloatArray(0)
            val boxes = ArrayList<Box>()
            var turn = 0
            for (i in 0..quads.size - 8 step 8) {
                val corners = List(4) { shape.fromFile(quads[i + 2 * it], quads[i + 2 * it + 1]) }
                boxes += Box(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
                // The first two corners run along the line of text, whichever order the writer used for the others
                turn = readingTurn(corners[1].x - corners[0].x, corners[1].y - corners[0].y)
            }
            TextMark(id, page, kind, boxes.ifEmpty { listOf(area) }, color(dict.array(COSName.C), if (kind == TextKind.HIGHLIGHT) YELLOW else RED), turn)
        }
        "Ink" -> {
            val list = dict.array(Keys.INK) ?: return null
            val strokes = (0 until list.size()).mapNotNull { i ->
                val line = (list.getObject(i) as? COSArray)?.floats() ?: return@mapNotNull null
                (0 until line.size / 2).map { shape.fromFile(line[2 * it], line[2 * it + 1]) }.takeIf { it.isNotEmpty() }
            }
            val width = (dict.getDictionaryObject(COSName.BS) as? COSDictionary)?.getFloat(COSName.W, 1f)
                ?: dict.array(COSName.BORDER)?.floats()?.getOrNull(2) ?: 1f
            if (strokes.isEmpty()) null else Ink(id, page, strokes, color(dict.array(COSName.C), BLACK), width.coerceAtLeast(.5f))
        }
        "Text" -> {
            // Answers to a note are not notes on the page
            if (dict.containsKey(Keys.REPLY)) return null
            // A note hangs from the top left corner of its rectangle and does not turn with the page
            val corner = shape.fromFile(minOf(rect[0], rect[2]), maxOf(rect[1], rect[3]))
            val at = Pt(corner.x + kotlin.math.abs(rect[2] - rect[0]) / 2, corner.y + kotlin.math.abs(rect[3] - rect[1]) / 2)
            Note(id, page, at, dict.getString(COSName.CONTENTS).orEmpty())
        }
        "FreeText" -> {
            if (!ours) return null
            val turn = (dict.getInt(Keys.ANGLE, 0) - shape.rotation + 360) % 360
            TextBox(
                id, page, area, dict.getString(COSName.CONTENTS).orEmpty(), color(dict.array(Keys.COLOR), BLACK),
                dict.getFloat(Keys.SIZE, 14f), turn,
            )
        }
        "Stamp" -> {
            if (!ours) return null
            val kept = dict.array(Keys.SIGN) ?: return null
            val numbers = (0 until 2).map { (kept.getObject(it) as COSNumber).floatValue() }
            val strokes = (2 until kept.size()).map { i ->
                val line = (kept.getObject(i) as COSArray).floats()
                (0 until line.size / 2).map { Pt(line[2 * it], line[2 * it + 1]) }
            }
            val turn = (dict.getInt(Keys.ANGLE, 0) - shape.rotation + 360) % 360
            Signature(id, page, area, SignatureShape(strokes, numbers[0], numbers[1]), color(dict.array(Keys.COLOR), BLUE), turn)
        }
        else -> null
    }
}

/** The turn of a page at which a line going this way reads from left to right. */
private fun readingTurn(dx: Float, dy: Float) = when {
    kotlin.math.abs(dx) >= kotlin.math.abs(dy) -> if (dx >= 0) 0 else 180
    dy < 0 -> 90
    else -> 270
}

private const val BLACK = 0xFF1B1D20.toInt()
private const val BLUE = 0xFF1F3FA8.toInt()
private const val RED = 0xFFC03A2B.toInt()
private const val YELLOW = 0xFFFFD96B.toInt()

/** A colour of a PDF, given by one, three or four parts. */
private fun color(array: COSArray?, otherwise: Int): Int {
    val c = array?.floats() ?: return otherwise
    fun argb(r: Float, g: Float, b: Float): Int {
        fun part(v: Float) = (v.coerceIn(0f, 1f) * 255 + .5f).toInt()
        return (0xFF shl 24) or (part(r) shl 16) or (part(g) shl 8) or part(b)
    }
    return when (c.size) {
        1 -> argb(c[0], c[0], c[0])
        3 -> argb(c[0], c[1], c[2])
        4 -> argb((1 - c[0]) * (1 - c[3]), (1 - c[1]) * (1 - c[3]), (1 - c[2]) * (1 - c[3]))
        else -> otherwise
    }
}

private fun readFields(document: PDDocument, shapes: List<PageShape>, fields: List<PDField>): List<FieldSpot> {
    if (fields.isEmpty()) return emptyList()
    val pageOf = IdentityHashMap<COSDictionary, Int>()
    for (page in shapes.indices) {
        val annots = document.getPage(page).cosObject.array(COSName.ANNOTS) ?: continue
        for (i in 0 until annots.size()) (annots.getObject(i) as? COSDictionary)?.let { pageOf[it] = page }
    }
    val spots = ArrayList<FieldSpot>()
    for (field in fields) {
        if (field !is PDTerminalField || field.isReadOnly) continue
        val kind = when (field) {
            is PDTextField -> FieldKind.TEXT
            is PDCheckBox -> FieldKind.CHECK
            is PDRadioButton -> FieldKind.RADIO
            is PDChoice -> FieldKind.CHOICE
            else -> continue
        }
        val value = runCatching {
            if (field is PDChoice) field.value.firstOrNull().orEmpty() else field.valueAsString
        }.getOrDefault("")
        for (widget in field.widgets) {
            val dict = widget.cosObject
            val page = pageOf[dict] ?: continue
            if (dict.getInt(COSName.F, 0) and (2 or 32) != 0) continue
            val shape = shapes[page]
            val rect = widget.rectangle ?: continue
            val box = Box.of(shape.fromFile(rect.lowerLeftX, rect.lowerLeftY), shape.fromFile(rect.upperRightX, rect.upperRightY))
            val state = if (kind == FieldKind.CHECK || kind == FieldKind.RADIO) onState(dict) else ""
            val rotation = (dict.getDictionaryObject(COSName.MK) as? COSDictionary)?.getInt(COSName.R, 0) ?: 0
            spots += FieldSpot(
                field.fullyQualifiedName, page, box, kind, value, state,
                multiline = field is PDTextField && field.isMultiline,
                maxLength = if (field is PDTextField) field.maxLen.coerceAtLeast(0) else 0,
                secret = field is PDTextField && field.isPassword,
                options = if (field is PDChoice) field.optionsExportValues else emptyList(),
                labels = if (field is PDChoice) field.optionsDisplayValues else emptyList(),
                size = fontSize(appearanceString(dict) ?: document.documentCatalog.getAcroForm(null)?.defaultAppearance),
                turn = ((rotation - shape.rotation) % 360 + 360) % 360,
            )
        }
    }
    // In the order they are read: by page, by line, along the line
    return spots.sortedWith(compareBy({ it.page }, { (it.box.top / 8).toInt() }, { it.box.left }))
}

/** The name of a button's «on» picture. */
internal fun onState(widget: COSDictionary): String {
    val normal = (widget.getDictionaryObject(COSName.AP) as? COSDictionary)?.getDictionaryObject(COSName.N) as? COSDictionary
    return normal?.keySet()?.map { it.name }?.firstOrNull { it != "Off" } ?: "Yes"
}

/** The nearest /DA of a widget, its field or the field's parents. */
internal fun appearanceString(widget: COSDictionary): String? {
    var dict: COSDictionary? = widget
    var depth = 0
    while (dict != null && depth++ < 8) {
        dict.getString(COSName.DA)?.let { return it }
        dict = dict.getDictionaryObject(COSName.PARENT) as? COSDictionary
    }
    return null
}

internal fun fontSize(appearance: String?): Float {
    if (appearance == null) return 0f
    val parts = appearance.trim().split(Regex("\\s+"))
    val at = parts.indexOf("Tf")
    return if (at > 0) parts[at - 1].toFloatOrNull() ?: 0f else 0f
}
