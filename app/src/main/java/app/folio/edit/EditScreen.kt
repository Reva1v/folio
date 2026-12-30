package app.folio.edit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.ui.EditSizes
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Motion
import app.folio.ui.Type
import app.folio.ui.glass
import kotlinx.coroutines.delay

private const val SLOW_MILLIS = 400L

/** The editor's document under the editing bar, with the editor's tools at the bottom. */
@Composable
fun EditScreen(session: EditSession, night: Boolean, onNight: (Boolean) -> Unit) {
    val editor = session.editor
    val density = LocalDensity.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var menu by remember { mutableStateOf(false) }
    var tools by remember { mutableIntStateOf(0) }

    LaunchedEffect(session.saving, session.sheet != null) {
        if (session.saving || session.sheet != null) {
            menu = false
            focus.clearFocus()
            keyboard?.hide()
        }
    }
    BackHandler { if (menu) menu = false else session.back() }

    Box(Modifier.fillMaxSize().background(Folio.docBg)) {
        val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() } + 74.dp
        val bottom = with(density) { maxOf(tools, WindowInsets.navigationBars.getBottom(this)).toDp() }
        val across = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)
        val sides = Modifier.windowInsetsPadding(across)
        val cut = across.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val room = PaddingValues(cut.calculateStartPadding(direction), top, cut.calculateEndPadding(direction), bottom)
        if (editor == null || editor.state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Folio.accentText) }
        } else {
            key(editor) {
                editor.Document(room, night, Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomCenter).then(sides).fillMaxWidth().onSizeChanged { tools = it.height }) { editor.Tools() }
            }
        }

        EditTopBar(
            session.name, session.state,
            canUndo = editor?.state?.canUndo == true && !session.saving, canRedo = editor?.state?.canRedo == true && !session.saving,
            onDone = session::done, onUndo = { editor?.commit(); editor?.undo() }, onRedo = { editor?.commit(); editor?.redo() }, onMenu = { menu = editor != null },
            modifier = Modifier.align(Alignment.TopCenter).then(sides).statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
        )

        val message = editor?.state?.message
        // «Отменить» takes back the latest change: once that is not the one the message names, the message goes.
        if (editor != null && message != null && (!message.undo || message.revision == editor.state.revision)) {
            LaunchedEffect(message) {
                delay(Motion.TOAST_STAYS.toLong())
                if (editor.state.message === message) editor.state.message = null
            }
            val undo = {
                editor.state.message = null
                // As the button at the top: what is still being typed goes in first, and is then the latest change.
                editor.commit()
                if (editor.state.revision == message.revision) editor.undo()
            }
            UndoMessage(
                message.text, if (message.undo) undo else null,
                Modifier.align(Alignment.BottomCenter).then(sides).padding(start = 16.dp, end = 16.dp, bottom = bottom + EditSizes.gap),
            )
        }

        // Nothing is touched while the file is being written, nor while an action of several steps runs
        val busy = (editor?.state?.busy ?: 0) > 0
        if (session.saving || busy) {
            // Most actions are over before the eye would see the wheel.
            var slow by remember { mutableStateOf(false) }
            LaunchedEffect(busy) {
                slow = false
                if (busy) {
                    delay(SLOW_MILLIS)
                    slow = true
                }
            }
            Box(
                Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                },
                contentAlignment = Alignment.Center,
            ) {
                if (slow) CircularProgressIndicator(color = Folio.accentText)
            }
        }

        if (menu && editor != null) {
            Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { menu = false })
            Column(
                Modifier.align(Alignment.TopEnd).then(sides).statusBarsPadding().padding(top = 72.dp, end = 8.dp)
                    .width(264.dp).glass(RoundedCornerShape(22.dp)).padding(6.dp),
                Arrangement.spacedBy(2.dp),
            ) {
                fun chosen(run: () -> Unit) {
                    menu = false
                    run()
                }
                editor.menu().forEach { item -> MenuRow(item.icon, stringResource(item.title), item.danger) { chosen(item.run) } }
                MenuRow(Icons.Duplicate, stringResource(R.string.edit_save_copy)) { chosen(session::askCopy) }
                MenuRow(Icons.Moon, stringResource(if (night) R.string.edit_day_sheet else R.string.edit_night_sheet)) { chosen { onNight(!night) } }
                MenuRow(Icons.File, stringResource(R.string.edit_properties)) { chosen { session.sheet = EditSheet.Properties } }
            }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) Folio.danger else Folio.text
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), ink)
        Text(title, color = ink, style = Type.body)
    }
}
