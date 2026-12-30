package app.folio.edit.text

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import app.folio.edit.ContextAction
import app.folio.edit.ContextMenuBar
import app.folio.edit.overSelection
import kotlinx.coroutines.CompletableDeferred

/** The system's actions of a selection («Вырезать», «Копировать»…) on the editing menu of the design. */
private class Menu : TextContextMenuProvider {
    class Shown(val data: TextContextMenuDataProvider) : TextContextMenuSession {
        val closed = CompletableDeferred<Unit>()
        override fun close() {
            closed.complete(Unit)
        }
    }

    var shown by mutableStateOf<Shown?>(null)

    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        val session = Shown(dataProvider)
        shown = session
        try {
            session.closed.await()
        } finally {
            if (shown === session) shown = null
        }
    }
}

@Composable
internal fun SelectionMenu(modifier: Modifier, content: @Composable () -> Unit) {
    val menu = remember { Menu() }
    var place by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(modifier.onGloballyPositioned { place = it }, propagateMinConstraints = true) {
        CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides menu, content = content)
        val session = menu.shown
        val at = place
        if (session != null && at != null && at.isAttached) {
            val actions = session.data.data().components.filterIsInstance<TextContextMenuItem>()
                .map { item -> ContextAction(item.label) { item.onClick(session) } }
            if (actions.isNotEmpty()) {
                // The box gives its minimum size to the menu too; overSelection lets it go again
                ContextMenuBar(actions, Modifier.overSelection(session.data.contentBounds(at), 0f))
            }
        }
    }
}
