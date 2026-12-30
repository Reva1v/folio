package app.folio.edit.sheet

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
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
    // A range too large to count its numbers shows the two the engine gives.
    val average = sheet.average?.let {
        if (sheet.numbers > 0) stringResource(R.string.sheet_average, readable(it), sheet.numbers)
        else stringResource(R.string.sheet_average_only, readable(it))
    }
    val land = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val lines = if (land) "  ·  " else "\n"
    val summary = if (sheet.ranged && average != null) listOfNotNull(sum, average).joinToString(lines) else null
    val beside = land && (bar.editing && bar.numberPad || ui.format && !bar.editing)
    SideEffect {
        bar.summary = summary
        ui.sidePanel = beside
    }
    val panel: (@Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)? =
        if (ui.format && !bar.editing) {
            { FormatPanel(editor) }
        } else {
            null
        }
    // On a screen on its side the tools and the sheet's name end the bar, and only a typed formula brings the tabs.
    FormulaDock(bar, other = panel, side = land, tail = { if (land && panel == null) Short(editor) }) {
        if (panel == null) {
            if (!bar.editing && !land) Tools(editor)
            // While a formula is typed, another sheet may be gone to for its cells.
            if (!bar.editing && !land || bar.editing && bar.formulas.isFormula(bar.input.text)) Tabs(editor)
        }
    }
    SheetMenus(editor)
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(Folio.lineSoft))

@Composable
private fun Tools(editor: SheetEditor) {
    Line()
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        ToolRow(editor, Modifier.weight(1f).height(56.dp), caption = true)
    }
}

/** The sheet's name with its actions and the tools as icons, at the end of the bar of a screen on its side. */
@Composable
private fun Short(editor: SheetEditor) {
    val canvas = editor.canvas ?: return
    val name = canvas.parts.getOrNull(canvas.part)?.name ?: return
    Box(Modifier.widthIn(max = 160.dp)) { Tab(name, on = false, up = true) { editor.openTab() } }
    ToolRow(editor, Modifier.size(48.dp), caption = false)
}

@Composable
private fun ToolRow(editor: SheetEditor, each: Modifier, caption: Boolean) {
    val ui = editor.ui
    ToolButton(stringResource(R.string.sheet_tool_format), each, Icons.Fill, caption = caption) {
        ui.context = false
        ui.fill = false
        ui.format = true
    }
    ToolButton(stringResource(R.string.sheet_tool_insert), each, Icons.RowAdd, caption = caption) {
        ui.context = false
        ui.menu = SheetMenu.INSERT
    }
    ToolButton(stringResource(R.string.sheet_tool_sum), each, Icons.Sigma, caption = caption) { editor.autoSum() }
    ToolButton(stringResource(R.string.sheet_tool_fill), each, Icons.FillDown, caption = caption, on = ui.fill) {
        ui.context = false
        ui.fill = !ui.fill
    }
    ToolButton(stringResource(R.string.sheet_tool_filter), each, Icons.Filter, caption = caption) {
        ui.context = false
        ui.menu = SheetMenu.SORT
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
private fun Tab(name: String, on: Boolean, up: Boolean = on, onClick: () -> Unit) {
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
            Text(
                name, Modifier.weight(1f, fill = false), ink, style = Type.body,
                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (up) Icon(Icons.Up, null, Modifier.size(16.dp), ink)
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
