package app.folio.edit.pdf

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.edit.EditHint
import app.folio.edit.Palette
import app.folio.edit.ToolBar
import app.folio.edit.ToolButton
import app.folio.edit.ToolDock
import app.folio.ui.Icons
import app.folio.ui.Segments
import app.folio.ui.glass

/** The colours offered for what is put on a page; they lie on the document, whatever the theme of the app. */
internal object Inks {
    val marker = listOf(0xFFFFD96B.toInt(), 0xFFFFC08A.toInt(), 0xFFB5E3BF.toInt(), 0xFFF9BBCB.toInt())
    val lines = listOf(0xFFC03A2B.toInt(), 0xFF1F3FA8.toInt(), 0xFF1B1D20.toInt(), 0xFF1E7A46.toInt())
    val pen = listOf(0xFF1F3FA8.toInt(), 0xFF1B1D20.toInt(), 0xFFC03A2B.toInt(), 0xFF1E7A46.toInt())
    val markerNames = listOf(R.string.pdf_colour_yellow, R.string.pdf_colour_orange, R.string.pdf_colour_green, R.string.pdf_colour_pink)
    val lineNames = listOf(R.string.pdf_colour_red, R.string.pdf_colour_blue, R.string.pdf_colour_black, R.string.pdf_colour_green)
    val penNames = listOf(R.string.pdf_colour_blue, R.string.pdf_colour_black, R.string.pdf_colour_red, R.string.pdf_colour_green)

    /** The pen's three widths, in points of the page. */
    val widths = listOf(1.2f, 2.6f, 5.5f)
}

@Composable
internal fun PdfTools(editor: PdfEditor) {
    if (editor.locked) return
    ToolDock {
        EditHint("pdf", stringResource(R.string.pdf_hint))
        SubBar(editor)
        ToolBar { Drawing(editor) }
    }
}

/** A tool is taken up by a tap and put down by a second one; with none in hand one finger scrolls. */
@Composable
private fun Tool(editor: PdfEditor, tool: Tool, label: Int, icon: androidx.compose.ui.graphics.vector.ImageVector) =
    ToolButton(stringResource(label), icon = icon, caption = true, on = editor.tool == tool) {
        editor.tool = if (editor.tool == tool) null else tool
    }

@Composable
private fun Drawing(editor: PdfEditor) {
    Tool(editor, Tool.MARKER, R.string.pdf_marker, Icons.Marker)
    Tool(editor, Tool.PEN, R.string.pdf_pen, Icons.Pen)
    Tool(editor, Tool.ERASER, R.string.pdf_eraser, Icons.Eraser)
}

@Composable
private fun SubBar(editor: PdfEditor) {
    val shape = RoundedCornerShape(22.dp)
    val bar = Modifier.fillMaxWidth().glass(shape).padding(horizontal = 8.dp, vertical = 4.dp)
    when (editor.tool) {
        Tool.MARKER -> Row(bar, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val kinds = listOf(
                Triple(TextKind.HIGHLIGHT, Icons.Marker, R.string.pdf_highlight),
                Triple(TextKind.UNDERLINE, Icons.Underline, R.string.pdf_underline),
                Triple(TextKind.STRIKE, Icons.Strike, R.string.pdf_strike),
            )
            Segments(kinds.map { it.first }, editor.kind, Modifier.width(144.dp), { editor.kind = it }) { kind, ink ->
                val of = kinds.first { it.first == kind }
                Icon(of.second, stringResource(of.third), Modifier.size(20.dp), ink)
            }
            if (editor.kind == TextKind.HIGHLIGHT) {
                Colours(Inks.marker, Inks.markerNames, editor.markerColor, Modifier.weight(1f)) { editor.markerColor = it }
            } else {
                Colours(Inks.lines, Inks.lineNames, editor.lineColor, Modifier.weight(1f)) { editor.lineColor = it }
            }
        }
        Tool.PEN -> Row(bar, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            val names = listOf(R.string.pdf_thin, R.string.pdf_medium, R.string.pdf_thick)
            Segments(Inks.widths, editor.penWidth, Modifier.width(132.dp), { editor.penWidth = it }) { width, ink ->
                val name = stringResource(names[Inks.widths.indexOf(width)])
                Canvas(Modifier.size(20.dp).semantics { contentDescription = name }) {
                    drawCircle(ink, (2 + Inks.widths.indexOf(width) * 2.5f).dp.toPx())
                }
            }
            Colours(Inks.pen, Inks.penNames, editor.penColor, Modifier.weight(1f)) { editor.penColor = it }
        }
        else -> Unit
    }
}

@Composable
private fun Colours(colors: List<Int>, names: List<Int>, chosen: Int, modifier: Modifier, onChoose: (Int) -> Unit) {
    val words = names.map { stringResource(it) }
    Palette(colors.map(::Color), Color(chosen), { picked -> onChoose(colors.first { Color(it) == picked }) }, modifier, words)
}
