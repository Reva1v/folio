package app.folio.edit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.ui.EditSizes
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Type
import app.folio.ui.glass
import kotlin.math.roundToInt

/** A row of colour swatches. [names] is what TalkBack reads; numbers without it. */
@Composable
fun Palette(colors: List<Color>, chosen: Color?, onChoose: (Color) -> Unit, modifier: Modifier = Modifier, names: List<String> = emptyList()) {
    Row(modifier.fillMaxWidth()) {
        colors.forEachIndexed { i, color ->
            val on = color == chosen
            val name = names.getOrNull(i) ?: stringResource(R.string.edit_colour, i + 1)
            Box(
                Modifier.weight(1f).height(EditSizes.touch).clip(RoundedCornerShape(14.dp))
                    .clickable(role = Role.RadioButton) { onChoose(color) }.semantics { contentDescription = name; selected = on },
                contentAlignment = Alignment.Center,
            ) {
                val ring = if (on) Modifier.border(2.dp, Folio.accentText, RoundedCornerShape(14.dp)).padding(4.dp) else Modifier
                Box(ring) {
                    Box(Modifier.size(30.dp).clip(RoundedCornerShape(11.dp)).background(color).border(1.dp, Folio.line, RoundedCornerShape(11.dp)))
                }
            }
        }
    }
}

/** «− 14 +»: a size, a spacing, an indent. */
@Composable
fun Stepper(value: String, onLess: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier, canLess: Boolean = true, canMore: Boolean = true) {
    val shape = RoundedCornerShape(13.dp)
    Box(modifier.height(EditSizes.touch), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().padding(vertical = 4.dp).clip(shape).background(Folio.surface).border(1.dp, Folio.line, shape))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(Icons.Minus, stringResource(R.string.edit_less), Modifier.alpha(if (canLess) 1f else .36f), small = true) { if (canLess) onLess() }
            Text(value, Modifier.widthIn(min = 34.dp), Folio.text, style = Type.body, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1)
            IconButton(Icons.Plus, stringResource(R.string.edit_more), Modifier.alpha(if (canMore) 1f else .36f), small = true) { if (canMore) onMore() }
        }
    }
}

class ContextAction(val title: String, val icon: ImageVector? = null, val run: () -> Unit)

/** The menu over a selection: «Вырезать · Копировать · Вставить». Place it with [overSelection]. */
@Composable
fun ContextMenuBar(actions: List<ContextAction>, modifier: Modifier = Modifier) {
    Row(
        modifier.height(52.dp).glass(RoundedCornerShape(18.dp)).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEach { action ->
            Row(
                Modifier.height(EditSizes.touch).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = action.run)
                    .padding(horizontal = 13.dp),
                Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
            ) {
                if (action.icon != null) Icon(action.icon, null, Modifier.size(20.dp), Folio.text)
                Text(action.title, color = Folio.text, style = Type.body, maxLines = 1)
            }
        }
    }
}

/**
 * For a child of a full-size box: centred above [area] (pixels of that box), or under it and its handles when less than
 * [minTop] would be left above.
 */
fun Modifier.overSelection(area: Rect, minTop: Float): Modifier = layout { measurable, limits ->
    val side = 8.dp.roundToPx()
    val placed = measurable.measure(limits.copy(minWidth = 0, minHeight = 0, maxWidth = (limits.maxWidth - 2 * side).coerceAtLeast(0)))
    val gap = 10.dp.toPx()
    var y = area.top - placed.height - gap
    if (y < minTop) y = area.bottom + EditSizes.handleDrop.toPx() + gap
    val top = y.roundToInt().coerceIn(0, (limits.maxHeight - placed.height).coerceAtLeast(0))
    layout(limits.maxWidth, limits.maxHeight) { placed.place((limits.maxWidth - placed.width) / 2, top) }
}

/** «Страница 3 удалена · Отменить». The shell shows the editor's messages with it; how long is the caller's business. */
@Composable
fun UndoMessage(text: String, onUndo: (() -> Unit)?, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).glass(RoundedCornerShape(18.dp)).padding(start = 18.dp, end = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Text(text, Modifier.weight(1f).padding(vertical = 8.dp), Folio.text, style = Type.body)
        if (onUndo != null) {
            Box(
                Modifier.height(EditSizes.touch).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = onUndo).padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) { Text(stringResource(R.string.edit_undo), color = Folio.accentText, style = Type.body, fontWeight = FontWeight.SemiBold) }
        }
    }
}
