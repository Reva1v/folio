package app.folio.edit.text

import android.content.ClipboardManager
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import app.folio.edit.ContextAction
import app.folio.edit.ContextMenuBar
import app.folio.edit.overSelection

/**
 * The editing menu of the design in place of the system's floating toolbar. The system's action mode runs as usual,
 * with its handles, but with no items of its own.
 */
internal class SelectionMenu : ActionMode.Callback {
    private class Shown(val area: Rect, val actions: List<ContextAction>)

    var view: SourceView? = null
    private var mode: ActionMode? = null
    private var shown by mutableStateOf<Shown?>(null)

    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        this.mode = mode
        menu.clear()
        view?.post(::place)
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        menu.clear()
        view?.post(::place)
        return true
    }

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem) = false

    override fun onDestroyActionMode(mode: ActionMode) {
        if (this.mode === mode) this.mode = null
        shown = null
    }

    /** Closes the menu and the selection; false when there was none. */
    fun close(): Boolean {
        val open = mode ?: return false
        open.finish()
        return true
    }

    /** The selection moved or scrolled. */
    fun place() {
        val field = view ?: return
        val area = field.takeIf { mode != null }?.selectionArea()
        if (area == null) {
            shown = null
            return
        }
        val selected = field.selectionStart != field.selectionEnd
        val whole = minOf(field.selectionStart, field.selectionEnd) == 0 && maxOf(field.selectionStart, field.selectionEnd) == field.length()
        val clip = field.context.getSystemService(ClipboardManager::class.java)
        fun action(title: Int, id: Int, after: () -> Unit = {}) = ContextAction(field.context.getString(title)) {
            field.onTextContextMenuItem(id)
            after()
        }
        val actions = listOfNotNull(
            if (selected) action(android.R.string.cut, android.R.id.cut) else null,
            if (selected) action(android.R.string.copy, android.R.id.copy) { close() } else null,
            if (clip.hasPrimaryClip()) action(android.R.string.paste, android.R.id.paste) else null,
            if (!whole) action(android.R.string.selectAll, android.R.id.selectAll) else null,
        )
        shown = if (actions.isEmpty()) null else
            Shown(Rect(area.left.toFloat(), area.top.toFloat(), area.right.toFloat(), area.bottom.toFloat()), actions)
    }

    @Composable
    fun Bar() {
        val now = shown ?: return
        ContextMenuBar(now.actions, Modifier.overSelection(now.area, 0f))
    }
}
