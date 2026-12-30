package app.folio.exact.edit

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import app.folio.exact.ExactViewException

// Units everywhere are twips (1/1440 inch), parts count from 0.

/** In the order of LibreOfficeKitDocumentType. */
enum class OfficeKind { TEXT, SHEET, SLIDES }

/**
 * A sheet or a slide. [hash] changes with what the part is, not with every letter in it. [locked]: a protected sheet,
 * whose cells take no input unless they were left open.
 */
class OfficePart(val name: String, val visible: Boolean, val hash: String, val locked: Boolean = false)

/** The current cell of the sheet [part] as the engine has it: its address («B2», «B2:B9») and its input line. */
class OfficeCellContent(val part: Int, val address: String, val formula: String)

/** Moving an end of the text selection, or the selected object (by its frame's handle: resizing). */
enum class DragKind { TEXT_START, TEXT_END, OBJECT_START, OBJECT_END }

/** Keys that are not letters. Codes of com.sun.star.awt.Key. */
enum class OfficeKey(internal val code: Int) {
    DOWN(1024), UP(1025), LEFT(1026), RIGHT(1027), HOME(1028), END(1029), PAGE_UP(1030), PAGE_DOWN(1031),
    ENTER(1280), ESCAPE(1281), TAB(1282), BACKSPACE(1283), DELETE(1286),
}

enum class OfficeFailure {
    /** The engine process is gone, or the session is closed. */
    ENGINE_DIED,

    /** The phone ran out of memory. */
    MEMORY,

    /** The file cannot be read as a document. */
    DAMAGED,

    /** A password is needed, or the given one is wrong. */
    PASSWORD,

    /** The engine is not installed or cannot start. */
    UNAVAILABLE,

    /** The document is protected against changes: typing would do nothing. */
    READ_ONLY,

    /** The file was not written; the document is still open. */
    NOT_SAVED;

    internal companion object {
        fun of(reason: ExactViewException.Reason): OfficeFailure = when (reason) {
            ExactViewException.Reason.DAMAGED -> DAMAGED
            ExactViewException.Reason.PASSWORD -> PASSWORD
            ExactViewException.Reason.MEMORY -> MEMORY
            ExactViewException.Reason.TIMEOUT -> ENGINE_DIED
            ExactViewException.Reason.UNAVAILABLE -> UNAVAILABLE
        }
    }
}

class OfficeException(val failure: OfficeFailure, detail: String? = null) :
    Exception(if (detail.isNullOrEmpty()) failure.name else "$failure: $detail")

sealed interface OfficeEvent {
    /**
     * Pictures of [area] are out of date; null: all of the part, a negative part: all parts. Comes only for what was
     * painted before, and after a null area only for what was painted since.
     */
    class Dirty(val part: Int, val area: IntRect?) : OfficeEvent

    class Cursor(val area: IntRect, val visible: Boolean) : OfficeEvent

    /** No areas: nothing is selected. [start] and [end] are the places of the handles. */
    class Selection(val areas: List<IntRect>, val start: IntRect?, val end: IntRect?) : OfficeEvent

    /** The selected object, null: none. [angle] is in 1/100 degree, [json] has the handles and what may be done. */
    class Object(val area: IntRect?, val angle: Int, val json: String) : OfficeEvent

    /** «B2», or «B2:B10» while a range is selected. */
    class Cell(val address: String, val area: IntRect) : OfficeEvent

    /** What the formula bar shows. */
    class Formula(val text: String) : OfficeEvent

    /**
     * What the current cell displays: «1 000,00 ₴», «#DIV/0!», empty for an empty cell. Comes soon after [Cell] and
     * after every command, not while a range is selected or the cell is being typed in.
     */
    class Shown(val text: String) : OfficeEvent

    /** The selected cells and the square that fills by dragging. */
    class CellRange(val area: IntRect?, val fillHandle: IntRect?) : OfficeEvent

    /** «.uno:Bold» became «true». */
    class State(val command: String, val value: String) : OfficeEvent

    /** Places of a search: searchString, searchResultSelection [{part, rectangles}]; an empty list when none. */
    class Found(val json: String) : OfficeEvent

    class Size(val size: IntSize) : OfficeEvent

    /** Another part became current, or the list of parts changed: ask [OfficeSession.parts]. */
    class Parts(val current: Int) : OfficeEvent

    /** Rows or columns changed: ask «.uno:SheetGeometryData». */
    class Geometry(val part: Int) : OfficeEvent

    /** The engine complains, in English. */
    class Message(val text: String) : OfficeEvent
}
