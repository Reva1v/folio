package app.folio.edit.word

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import app.folio.R
import app.folio.edit.ToolBar
import app.folio.edit.ToolButton
import app.folio.edit.office.OfficeCanvasState
import app.folio.ui.Icons

/** The yellow of the marker in the tool bar. */
internal const val MARKER_YELLOW = 0xFFE08AL

/** A letter of a tool that shows what it does. */
internal class Letter(val command: String, val label: Int, val glyph: Int, val style: TextStyle)

internal val letters = listOf(
    Letter("Bold", R.string.word_bold, R.string.word_bold_glyph, TextStyle(fontWeight = FontWeight.ExtraBold)),
    Letter(
        "Italic", R.string.word_italic, R.string.word_italic_glyph,
        TextStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif),
    ),
    Letter(
        "Underline", R.string.word_underline, R.string.word_underline_glyph,
        TextStyle(textDecoration = TextDecoration.Underline),
    ),
    Letter(
        "Strikeout", R.string.word_strikeout, R.string.word_strikeout_glyph,
        TextStyle(textDecoration = TextDecoration.LineThrough),
    ),
)

/** The tools above the keyboard: those of text, or those of a table while the cursor is in one. */
@Composable
internal fun WordToolBar(editor: WordEditor, canvas: OfficeCanvasState, keyboard: Boolean) {
    val table = editor.inTable
    ToolBar {
        if (table) {
            TableTools(editor)
        } else {
            letters.take(3).forEach { LetterTool(editor, it) }
            ToolButton(stringResource(R.string.word_marker), icon = Icons.Marker, on = editor.marked) {
                editor.highlight(if (editor.marked) -1 else MARKER_YELLOW)
            }
            ToolButton(stringResource(R.string.word_list), icon = Icons.BulletList, on = editor.on("DefaultBullet")) {
                editor.run("DefaultBullet")
            }
            ToolButton(
                stringResource(R.string.word_insert), icon = Icons.Plus, on = editor.panel == WordPanel.INSERT,
            ) { editor.togglePanel(WordPanel.INSERT) }
        }
        ToolButton(
            stringResource(R.string.word_format), glyph = stringResource(R.string.word_format_glyph),
            on = editor.panel == WordPanel.FORMAT,
        ) { editor.togglePanel(WordPanel.FORMAT) }
        if (!table) {
            val up = keyboard && editor.panel == WordPanel.NONE
            ToolButton(
                stringResource(if (up) R.string.office_keyboard_hide else R.string.office_keyboard_show),
                icon = if (up) Icons.KeyboardHide else Icons.Keyboard,
            ) { if (up) canvas.hideKeyboard() else editor.closePanel() }
        }
    }
}

@Composable
private fun LetterTool(editor: WordEditor, letter: Letter) {
    ToolButton(
        stringResource(letter.label), glyph = stringResource(letter.glyph), glyphStyle = letter.style,
        on = editor.on(letter.command),
    ) { editor.run(letter.command) }
}

@Composable
private fun TableTools(editor: WordEditor) {
    ToolButton(
        stringResource(R.string.word_row_add_short), icon = Icons.RowAdd, caption = true,
    ) { editor.run("InsertRowsAfter") }
    ToolButton(
        stringResource(R.string.word_column_add_short), icon = Icons.ColumnAdd, caption = true,
    ) { editor.run("InsertColumnsAfter") }
    ToolButton(
        stringResource(R.string.word_row_delete_short), icon = Icons.RowDelete, caption = true, danger = true,
    ) { editor.delete("DeleteRows", R.string.word_row_deleted) }
    ToolButton(
        stringResource(R.string.word_column_delete_short), icon = Icons.ColumnDelete, caption = true, danger = true,
    ) { editor.delete("DeleteColumns", R.string.word_column_deleted) }
    ToolButton(
        stringResource(R.string.word_table_delete_short), icon = Icons.Trash, caption = true, danger = true,
    ) { editor.delete("DeleteTable", R.string.word_table_deleted) }
}
