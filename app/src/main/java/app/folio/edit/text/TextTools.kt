@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.folio.edit.text

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.EditHint
import app.folio.edit.ToolBar
import app.folio.edit.ToolButton
import app.folio.edit.ToolDock
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.TextSegments
import app.folio.ui.glass

/**
 * Above the keyboard: the row of Markdown symbols. Without it: «Текст / Просмотр». Other files have no tools, the
 * dock still keeps the room of the keyboard.
 */
@Composable
internal fun TextTools(editor: TextEditor, markdown: Boolean) = ToolDock {
    EditHint("text", stringResource(R.string.edit_text_hint))
    if (!markdown) return@ToolDock
    if (WindowInsets.isImeVisible && editor.preview == null) Symbols(editor) else Modes(editor)
}

@Composable
private fun Symbols(editor: TextEditor) = ToolBar {
    ToolButton(stringResource(R.string.edit_text_heading), glyph = "#") { editor.change { markLines("# ") } }
    ToolButton(
        stringResource(R.string.edit_text_bold), glyph = stringResource(R.string.edit_text_bold_letter),
        glyphStyle = TextStyle(fontWeight = FontWeight.ExtraBold),
    ) { editor.change { wrap("**", "**") } }
    ToolButton(
        stringResource(R.string.edit_text_italic), glyph = stringResource(R.string.edit_text_italic_letter),
        glyphStyle = TextStyle(fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif),
    ) { editor.change { wrap("_", "_") } }
    ToolButton(stringResource(R.string.edit_text_list), glyph = "-") { editor.change { markLines("- ") } }
    ToolButton(stringResource(R.string.edit_text_task), glyph = "[ ]", glyphStyle = TextStyle(fontSize = 16.sp)) {
        editor.change { markLines("- [ ] ") }
    }
    ToolButton(stringResource(R.string.edit_text_quote), glyph = ">") { editor.change { markLines("> ") } }
    ToolButton(stringResource(R.string.edit_text_link), icon = Icons.Link) { editor.change { wrap("[", "](https://)") } }
    ToolButton(stringResource(R.string.edit_text_preview), icon = Icons.Eye) { editor.showPreview() }
}

@Composable
private fun Modes(editor: TextEditor) = Row(
    Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
    Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
) {
    TextSegments(
        listOf(false to stringResource(R.string.edit_text_source), true to stringResource(R.string.edit_text_preview)),
        editor.preview != null, Modifier.weight(1f),
    ) { if (it) editor.showPreview() else editor.showText() }
    IconButton(Icons.Keyboard, stringResource(R.string.edit_text_keyboard)) { editor.showKeyboard() }
}
