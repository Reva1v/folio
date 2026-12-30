package app.folio.edit.word

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.ActionSheet
import app.folio.edit.Palette
import app.folio.edit.SheetAction
import app.folio.edit.Stepper
import app.folio.edit.ToolButton
import app.folio.ui.Chip
import app.folio.ui.EditSizes
import app.folio.ui.FieldBox
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.TextSegments
import app.folio.ui.Tone
import app.folio.ui.Type
import kotlin.math.roundToInt
import org.json.JSONException
import org.json.JSONObject

/** A colour of the palette and what the engine gets for it; -1 is the colour of the style, or no marker. */
private class Swatch(val rgb: Long, val shown: Color, val name: Int)

private fun swatch(rgb: Long, name: Int) = Swatch(rgb, Color(0xFF000000 or rgb), name)

private val inks = listOf(
    Swatch(-1, Color(0xFF1B1D20), R.string.word_colour_black),
    swatch(0xB3261E, R.string.word_colour_red),
    swatch(0xB85C00, R.string.word_colour_orange),
    swatch(0x1E7A46, R.string.word_colour_green),
    swatch(0x6A3FB5, R.string.word_colour_violet),
    swatch(0x6B727A, R.string.word_colour_grey),
)

private val markers = listOf(
    swatch(MARKER_YELLOW, R.string.word_highlight_yellow),
    swatch(0xFFC78F, R.string.word_colour_orange),
    swatch(0xBFE8C8, R.string.word_colour_green),
    swatch(0xFBC6D3, R.string.word_highlight_pink),
    swatch(0xDCCBFF, R.string.word_highlight_lilac),
)

// The panel «Формат»

@Composable
internal fun ColumnScope.FormatPanel(editor: WordEditor) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextSegments(
            listOf(false to stringResource(R.string.word_tab_text), true to stringResource(R.string.word_tab_paragraph)),
            editor.paragraphTab, Modifier.weight(1f),
        ) { editor.paragraphTab = it }
        IconButton(Icons.Keyboard, stringResource(R.string.word_format_close)) { editor.closePanel() }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
        if (editor.paragraphTab) ParagraphTab(editor) else TextTab(editor)
    }
}

@Composable
private fun TextTab(editor: WordEditor) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row {
            letters.forEach { letter ->
                ToolButton(
                    stringResource(letter.label), Modifier.width(EditSizes.touch), glyph = stringResource(letter.glyph),
                    glyphStyle = letter.style, on = editor.on(letter.command),
                ) { editor.run(letter.command) }
            }
        }
        // Empty while the selection has letters of several sizes.
        val size = editor.value("FontHeight").toFloatOrNull()
        Stepper(
            size?.let(::number) ?: "—",
            onLess = { size?.let { editor.size((it - 1).coerceAtLeast(MIN_POINTS)) } },
            onMore = { size?.let { editor.size((it + 1).coerceAtMost(MAX_POINTS)) } },
            canLess = size != null && size > MIN_POINTS, canMore = size != null && size < MAX_POINTS,
        )
    }
    val current = editor.value("CharFontName")
    val fonts = editor.fonts
    val listed = current.isEmpty() || fonts.any { it.name.equals(current, ignoreCase = true) }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!listed) item { Chip(current, true) {} }
        items(fonts) { font ->
            Box(Modifier.alpha(if (font.here) 1f else .45f)) {
                Chip(font.name, font.name.equals(current, ignoreCase = true)) { editor.font(font) }
            }
        }
    }
    Swatches(stringResource(R.string.word_colour), inks, editor.value("Color").toLongOrNull()) { editor.colour(it) }
    val none = Swatch(-1, Folio.surfaceStrong, R.string.word_highlight_none)
    Swatches(stringResource(R.string.word_highlight), listOf(none) + markers, editor.value("CharBackColor").toLongOrNull()) {
        editor.highlight(it)
    }
}

