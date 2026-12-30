package app.folio.edit.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.edit.ToolButton
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Type

/** The bottom of the Excel editor: the formula bar with the tools and the sheets, or a panel in the keyboard's place. */
@Composable
internal fun SheetTools(editor: SheetEditor) {
    val bar = editor.bar ?: return
    val sheet = editor.sheet
    val ui = editor.ui
    val sum = sheet.sum?.let { stringResource(R.string.sheet_sum, readable(it)) }
    val average = sheet.average?.let { stringResource(R.string.sheet_average, readable(it), sheet.numbers) }
    val summary = if (sheet.ranged && sum != null && sheet.numbers > 0) listOfNotNull(sum, average).joinToString("\n") else null
    SideEffect { bar.summary = summary }
    val panel: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? =
        if (ui.format && !bar.editing) {
            { FormatPanel(editor) }
        } else {
            null
        }
    FormulaDock(bar, other = panel) {
        if (panel == null) {
            if (!bar.editing) Tools(editor)
            // While a formula is typed, another sheet may be gone to for its cells.
            if (!bar.editing || bar.formulas.isFormula(bar.input.text)) Tabs(editor)
        }
    }
    SheetMenus(editor)
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(Folio.lineSoft))

@Composable
private fun Tools(editor: SheetEditor) {
    val ui = editor.ui
    Line()
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val each = Modifier.weight(1f).height(56.dp)
        ToolButton(stringResource(R.string.sheet_tool_format), each, Icons.Fill, caption = true) {
            ui.context = false
            ui.fill = false
            ui.format = true
        }
        ToolButton(stringResource(R.string.sheet_tool_insert), each, Icons.RowAdd, caption = true) {
            ui.context = false
            ui.menu = SheetMenu.INSERT
        }
        ToolButton(stringResource(R.string.sheet_tool_sum), each, Icons.Sigma, caption = true) { editor.autoSum() }
        ToolButton(stringResource(R.string.sheet_tool_fill), each, Icons.FillDown, caption = true, on = ui.fill) {
            ui.context = false
            ui.fill = !ui.fill
        }
        ToolButton(stringResource(R.string.sheet_tool_filter), each, Icons.Filter, caption = true) {
            ui.context = false
            ui.menu = SheetMenu.SORT
        }
    }
}

@Composable
private fun Tabs(editor: SheetEditor) {
    val canvas = editor.canvas ?: return
    Line()
    val scroll = rememberScrollState()
    Row(
        Modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 10.dp, vertical = 2.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
    ) {
        canvas.parts.forEachIndexed { index, part ->
            if (!part.visible) return@forEachIndexed
            val on = index == canvas.part
            Tab(part.name, on) {
                if (on) editor.openTab() else editor.turnTo(index)
            }
        }
        IconButton(Icons.Plus, stringResource(R.string.sheet_add)) { editor.addSheet() }
    }
}

/** The chip of a sheet; the one on screen shows that it opens its actions. */
@Composable
private fun Tab(name: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val ink = if (on) Folio.onAccent else Folio.text
    Box(
        Modifier.height(48.dp).clip(shape).clickable(role = Role.Tab, onClick = onClick).semantics { selected = on },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(36.dp).clip(shape).background(if (on) Folio.accent else Folio.surface)
                .border(1.dp, if (on) Color.Transparent else Folio.line, shape).padding(horizontal = 14.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            Text(name, color = ink, style = Type.body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
            if (on) Icon(Icons.Up, null, Modifier.size(16.dp), ink)
        }
    }
}

/** «2666,66666666667» of the engine as a person writes it: thousands apart, two decimals at most. */
internal fun readable(number: String): String {
    val value = number.replace(" ", "").replace(" ", "").replace(',', '.').toDoubleOrNull() ?: return number
    val format = java.text.NumberFormat.getNumberInstance(java.util.Locale("ru", "RU"))
    format.maximumFractionDigits = 2
    return format.format(value)
}
