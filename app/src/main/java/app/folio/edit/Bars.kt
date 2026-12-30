@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.folio.edit

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.ui.EditSizes
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Type
import app.folio.ui.glass
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The line under the name in the editing bar. */
enum class SaveState(val title: Int) {
    SAVED(R.string.edit_state_saved),
    DIRTY(R.string.edit_state_dirty),
    SAVING(R.string.edit_state_saving),
    FAILED(R.string.edit_state_failed),
    COPY(R.string.edit_state_copy),
    NEW(R.string.edit_state_new),
}

@Composable
fun SaveStateLine(state: SaveState, modifier: Modifier = Modifier) {
    val colors = Folio
    Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        val failed = state == SaveState.FAILED
        val dot = when (state) {
            SaveState.DIRTY -> colors.accent
            SaveState.FAILED -> colors.danger
            SaveState.SAVING -> colors.accentText
            else -> colors.saved
        }
        Canvas(Modifier.size(if (state == SaveState.SAVING) 11.dp else 8.dp)) {
            if (state == SaveState.SAVING) {
                drawArc(dot, 45f, 270f, false, style = Stroke(2.dp.toPx()))
            } else {
                drawCircle(dot)
            }
        }
        Text(stringResource(state.title), color = if (failed) colors.danger else colors.textDim, style = Type.small, maxLines = 1)
    }
}

/** «Готово», the name with the state, undo, redo, menu. */
@Composable
fun EditTopBar(
    name: String, state: SaveState, canUndo: Boolean, canRedo: Boolean,
    onDone: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onMenu: () -> Unit, modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(EditSizes.barRadius)
    Row(
        modifier.fillMaxWidth().height(58.dp).glass(shape).border(1.dp, Folio.accentLine, shape).padding(start = 5.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.height(48.dp).clip(RoundedCornerShape(17.dp)).clickable(role = Role.Button, onClick = onDone), contentAlignment = Alignment.Center) {
            Box(Modifier.height(42.dp).clip(RoundedCornerShape(17.dp)).background(Folio.accent).padding(horizontal = 15.dp), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.edit_done), color = Folio.onAccent, style = Type.body, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp, end = 6.dp)) {
            Text(name, color = Folio.text, style = Type.body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SaveStateLine(state)
        }
        History(Icons.Undo, stringResource(R.string.edit_undo), canUndo, onUndo)
        History(Icons.Redo, stringResource(R.string.edit_redo), canRedo, onRedo)
        IconButton(Icons.More, stringResource(R.string.edit_menu), onClick = onMenu)
    }
}

@Composable
private fun History(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.size(48.dp).alpha(if (enabled) 1f else .36f).clip(RoundedCornerShape(16.dp))
        .clickable(enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, Modifier.size(24.dp), Folio.text) }

/**
 * The glass row of tools. Every child gets the same width, 48 dp at least; more than fit are scrolled. Put
 * [ToolButton]s here.
 */