@Composable
private fun Swatches(title: String, swatches: List<Swatch>, value: Long?, onChoose: (Long) -> Unit) {
    val context = LocalContext.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(58.dp), Folio.textDim, style = Type.small, maxLines = 1)
        Palette(
            swatches.map { it.shown }, swatches.firstOrNull { it.rgb == value }?.shown,
            onChoose = { chosen -> swatches.firstOrNull { it.shown.toArgb() == chosen.toArgb() }?.let { onChoose(it.rgb) } },
            modifier = Modifier.weight(1f), names = swatches.map { context.getString(it.name) },
        )
    }
}

@Composable
private fun ParagraphTab(editor: WordEditor) {
    val context = LocalContext.current
    val current = editor.value("StyleApply")
    val chosen = if (current.isEmpty()) "" else WordStyles.label(context, current)
    val styles = editor.styles
    val listed = current.isEmpty() || styles.any { WordStyles.label(context, it) == chosen }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!listed) item { Chip(chosen, true) {} }
        items(styles) { name ->
            val label = WordStyles.label(context, name)
            Chip(label, label == chosen) { editor.style(name) }
        }
    }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        ParagraphTool(editor, "LeftPara", Icons.AlignLeft, R.string.word_align_left)
        ParagraphTool(editor, "CenterPara", Icons.AlignCenter, R.string.word_align_center)
        ParagraphTool(editor, "RightPara", Icons.AlignRight, R.string.word_align_right)
        ParagraphTool(editor, "JustifyPara", Icons.AlignJustify, R.string.word_align_justify)
        ParagraphTool(editor, "DefaultBullet", Icons.BulletList, R.string.word_bullets)
        ParagraphTool(editor, "DefaultNumbering", Icons.NumberList, R.string.word_numbers)
    }

    // The engine has only these three; a spacing such as 1,15 lights none of them.
    val spacing = when {
        editor.on("SpacePara1") -> 0
        editor.on("SpacePara15") -> 1
        editor.on("SpacePara2") -> 2
        else -> -1
    }
    val spacings = listOf("SpacePara1", "SpacePara15", "SpacePara2")
    StepperRow(
        stringResource(R.string.word_line_spacing), listOf("1", "1,5", "2").getOrElse(spacing) { "—" },
        canLess = spacing != 0, canMore = spacing != 2,
        onLess = { editor.run(spacings[if (spacing < 0) 0 else spacing - 1]) },
        onMore = { editor.run(spacings[if (spacing < 0) 1 else spacing + 1]) },
    )
    val level = indentLevel(editor.value("LeftRightParaMargin"))
    StepperRow(
        stringResource(R.string.word_indent), level?.toString() ?: "—",
        canLess = level != 0 && editor.enabled("DecrementIndent"), canMore = editor.enabled("IncrementIndent"),
        onLess = { editor.run("DecrementIndent") }, onMore = { editor.run("IncrementIndent") },
    )
}

@Composable
private fun ParagraphTool(editor: WordEditor, command: String, icon: ImageVector, label: Int) {
    ToolButton(stringResource(label), Modifier.width(EditSizes.touch), icon = icon, on = editor.on(command)) {
        editor.run(command)
    }
}

@Composable
private fun StepperRow(
    title: String, value: String, canLess: Boolean, canMore: Boolean, onLess: () -> Unit, onMore: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(title, color = Folio.text, style = Type.body)
        Stepper(value, onLess, onMore, canLess = canLess, canMore = canMore)
    }
}

/** How many steps of «Увеличить отступ» the left margin is, from «{"left":"0,5",…,"unit":"inch"}». */
private fun indentLevel(state: String): Int? {
    if (state.isEmpty()) return null
    return try {
        val margin = JSONObject(state)
        val left = margin.getString("left").replace(',', '.').toFloatOrNull() ?: return null
        // A step is the default tab stop, 1,25 cm.
        val step = when (margin.optString("unit")) {
            "cm" -> 1.25f
            "mm" -> 12.5f
            "point" -> 35.5f
            else -> .49f
        }
        (left / step).roundToInt().coerceAtLeast(0)
    } catch (_: JSONException) {
        null
    }
}

/** 11 and 13,5, as Word writes sizes in Russian. */
private fun number(value: Float): String =
    if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString().replace('.', ',')

