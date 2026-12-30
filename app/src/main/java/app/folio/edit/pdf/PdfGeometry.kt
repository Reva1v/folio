package app.folio.edit.pdf

import com.tom_roush.fontbox.ttf.TTFParser
import java.io.ByteArrayInputStream

/** A point seen on a page of [width] × [height] points that was turned by [turn] degrees clockwise. */
fun Pt.turned(width: Float, height: Float, turn: Int) = when (turn) {
    90 -> Pt(height - y, x)
    180 -> Pt(width - x, height - y)
    270 -> Pt(y, width - x)
    else -> this
}

/** The way back: from the turned page to the page as it was opened. [width] × [height] are those of the latter. */
fun Pt.unturned(width: Float, height: Float, turn: Int) = when (turn) {
    90 -> Pt(y, height - x)
    180 -> Pt(width - x, height - y)
    270 -> Pt(width - y, x)
    else -> this
}

fun Box.turned(width: Float, height: Float, turn: Int) = Box.of(Pt(left, top).turned(width, height, turn), Pt(right, bottom).turned(width, height, turn))

fun Box.unturned(width: Float, height: Float, turn: Int) =
    Box.of(Pt(left, top).unturned(width, height, turn), Pt(right, bottom).unturned(width, height, turn))

/**
 * A page as the file has it: the visible part in the file's own units, which count from the bottom left, and the
 * page's own rotation. [width] × [height] is what is seen.
 */
class PageShape(val left: Float, val bottom: Float, private val wide: Float, private val tall: Float, val rotation: Int) {
    val width get() = if (rotation % 180 == 0) wide else tall
    val height get() = if (rotation % 180 == 0) tall else wide

    fun toFile(p: Pt) = when (rotation) {
        90 -> Pt(left + p.y, bottom + p.x)
        180 -> Pt(left + wide - p.x, bottom + p.y)
        270 -> Pt(left + wide - p.y, bottom + tall - p.x)
        else -> Pt(left + p.x, bottom + tall - p.y)
    }

    fun fromFile(x: Float, y: Float) = when (rotation) {
        90 -> Pt(y - bottom, x - left)
        180 -> Pt(left + wide - x, y - bottom)
        270 -> Pt(bottom + tall - y, left + wide - x)
        else -> Pt(x - left, bottom + tall - y)
    }
}

/** How wide the app's own font writes, and which letters it has. */
class FontWidths(font: ByteArray) {
    private val ttf = TTFParser().parse(ByteArrayInputStream(font))
    private val letters = ttf.unicodeCmapLookup
    private val unit = ttf.unitsPerEm.toFloat()

    private fun glyph(code: Int) = letters.getGlyphId(code)

    fun of(text: String, size: Float): Float {
        var sum = 0
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            sum += ttf.getAdvanceWidth(glyph(code))
            i += Character.charCount(code)
        }
        return sum / unit * size
    }

    /** What the font can write: a letter it lacks becomes «?», a tab becomes spaces. */
    fun clean(text: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            i += Character.charCount(code)
            when {
                code == '\n'.code -> out.append('\n')
                code == '\t'.code -> out.append("    ")
                Character.isISOControl(code) -> Unit
                glyph(code) != 0 -> out.appendCodePoint(code)
                else -> out.append('?')
            }
        }
        return out.toString()
    }

    /** The lines of [text] in a column of [width]; a word longer than the column is cut. */
    fun wrap(text: String, size: Float, width: Float): List<String> {
        val lines = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            var line: String? = null
            for (word in paragraph.split(' ')) {
                val joined = if (line == null) word else "$line $word"
                if (of(joined, size) <= width) {
                    line = joined
                    continue
                }
                if (!line.isNullOrEmpty()) lines += line
                var rest = word
                while (rest.length > 1 && of(rest, size) > width) {
                    var cut = rest.offsetByCodePoints(0, 1)
                    while (cut < rest.length && of(rest.substring(0, rest.offsetByCodePoints(cut, 1)), size) <= width) {
                        cut = rest.offsetByCodePoints(cut, 1)
                    }
                    if (cut >= rest.length) break
                    lines += rest.substring(0, cut)
                    rest = rest.substring(cut)
                }
                line = rest
            }
            lines += line.orEmpty()
        }
        return lines
    }
}

/** How a text box is set, the same on the screen and in the file. All in points. */
object TextSet {
    const val PAD_X = 3f
    const val PAD_Y = 2f
    /** The height of a line and the place of its base line, in sizes of the letters. */
    const val LINE = 1.375f
    const val BASE = 1.02f

    fun height(lines: Int, size: Float) = lines.coerceAtLeast(1) * size * LINE + 2 * PAD_Y
}

/** The text box with the height its text needs: it keeps its width and grows downwards as seen. */
fun TextBox.fitted(shape: PageShape, widths: FontWidths): TextBox {
    val seen = area.turned(shape.width, shape.height, turn)
    val lines = widths.wrap(widths.clean(text), size, seen.width - 2 * TextSet.PAD_X)
    val fit = Box(seen.left, seen.top, seen.right, seen.top + TextSet.height(lines.size, size))
    return copy(area = fit.unturned(shape.width, shape.height, turn))
}

/** A note's pin is a square of this side, in points. */
const val PIN = 20f
