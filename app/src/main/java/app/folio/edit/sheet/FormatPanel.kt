package app.folio.edit.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.Palette
import app.folio.edit.Stepper
import app.folio.edit.ToolButton
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import app.folio.ui.Chip
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Type
import org.json.JSONArray
import org.json.JSONObject

/** The fills of the design, the first one takes the fill away. */
private val fills = listOf(
    Color.Transparent, Color(0xFFFFE7C2), Color(0xFFCFEBD6), Color(0xFFF9D5DC), Color(0xFFE1D6F7), Color(0xFFE1E5E8),
)
private val fillNames = listOf(
    R.string.sheet_no_fill, R.string.sheet_fill_sand, R.string.sheet_fill_green, R.string.sheet_fill_pink,
    R.string.sheet_fill_lilac, R.string.sheet_fill_grey,
)

private enum class Look(val title: Int, val command: String) {
    GENERAL(R.string.sheet_format_general, "NumberFormatStandard"),
    NUMBER(R.string.sheet_format_number, "NumberFormatDecimal"),
    MONEY(R.string.sheet_format_money, "NumberFormatCurrency"),
    PERCENT(R.string.sheet_format_percent, "NumberFormatPercent"),
    DATE(R.string.sheet_format_date, "NumberFormatDate"),
}

private val DATE = Regex("\\d{1,2}\\.\\d{1,2}\\.\\d{2,4}")

/**
 * The engine says which kind of format a cell has, not the code of it, and a sign written as plain words into a format
 * is no money to it: what the cell shows tells the rest.
 */
private fun look(shown: String, on: (String) -> Boolean): Look? = when {
    shown.endsWith('%') || on(Look.PERCENT.command) -> Look.PERCENT
    on(Look.MONEY.command) || listOf("₽", "₴", "$", "€", "£", "р.", "грн").any { it in shown } -> Look.MONEY
    on(Look.DATE.command) || DATE.matches(shown) -> Look.DATE
    shown.isEmpty() || numberOf(shown) == null || shown.any { it.isLetter() } -> null
    ',' in shown -> Look.NUMBER
    else -> Look.GENERAL
}

private fun decimals(shown: String): Int {
    val comma = shown.lastIndexOf(',')
    if (comma < 0) return 0
    var count = 0
    while (comma + 1 + count < shown.length && shown[comma + 1 + count].isDigit()) count++
    return count
}

/** «Все границы» and «Без границ» as the engine takes them: lines of a width, or of none. */
private fun borders(width: Int): Uno {
    fun typed(type: String, value: Any) = JSONObject().put("type", type).put("value", value)
    fun line() = typed(
        "com.sun.star.table.BorderLine2",
        JSONObject()
            .put("Color", typed("com.sun.star.util.Color", 0))
            .put("InnerLineWidth", typed("short", 0))
            .put("LineDistance", typed("short", 0))
            .put("LineStyle", typed("short", 0))
            .put("LineWidth", typed("unsigned long", width))
            .put("OuterLineWidth", typed("short", width)),
    )
    val none = typed("long", 0)
    val outer = JSONArray()
    repeat(4) { outer.put(line()) }
    repeat(5) { outer.put(none) }
    val inner = JSONArray().put(line()).put(line()).put(typed("short", 0)).put(typed("short", 127)).put(none)
    return Uno("SetBorderStyle", mapOf("OuterBorder" to UnoArg("[]any", outer), "InnerBorder" to UnoArg("[]any", inner)))
}

/** Number formats, letters and alignment, fill, borders and decimals, in the keyboard's place. */
@Composable
internal fun ColumnScope.FormatPanel(editor: SheetEditor) {
    val canvas = editor.canvas ?: return
    val shown = canvas.shown
    fun on(command: String) = canvas.state(".uno:$command") == "true"
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
        val now = look(shown, ::on).takeIf { !editor.sheet.ranged }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Look.entries.forEach { look ->
                Chip(stringResource(look.title), on = look == now) {
                    if (look == Look.MONEY) editor.money() else editor.format(Uno(look.command))
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            val each = Modifier.weight(1f).height(48.dp)
            val heavy = TextStyle(fontWeight = FontWeight.ExtraBold)
            ToolButton(stringResource(R.string.sheet_bold), each, glyph = "Ж", glyphStyle = heavy, on = on("Bold")) {
                editor.format(Uno("Bold"))
            }
            ToolButton(stringResource(R.string.sheet_align_left), each, Icons.AlignLeft, on = on("AlignLeft")) {
                editor.format(Uno("AlignLeft"))
            }
            ToolButton(stringResource(R.string.sheet_align_center), each, Icons.AlignCenter, on = on("AlignHorizontalCenter")) {
                editor.format(Uno("AlignHorizontalCenter"))
            }
            ToolButton(stringResource(R.string.sheet_align_right), each, Icons.AlignRight, on = on("AlignRight")) {
                editor.format(Uno("AlignRight"))
            }
            ToolButton(stringResource(R.string.sheet_wrap), each, Icons.Enter, on = on("WrapText")) { editor.format(Uno("WrapText")) }
            val merged = !editor.sheet.ranged && !editor.sheet.selection.single
            ToolButton(
                stringResource(R.string.sheet_merge_cells), each, Icons.Merge, on = merged,
                enabled = !editor.sheet.selection.single,
            ) { editor.toggleMerge() }
            ToolButton(stringResource(R.string.sheet_format_close), each, Icons.Down) { editor.ui.format = false }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            Text(stringResource(R.string.sheet_fill_colour), Modifier.width(62.dp), Folio.textDim, style = Type.small)
            val colour = canvas.state(".uno:BackgroundColor")?.toIntOrNull()
            val chosen = fills.drop(1).firstOrNull { it.toArgb() and 0xFFFFFF == colour }
                ?: Color.Transparent.takeIf { colour == -1 }
            Palette(
                fills, chosen,
                { picked ->
                    val value = if (picked == Color.Transparent) -1L else (picked.toArgb() and 0xFFFFFF).toLong()
                    editor.format(Uno("BackgroundColor", mapOf("BackgroundColor" to UnoArg.number(value))))
                },
                Modifier.weight(1f), fillNames.map { stringResource(it) },
            )
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
            Segment(stringResource(R.string.sheet_no_borders), Modifier.weight(1f)) { editor.format(borders(0)) }
            Segment(stringResource(R.string.sheet_all_borders), Modifier.weight(1f)) { editor.format(borders(THIN)) }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(stringResource(R.string.sheet_decimals), color = Folio.text, style = Type.body, fontSize = 14.sp)
            Stepper(
                decimals(shown).toString(),
                onLess = { editor.format(Uno("NumberFormatDecDecimals")) },
                onMore = { editor.format(Uno("NumberFormatIncDecimals")) },
            )
        }
    }
}

@Composable
private fun Segment(title: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier.height(48.dp).clip(shape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.fillMaxWidth().height(40.dp).clip(shape).background(Folio.surface).border(1.dp, Folio.line, shape),
            contentAlignment = Alignment.Center,
        ) { Text(title, color = Folio.text, style = Type.body, maxLines = 1) }
    }
}

/** A thin line, in hundredths of a millimetre, as the probe saw it written into the file. */
private const val THIN = 26
