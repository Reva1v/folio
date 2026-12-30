package app.folio.edit.office

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntRect
import app.folio.R
import app.folio.edit.ContextAction
import app.folio.edit.ContextMenuBar
import app.folio.edit.DragHandler
import app.folio.edit.Loupe
import app.folio.edit.SelectionHandle
import app.folio.edit.overSelection
import app.folio.exact.edit.DragKind
import app.folio.exact.edit.OfficeKind
import kotlinx.coroutines.launch

/** What lies over the document and takes touches of its own. [picture] draws the document, for the loupe. */
@Composable
internal fun OfficeOverlay(canvas: OfficeCanvasState, night: Boolean, picture: DrawScope.() -> Unit) {
    // The box itself takes no touches: they reach the document under it.
    Box(Modifier.fillMaxSize()) {
        ObjectOverlay(canvas)
        Handles(canvas)
        Menu(canvas)
        val at = canvas.loupe
        if (at != null) Loupe(at, paperColour(night), content = picture)
    }
}

@Composable
private fun Handles(canvas: OfficeCanvasState) {
    if (canvas.kind == OfficeKind.SHEET && !canvas.drawsCell) return
    val selection = canvas.selection
    val start = selection.start ?: return
    val end = selection.end ?: return
    if (selection.isEmpty || !canvas.handles) return
    key(DragKind.TEXT_START) { Handle(canvas, DragKind.TEXT_START, start) }
    key(DragKind.TEXT_END) { Handle(canvas, DragKind.TEXT_END, end) }
}

@Composable
private fun Handle(canvas: OfficeCanvasState, kind: DragKind, at: IntRect) {
    val box = canvas.toScreen(at)
    SelectionHandle(box.topLeft, box.height, grab = { HandleDrag(canvas, kind) })
}

private class HandleDrag(private val canvas: OfficeCanvasState, private val kind: DragKind) : DragHandler {
    override fun move(at: Offset) {
        canvas.dragging = true
        canvas.menu = false
        canvas.loupe = at
        canvas.session.drag(kind, canvas.toDocument(at))
        canvas.scrollAtEdge(at) { canvas.session.drag(kind, canvas.toDocument(at)) }
    }

    override fun end() {
        canvas.stopEdge()
        canvas.loupe = null
        canvas.dragging = false
        canvas.menu = true
        canvas.input.jumped()
    }

    override fun cancel() = end()
}

/** «Вырезать · Копировать · Вставить» over the selection, or over the cursor after a long press. */
@Composable
private fun Menu(canvas: OfficeCanvasState) {
    if (!canvas.menu || canvas.held || canvas.speed != 0f || canvas.loupe != null) return
    val selection = canvas.selection
    val sheet = canvas.kind == OfficeKind.SHEET
    val area = if (!selection.isEmpty) {
        var left = selection.areas.first().left
        var top = selection.areas.first().top
        var right = selection.areas.first().right
        var bottom = selection.areas.first().bottom
        for (it in selection.areas) {
            left = minOf(left, it.left)
            top = minOf(top, it.top)
            right = maxOf(right, it.right)
            bottom = maxOf(bottom, it.bottom)
        }
        IntRect(left, top, right, bottom)
    } else {
        canvas.cursor ?: canvas.cell?.area?.takeIf { sheet } ?: return
    }
    val context = LocalContext.current
    val clipboard = remember(canvas) { OfficeClipboard(context, canvas) }
    val cut = stringResource(R.string.office_cut)
    val copy = stringResource(R.string.office_copy)
    val paste = stringResource(R.string.office_paste)
    val all = stringResource(R.string.office_select_all)
    fun run(action: suspend () -> Unit) {
        canvas.menu = false
        canvas.scope.launch { action() }
    }
    val actions = buildList {
        if (!selection.isEmpty || sheet) {
            add(ContextAction(cut) { run { clipboard.cut() } })
            add(ContextAction(copy) { run { clipboard.copy() } })
        }
        add(ContextAction(paste) { run { clipboard.paste() } })
        if (!sheet || canvas.cellOpen) {
            add(ContextAction(all) { canvas.scope.launch { clipboard.selectAll() } })
        }
    }
    ContextMenuBar(actions, Modifier.overSelection(canvas.toScreen(area), canvas.roomTop))
}
