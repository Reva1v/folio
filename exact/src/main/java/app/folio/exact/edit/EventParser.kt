package app.folio.exact.edit

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Turns the engine's callbacks into [OfficeEvent]s. Some of ours are made of two or three of its own, so the last ones
 * are remembered. Payload formats: LibreOfficeKitEnums.h.
 */
internal class EventParser {
    private var part = 0
    private var cursor = IntRect.Zero
    private var cursorVisible = false
    private var selection = emptyList<IntRect>()
    private var selectionStart: IntRect? = null
    private var selectionEnd: IntRect? = null
    private var cell = IntRect.Zero
    private var range: IntRect? = null
    private var fillHandle: IntRect? = null

    fun parse(type: Int, payload: String): OfficeEvent? = when (type) {
        Lok.INVALIDATE_TILES -> dirty(payload)
        Lok.VISIBLE_CURSOR -> rect(payload)?.let {
            cursor = it
            OfficeEvent.Cursor(cursor, cursorVisible)
        }
        Lok.CURSOR_VISIBLE -> {
            cursorVisible = payload == "true"
            OfficeEvent.Cursor(cursor, cursorVisible)
        }
        Lok.TEXT_SELECTION -> {
            selection = rects(payload)
            selection()
        }
        // They come before the areas of a new selection, and alone when only a handle moved.
        Lok.TEXT_SELECTION_START -> {
            selectionStart = rect(payload)
            if (selection.isEmpty()) null else selection()
        }
        Lok.TEXT_SELECTION_END -> {
            selectionEnd = rect(payload)
            if (selection.isEmpty()) null else selection()
        }
        Lok.GRAPHIC_SELECTION -> selectedObject(payload)
        Lok.CELL_CURSOR -> cellCursor(payload)
        Lok.CELL_ADDRESS -> if (':' in payload) OfficeEvent.Cell(payload, cell) else null
        Lok.CELL_FORMULA -> OfficeEvent.Formula(payload)
        EditProtocol.CELL_SHOWN -> OfficeEvent.Shown(payload)
        Lok.CELL_SELECTION_AREA -> {
            range = rect(payload)
            OfficeEvent.CellRange(range, fillHandle)
        }
        Lok.CELL_AUTO_FILL_AREA -> {
            fillHandle = rect(payload)
            OfficeEvent.CellRange(range, fillHandle)
        }
        Lok.STATE_CHANGED -> state(payload)
        Lok.SEARCH_RESULT_SELECTION -> OfficeEvent.Found(payload)
        Lok.SEARCH_NOT_FOUND -> OfficeEvent.Found(
            JSONObject().put("searchString", payload).put("searchResultSelection", JSONArray()).toString(),
        )
        Lok.DOCUMENT_SIZE_CHANGED -> size(payload)?.let(OfficeEvent::Size)
        EditProtocol.PARTS_CHANGED -> payload.trim().toIntOrNull()?.let {
            part = it
            OfficeEvent.Parts(it)
        }
        Lok.INVALIDATE_HEADER, Lok.INVALIDATE_SHEET_GEOMETRY -> OfficeEvent.Geometry(part)
        Lok.ERROR -> OfficeEvent.Message(json(payload)?.optString("message")?.ifEmpty { null } ?: payload)
        else -> null
    }

    private fun selection() = if (selection.isEmpty()) OfficeEvent.Selection(selection, null, null)
    else OfficeEvent.Selection(selection, selectionStart, selectionEnd)

    /** «x, y, width, height, part, mode» or «EMPTY, part, mode». */
    private fun dirty(payload: String): OfficeEvent {
        if (payload.startsWith("EMPTY")) return OfficeEvent.Dirty(numbers(payload.substring(5)).firstOrNull() ?: -1, null)
        val values = numbers(payload)
        return OfficeEvent.Dirty(values.getOrElse(4) { part }, rect(values))
    }

    /** «x, y, width, height, angle, {…}» or «EMPTY». */
    private fun selectedObject(payload: String): OfficeEvent {
        val brace = payload.indexOf('{').let { if (it < 0) payload.length else it }
        val values = numbers(payload.take(brace))
        return OfficeEvent.Object(rect(values), values.getOrElse(4) { 0 }, payload.substring(brace).ifEmpty { "{}" })
    }

    /** «x, y, width, height, column, row» or «EMPTY». */
    private fun cellCursor(payload: String): OfficeEvent? {
        val values = numbers(payload)
        cell = rect(values) ?: return null
        if (values.size < 6) return null
        return OfficeEvent.Cell(columnName(values[4]) + (values[5] + 1), cell)
    }

    /** «.uno:Bold=true», or JSON with commandName and state. */
    private fun state(payload: String): OfficeEvent? {
        if (payload.startsWith("{")) {
            val json = json(payload) ?: return null
            return OfficeEvent.State(json.optString("commandName"), json.optString("state"))
        }
        val equals = payload.indexOf('=')
        return if (equals < 0) null else OfficeEvent.State(payload.take(equals), payload.substring(equals + 1))
    }

    private fun json(text: String): JSONObject? = try {
        JSONObject(text)
    } catch (_: JSONException) {
        null
    }

    companion object {
        /** «12, 34» with anything around the numbers. */
        fun numbers(text: String): List<Int> = NUMBER.findAll(text).mapNotNull { it.value.toIntOrNull() }.toList()

        fun rect(values: List<Int>): IntRect? = if (values.size < 4) null
        else IntRect(values[0], values[1], values[0] + values[2], values[1] + values[3])

        /** Also {"viewId": …, "rectangle": "x, y, width, height"}. */
        fun rect(text: String): IntRect? =
            rect(numbers(if (text.startsWith("{")) text.substringAfter("\"rectangle\"") else text))

        fun rects(text: String): List<IntRect> = text.split(';').mapNotNull { rect(it) }

        fun size(text: String): IntSize? = numbers(text).let { if (it.size < 2) null else IntSize(it[0], it[1]) }

        fun columnName(column: Int): String {
            var left = column + 1
            var name = ""
            while (left > 0) {
                left--
                name = 'A' + left % 26 + name
                left /= 26
            }
            return name
        }

        private val NUMBER = Regex("-?\\d+")
    }
}
