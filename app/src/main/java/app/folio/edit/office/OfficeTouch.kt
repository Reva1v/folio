package app.folio.edit.office

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import app.folio.edit.DragHandler
import app.folio.exact.edit.DragKind
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.OfficeKind
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The usual touches: a tap puts the cursor or picks an object, a second one selects the word or opens the text of the
 * object, a long press selects a word and offers the menu, and a chosen object is dragged by its middle.
 */
open class OfficeTouch(protected val canvas: OfficeCanvasState) : OfficeGestures {
    private var after: Job? = null

    override fun tap(at: IntOffset, count: Int) {
        canvas.menu = false
        after?.cancel()
        val target = canvas.target
        val cell = canvas.cell?.area
        // A second tap would open a chart, and an open chart answers no command.
        val taps = if (count > 1 && target?.type == ObjectTarget.OLE) 1 else count
        canvas.tap(at, taps)
        when (canvas.kind) {
            OfficeKind.TEXT -> canvas.showKeyboard()
            // A cell is picked by the first tap and typed in by the next.
            OfficeKind.SHEET -> if (canvas.typing || taps > 1 || cell?.contains(at) == true) canvas.showKeyboard()
            OfficeKind.SLIDES -> Unit
        }
        after = canvas.scope.launch {
            delay(ANSWERED_MILLIS)
            // Where the kind of the object is not told, a chart shows itself by taking the second tap without a cursor.
            val picked = canvas.target ?: target
            if (taps > 1 && picked != null && picked.type == ObjectTarget.UNKNOWN && canvas.cursor == null) {
                delay(ANSWERED_MILLIS)
                if (canvas.cursor == null) {
                    canvas.key(OfficeKey.ESCAPE)
                    canvas.tap(at, 1)
                }
            }
            when (canvas.kind) {
                OfficeKind.TEXT -> if (canvas.target != null && canvas.cursor == null) canvas.hideKeyboard()
                OfficeKind.SHEET -> Unit
                OfficeKind.SLIDES -> if (canvas.cursor != null) canvas.showKeyboard() else canvas.hideKeyboard()
            }
        }
    }

    override fun hold(at: IntOffset) {
        after?.cancel()
        canvas.menu = false
        when {
            canvas.kind == OfficeKind.TEXT || canvas.cursor != null -> {
                canvas.tap(at, 2)
                canvas.showKeyboard()
            }
            else -> canvas.tap(at, 1)
        }
    }

    override fun holdMove(at: Offset) {
        // Only a selection is stretched: not an object, not a cell that was only picked.
        if (canvas.selection.isEmpty && canvas.cursor == null && canvas.kind != OfficeKind.SHEET) return
        canvas.loupe = at
        canvas.session.drag(DragKind.TEXT_END, canvas.toDocument(at))
        canvas.scrollAtEdge(at) { canvas.session.drag(DragKind.TEXT_END, canvas.toDocument(at)) }
    }

    override fun holdEnd() {
        canvas.stopEdge()
        canvas.loupe = null
        canvas.menu = canvas.target == null || canvas.cursor != null
        canvas.input.jumped()
    }

    override fun drag(start: Offset): DragHandler? = objectDrag(canvas, start)

    private companion object {
        /** By this time the engine has said what the tap did. */
        const val ANSWERED_MILLIS = 350L
    }
}