private const val MIN_POINTS = 6f
private const val MAX_POINTS = 96f

// The panel «Вставить»

@Composable
internal fun ColumnScope.InsertPanel(editor: WordEditor) {
    Row(Modifier.padding(start = 2.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(stringResource(R.string.word_insert), Modifier.weight(1f), Folio.text, style = Type.medium)
        IconButton(Icons.Keyboard, stringResource(R.string.word_insert_close)) { editor.closePanel() }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InsertCard(Icons.Image, stringResource(R.string.word_picture), Modifier.weight(1f)) { editor.insertPicture() }
            InsertCard(Icons.Table, stringResource(R.string.word_table), Modifier.weight(1f)) { editor.askTable() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            InsertCard(Icons.Link, stringResource(R.string.word_link), Modifier.weight(1f)) { editor.askLink() }
            InsertCard(Icons.PageBreak, stringResource(R.string.word_page_break), Modifier.weight(1f)) {
                editor.insertPageBreak()
            }
        }
    }
}

@Composable
private fun InsertCard(icon: ImageVector, title: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.height(88.dp).clip(shape).background(Folio.surface).border(1.dp, Folio.line, shape)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        Arrangement.SpaceBetween,
    ) {
        Icon(icon, null, Modifier.size(24.dp), Folio.text)
        Text(title, color = Folio.text, style = Type.body, maxLines = 1)
    }
}

// Questions

@Composable
internal fun TableSheet(editor: WordEditor) {
    var rows by remember { mutableIntStateOf(3) }
    var columns by remember { mutableIntStateOf(3) }
    ActionSheet(
        stringResource(R.string.word_table),
        listOf(SheetAction(stringResource(R.string.word_table_insert), Tone.MAIN) { editor.insertTable(rows, columns) }),
        onDismiss = editor::dismiss, icon = Icons.Table,
    ) {
        Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
            StepperRow(
                stringResource(R.string.word_table_rows), rows.toString(), canLess = rows > 1, canMore = rows < MOST_ROWS,
                onLess = { rows-- }, onMore = { rows++ },
            )
            StepperRow(
                stringResource(R.string.word_table_columns), columns.toString(), canLess = columns > 1,
                canMore = columns < MOST_COLUMNS, onLess = { columns-- }, onMore = { columns++ },
            )
        }
    }
}

private const val MOST_ROWS = 50
private const val MOST_COLUMNS = 20

@Composable
internal fun LinkSheet(editor: WordEditor, chosen: String) {
    val text = rememberTextFieldState(chosen)
    val address = rememberTextFieldState()
    val insert = {
        linkAddress(address.text.toString())?.let { url ->
            editor.insertLink(text.text.toString().ifBlank { url.removePrefix("mailto:") }, url)
        }
        Unit
    }
    ActionSheet(
        stringResource(R.string.word_link),
        listOf(SheetAction(stringResource(R.string.word_link_insert), Tone.MAIN) { insert() }),
        onDismiss = editor::dismiss, icon = Icons.Link,
    ) {
        LinkField(stringResource(R.string.word_link_text), text, KeyboardType.Text)
        LinkField(stringResource(R.string.word_link_address), address, KeyboardType.Uri)
    }
}

@Composable
private fun LinkField(title: String, value: TextFieldState, keyboard: KeyboardType) {
    Text(title, Modifier.padding(top = 14.dp, bottom = 6.dp), Folio.textDim, style = Type.small)
    FieldBox(Modifier.fillMaxWidth()) {
        BasicTextField(
            value, Modifier.weight(1f), textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp),
            lineLimits = TextFieldLineLimits.SingleLine, cursorBrush = SolidColor(Folio.accentText),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        )
    }
}

/** What was typed as a link: «folio.app» is a page, «a@b.co» a letter. Null when there is nothing. */
private fun linkAddress(typed: String): String? {
    val address = typed.trim()
    return when {
        address.isEmpty() -> null
        "://" in address || address.startsWith("mailto:") || address.startsWith("tel:") -> address
        '@' in address && '/' !in address -> "mailto:$address"
        else -> "https://$address"
    }
}
