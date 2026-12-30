package app.folio.edit.pdf

/*
 * What is being edited, without Android and without PdfBox. Places are points of a page from its top left corner, the page
 * standing as it did when the file was opened: turning a page later does not move anything on it.
 */

data class Pt(val x: Float, val y: Float)

data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top

    fun contains(p: Pt, slack: Float = 0f) = p.x >= left - slack && p.x <= right + slack && p.y >= top - slack && p.y <= bottom + slack

    companion object {
        /** The box with these two corners, whichever of them is which. */
        fun of(a: Pt, b: Pt) = Box(minOf(a.x, b.x), minOf(a.y, b.y), maxOf(a.x, b.x), maxOf(a.y, b.y))
    }
}

/** A page of the result: the [index]th page of [source] (0 is the file itself), turned by [turn] degrees clockwise. */
data class PdfPageRef(val id: Int, val source: Int, val index: Int, val turn: Int = 0)

/** Something put on the page with the id [page]. [id] is unique within one editing. */
sealed interface PdfMark {
    val id: Int
    val page: Int
}

enum class TextKind { HIGHLIGHT, UNDERLINE, STRIKE }

/** [turn] is how far the page was turned when the mark was made: its lines run across the page seen that way. */
data class TextMark(
    override val id: Int, override val page: Int, val kind: TextKind, val quads: List<Box>, val color: Int, val turn: Int = 0,
) : PdfMark

data class Ink(override val id: Int, override val page: Int, val strokes: List<List<Pt>>, val color: Int, val width: Float) : PdfMark

/** Words typed onto the page; they read upright when the page is turned by [turn]. */
data class TextBox(
    override val id: Int, override val page: Int, val area: Box, val text: String, val color: Int, val size: Float, val turn: Int = 0,
) : PdfMark

/** [at] is the middle of the pin. */
data class Note(override val id: Int, override val page: Int, val at: Pt, val text: String) : PdfMark

/**
 * The strokes of a signature in a frame of its own, 0..1 both ways. [ratio] is the frame's width over its height and
 * [line] the thickness as a part of the width.
 */
data class SignatureShape(val strokes: List<List<Pt>>, val ratio: Float, val line: Float)

data class Signature(
    override val id: Int, override val page: Int, val area: Box, val shape: SignatureShape, val color: Int, val turn: Int = 0,
) : PdfMark

/** [fields] holds only the form fields that were changed, by their full names. */
data class PdfModel(val pages: List<PdfPageRef>, val marks: List<PdfMark> = emptyList(), val fields: Map<String, String> = emptyMap())

sealed interface PdfOp {
    fun apply(m: PdfModel): PdfModel
}

class AddMarks(private val marks: List<PdfMark>) : PdfOp {
    override fun apply(m: PdfModel) = m.copy(marks = m.marks + marks)
}

/** The mark with the same id becomes this one and keeps its place among the others. */
class ChangeMark(private val mark: PdfMark) : PdfOp {
    override fun apply(m: PdfModel) = m.copy(marks = m.marks.map { if (it.id == mark.id) mark else it })
}

class RemoveMarks(private val ids: Set<Int>) : PdfOp {
    override fun apply(m: PdfModel) = m.copy(marks = m.marks.filterNot { it.id in ids })
}

/** [value] null: as it is in the file. */
class SetField(private val name: String, private val value: String?) : PdfOp {
    override fun apply(m: PdfModel) = m.copy(fields = if (value == null) m.fields - name else m.fields + (name to value))
}

class TurnPages(private val ids: Set<Int>) : PdfOp {
    override fun apply(m: PdfModel) = m.copy(pages = m.pages.map { if (it.id in ids) it.copy(turn = (it.turn + 90) % 360) else it })
}

/** What was marked on the pages goes with them. At least one page stays. */
class RemovePages(private val ids: Set<Int>) : PdfOp {
    override fun apply(m: PdfModel): PdfModel {
        val left = m.pages.filterNot { it.id in ids }
        return if (left.isEmpty()) m else m.copy(pages = left, marks = m.marks.filterNot { it.page in ids })
    }
}

class MovePage(private val id: Int, private val to: Int) : PdfOp {
    override fun apply(m: PdfModel): PdfModel {
        val from = m.pages.indexOfFirst { it.id == id }
        if (from < 0 || to == from || to !in m.pages.indices) return m
        val pages = m.pages.toMutableList()
        pages.add(to, pages.removeAt(from))
        return m.copy(pages = pages)
    }
}

class AddPages(private val pages: List<PdfPageRef>) : PdfOp {
    override fun apply(m: PdfModel) = m.copy(pages = m.pages + pages)
}

/** Undo keeps the models that were, so no operation needs to know how to take itself back. */
class PdfHistory(start: PdfModel) {
    var model = start
        private set

    private val past = ArrayList<PdfModel>()
    private val future = ArrayList<PdfModel>()
    private var joined: Any? = null

    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    /**
     * False when nothing changed. Changes with the same [join] that follow one another are one step of undo: the letters
     * typed into one field.
     */
    fun apply(op: PdfOp, join: Any? = null): Boolean {
        val next = op.apply(model)
        if (next == model) return false
        if (join == null || join != joined) past.add(model)
        joined = join
        future.clear()
        model = next
        // A box made and left empty, a field typed back to what it was: no step is left to take back
        if (next == past.lastOrNull()) {
            past.removeLast()
            joined = null
        }
        return true
    }

    /** The typing is over: the next change is a step of its own. */
    fun settle() {
        joined = null
    }

    fun undo(): Boolean {
        val back = past.removeLastOrNull() ?: return false
        future.add(model)
        model = back
        joined = null
        return true
    }

    fun redo(): Boolean {
        val again = future.removeLastOrNull() ?: return false
        past.add(model)
        model = again
        joined = null
        return true
    }
}
