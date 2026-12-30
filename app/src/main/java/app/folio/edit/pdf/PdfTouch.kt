package app.folio.edit.pdf

import androidx.compose.ui.geometry.Offset
import app.folio.R
import app.folio.edit.DragHandler
import kotlin.math.hypot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/* What one finger does on the pages: a tap, or a drag that draws instead of scrolling. */

/** How close to a mark a finger has to come, in pixels for one point of the page. */
private fun PdfEditor.slack(place: Place) = 24f / (view?.scale(place.index) ?: 1f)

private fun distance(p: Pt, a: Pt, b: Pt): Float {
    val dx = b.x - a.x
    val dy = b.y - a.y
    val long = dx * dx + dy * dy
    val along = if (long == 0f) 0f else (((p.x - a.x) * dx + (p.y - a.y) * dy) / long).coerceIn(0f, 1f)
    return hypot(p.x - a.x - along * dx, p.y - a.y - along * dy)
}

internal fun hits(mark: PdfMark, p: Pt, slack: Float): Boolean = when (mark) {
    is TextMark -> mark.quads.any { it.contains(p, slack / 2) }
    is Ink -> mark.strokes.any { line ->
        val near = mark.width / 2 + slack
        if (line.size == 1) distance(p, line[0], line[0]) <= near else (1 until line.size).any { distance(p, line[it - 1], line[it]) <= near }
    }
    is TextBox -> mark.area.contains(p, slack / 2)
    is Note -> hypot(p.x - mark.at.x, p.y - mark.at.y) <= PIN / 2 + slack / 2
    is Signature -> mark.area.contains(p, slack / 2)
}

/** The uppermost mark under the finger. */
internal fun PdfEditor.markAt(place: Place): PdfMark? {
    val slack = slack(place)
    return model.marks.lastOrNull { it.page == place.ref.id && hits(it, place.point, slack) }
}

/** The uppermost box, note or signature under the finger: what can be chosen and moved. */
private fun PdfEditor.objectAt(place: Place): PdfMark? {
    val slack = slack(place)
    return model.marks.lastOrNull {
        (it is TextBox || it is Note || it is Signature) && it.page == place.ref.id && hits(it, place.point, slack / 2)
    }
}

internal fun tapOn(editor: PdfEditor, at: Offset) {
    val typed = editor.typing != null
    editor.finishTyping()
    val place = editor.place(at)
    if (place == null) {
        editor.selected = null
        return
    }
    if (editor.tool == Tool.ERASER) {
        editor.markAt(place)?.let { editor.erase(setOf(it.id)) }
        return
    }
    val hit = editor.objectAt(place)
    if (hit != null) {
        // A second tap on the words opens them
        if (editor.selected == hit.id && hit !is Signature) editor.startTyping(hit.id) else editor.selected = hit.id
        return
    }
    val field = editor.fieldAt(place)
    if (field >= 0) {
        editor.selected = null
        editor.fill(field)
        return
    }
    // A tap beside something chosen or typed only lets it go
    if (editor.selected != null || typed) {
        editor.selected = null
        return
    }
    when (editor.tool) {
        Tool.TEXT, Tool.NOTE -> editor.newWords(place)
        Tool.PEN -> editor.change(AddMarks(listOf(Ink(editor.newId(), place.ref.id, listOf(listOf(place.point)), editor.penColor, editor.penWidth))))
        else -> Unit
    }
}

/** Null: one finger scrolls. */
internal fun dragOn(editor: PdfEditor, at: Offset): DragHandler? {
    val place = editor.place(at) ?: return null
    if (editor.tool != Tool.ERASER) editor.objectAt(place)?.let { return Move(editor, it, place) }
    return when (editor.tool) {
        Tool.MARKER -> MarkText(editor, place)
        Tool.PEN -> Draw(editor, place)
        Tool.ERASER -> Erase(editor, place)
        else -> null
    }
}

internal fun PdfEditor.erase(ids: Set<Int>) {
    if (ids.isEmpty()) return
    change(RemoveMarks(ids))
    state.say(string(R.string.pdf_erased), undo = true)
}

private class Draw(private val editor: PdfEditor, private val from: Place) : DragHandler {
    private val points = arrayListOf(from.point)
    private val id = editor.newId()
    private var mark: Ink? = null

    override fun move(at: Offset) {
        editor.finishTyping()
        editor.selected = null
        val point = editor.place(at, from.index)?.point ?: return
        // Points closer than this cannot be told apart on paper
        val last = points.last()
        if (hypot(point.x - last.x, point.y - last.y) < .6f) return
        points += point
        mark = Ink(id, from.ref.id, listOf(points.toList()), editor.penColor, editor.penWidth)
        editor.live = mark
    }

    override fun end() {
        mark?.let { editor.change(AddMarks(listOf(it))) }
        editor.live = null
    }

    override fun cancel() {
        editor.live = null
    }
}

/** The marker follows the text: the engine says which lines lie between the two ends of the drag. */
private class MarkText(private val editor: PdfEditor, private val from: Place) : DragHandler {
    private val id = editor.newId()
    private var mark: TextMark? = null
    private var asking: Job? = null
    private var moved = false

    override fun move(at: Offset) {
        val to = editor.place(at, from.index) ?: return
        val document = editor.shown?.document ?: return
        val start = editor.onShown(from)
        val stop = editor.onShown(to)
        editor.finishTyping()
        editor.selected = null
        moved = true
        asking?.cancel()
        asking = editor.scope.launch {
            val found = try {
                document.getSelectionBounds(from.index, start, stop)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            } ?: return@launch
            val shape = from.shape
            val quads = found.selectedContents.filterIsInstance<androidx.pdf.content.PdfPageTextContent>().flatMap { it.bounds }
                .filter { it.width() > 0 && it.height() > 0 }
                .map { Box(it.left, it.top, it.right, it.bottom).unturned(shape.width, shape.height, from.ref.turn) }
            if (quads.isEmpty()) return@launch
            val color = if (editor.kind == TextKind.HIGHLIGHT) editor.markerColor else editor.lineColor
            mark = TextMark(id, from.ref.id, editor.kind, quads, color, from.ref.turn)
            editor.live = mark
        }
    }

    override fun end() {
        val last = asking
        editor.scope.launch {
            last?.join()
            val made = mark
            if (made != null) {
                // The same words marked again the same way take the mark off
                val same = editor.model.marks.find { it is TextMark && it.page == made.page && it.kind == made.kind && it.quads == made.quads }
                editor.change(if (same != null) RemoveMarks(setOf(same.id)) else AddMarks(listOf(made)))
            } else if (moved) {
                editor.state.say(editor.string(R.string.pdf_no_text))
            }
            if (editor.live?.id == id) editor.live = null
        }
    }

    override fun cancel() {
        asking?.cancel()
        mark = null
        editor.live = null
    }
}

private class Erase(private val editor: PdfEditor, private val from: Place) : DragHandler {
    private var moved = false

    private fun touch(place: Place) {
        val found = editor.markAt(place) ?: return
        editor.erasing = editor.erasing + found.id
    }

    override fun move(at: Offset) {
        val place = editor.place(at, from.index) ?: return
        if (!moved) touch(from)
        moved = true
        touch(place)
    }

    override fun end() {
        editor.erase(editor.erasing)
        editor.erasing = emptySet()
    }

    override fun cancel() {
        editor.erasing = emptySet()
    }
}