@Composable
fun ToolBar(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(
        modifier.fillMaxWidth().heightIn(min = EditSizes.toolBar).glass(RoundedCornerShape(EditSizes.barRadius)).padding(4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val width = constraints.maxWidth
        val least = with(LocalDensity.current) { EditSizes.touch.roundToPx() }
        Layout(content, Modifier.horizontalScroll(rememberScrollState())) { measurables, limits ->
            val each = if (measurables.isEmpty()) 0 else maxOf(least, width / measurables.size)
            val placed = measurables.map { it.measure(Constraints(each, each, 0, limits.maxHeight)) }
            val height = placed.maxOfOrNull { it.height } ?: 0
            layout(maxOf(width, each * placed.size), height) {
                placed.forEachIndexed { i, child -> child.placeRelative(i * each, (height - child.height) / 2) }
            }
        }
    }
}

/**
 * One tool: an [icon], or a [glyph] such as «Ж», with [label] under it when [caption] is set. [label] is always what
 * TalkBack reads.
 */
@Composable
fun ToolButton(
    label: String, modifier: Modifier = Modifier, icon: ImageVector? = null, glyph: String? = null, caption: Boolean = false,
    on: Boolean = false, enabled: Boolean = true, danger: Boolean = false, glyphStyle: TextStyle = TextStyle.Default, onClick: () -> Unit,
) {
    val colors = Folio
    val ink = when {
        danger -> colors.danger
        on -> colors.accentText
        else -> colors.text
    }
    Column(
        modifier.height(EditSizes.tool).alpha(if (enabled) 1f else .36f).clip(RoundedCornerShape(16.dp))
            .background(if (on) colors.accentSoft else colors.accentSoft.copy(alpha = 0f))
            .clickable(enabled, role = Role.Button, onClick = onClick)
            .semantics {
                selected = on
                if (!caption) contentDescription = label
            },
        Arrangement.spacedBy(2.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(24.dp), ink)
        if (glyph != null) {
            Text(glyph, color = ink, style = Type.body.copy(fontSize = 19.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold).merge(glyphStyle), maxLines = 1)
        }
        if (caption) Text(label, color = ink, style = Type.small, fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1)
    }
}

/** The height of the keyboard when it was last seen, so that a panel takes exactly its place. */
private var keyboardPixels by mutableIntStateOf(0)

@Composable
private fun panelPixels(): Int {
    val least = with(LocalDensity.current) { 200.dp.roundToPx() }
    val usual = with(LocalDensity.current) { EditSizes.panel.roundToPx() }
    return keyboardPixels.takeIf { it > least } ?: usual
}

/** A sheet in the keyboard's place, of the keyboard's height. Content that may not fit scrolls itself. */
@Composable
fun ToolPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val height = with(LocalDensity.current) { panelPixels().toDp() }
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(
        modifier.fillMaxWidth().height(height).clip(shape).background(Folio.sheet).border(1.dp, Folio.line, shape)
            .navigationBarsPadding().padding(start = 14.dp, end = 14.dp, top = 10.dp),
        Arrangement.spacedBy(4.dp), content = content,
    )
}

/**
 * What an editor's Tools() is made of: [bars] stand above the keyboard, and [panel], when not null, takes the
 * keyboard's place (hide the keyboard when you open one). The bars stay still while one turns into the other.
 */
@Composable
fun ToolDock(modifier: Modifier = Modifier, panel: (@Composable ColumnScope.() -> Unit)? = null, bars: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val ime = WindowInsets.ime
    val target = WindowInsets.imeAnimationTarget
    val keyboard = ime.getBottom(density)
    val navigation = WindowInsets.navigationBars.getBottom(density)
    val open = panel != null
    var held by remember { mutableStateOf(false) }
    if (keyboard > 0 && keyboard == target.getBottom(density)) keyboardPixels = keyboard
    LaunchedEffect(open) {
        if (open) {
            held = true
        } else if (held) {
            // The keyboard asked for in place of the panel is not there yet
            delay(250)
            snapshotFlow { ime.getBottom(density) >= target.getBottom(density) }.first { it }
            held = false
        }
    }
    val tall = panelPixels()
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = EditSizes.gap), Arrangement.spacedBy(EditSizes.gap), content = bars)
        val below = when {
            open -> tall
            held -> maxOf(keyboard, tall)
            else -> maxOf(keyboard, navigation)
        }
        Box(Modifier.fillMaxWidth().padding(top = EditSizes.gap).height(with(density) { below.toDp() }), contentAlignment = Alignment.BottomCenter) {
            if (panel != null) ToolPanel(content = panel)
        }
    }
}

/** The short words shown the first time an editor opens. [key] names the editor: «text», «pdf»… */
@Composable
fun EditHint(key: String, text: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val seen = remember { context.getSharedPreferences("edit_hints", Context.MODE_PRIVATE) }
    var show by remember(key) { mutableStateOf(!seen.getBoolean(key, false)) }
    if (!show) return
    Column(modifier.fillMaxWidth().glass(RoundedCornerShape(EditSizes.barRadius)).padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 6.dp)) {
        Text(text, Modifier.padding(end = 10.dp), Folio.text, style = Type.body)
        Box(
            Modifier.align(Alignment.End).height(48.dp).clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button) {
                seen.edit().putBoolean(key, true).apply()
                show = false
            }.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) { Text(stringResource(R.string.edit_got_it), color = Folio.accentText, style = Type.body, fontWeight = FontWeight.SemiBold) }
    }
}
