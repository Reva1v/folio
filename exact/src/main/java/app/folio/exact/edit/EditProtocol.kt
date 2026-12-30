package app.folio.exact.edit

/** Numbers that cross between [OfficeSession] and [EditService]. */
internal object EditProtocol {
    // IEditEngine.input
    const val TAP = 1
    const val DRAG = 2
    const val KEY = 3
    const val TYPE = 4
    const val COMPOSE = 5
    const val DELETE_AROUND = 6
    const val ZOOM = 7
    const val VISIBLE = 8

    // IEditEngine.call
    const val SIZE = 20
    const val PARTS = 21
    const val PAGES = 22
    const val SET_PART = 23
    const val ASK = 24
    const val SELECTED = 25
    const val PASTE = 26
    const val MOVE_PARTS = 27
    const val SET_MODE = 28
    const val SAVE = 29
    const val PRESENTATION = 30
    const val NOTES_READ = 31
    const val NOTES_WRITE = 32
    const val CELL = 33

    /** An event of ours beside LibreOffice's: the parts have changed, the payload is the current one. */
    const val PARTS_CHANGED = 1000

    /** Another event of ours: what the current cell displays. */
    const val CELL_SHOWN = 1001

    /** The reason of a reply to a tile that was given up. */
    const val CANCELLED = "CANCELLED"
}

/** The members of LibreOfficeKitCallbackType that are used here. */
internal object Lok {
    const val INVALIDATE_TILES = 0
    const val VISIBLE_CURSOR = 1
    const val TEXT_SELECTION = 2
    const val TEXT_SELECTION_START = 3
    const val TEXT_SELECTION_END = 4
    const val CURSOR_VISIBLE = 5
    const val GRAPHIC_SELECTION = 6
    const val STATE_CHANGED = 8
    const val SEARCH_NOT_FOUND = 12
    const val DOCUMENT_SIZE_CHANGED = 13
    const val SET_PART = 14
    const val SEARCH_RESULT_SELECTION = 15
    const val UNO_COMMAND_RESULT = 16
    const val CELL_CURSOR = 17
    const val CELL_FORMULA = 19
    const val DOCUMENT_PASSWORD = 20
    const val DOCUMENT_PASSWORD_TO_MODIFY = 21
    const val ERROR = 22
    const val INVALIDATE_HEADER = 33
    const val CELL_ADDRESS = 34
    const val WINDOW = 36
    const val CELL_SELECTION_AREA = 42
    const val CELL_AUTO_FILL_AREA = 43
    const val INVALIDATE_SHEET_GEOMETRY = 50

    /** What the app is told about; the rest is about LibreOffice's own interface. */
    val FORWARDED = setOf(
        INVALIDATE_TILES, VISIBLE_CURSOR, TEXT_SELECTION, TEXT_SELECTION_START, TEXT_SELECTION_END, CURSOR_VISIBLE,
        GRAPHIC_SELECTION, STATE_CHANGED, SEARCH_NOT_FOUND, SEARCH_RESULT_SELECTION, CELL_CURSOR, CELL_FORMULA,
        ERROR, INVALIDATE_HEADER, CELL_ADDRESS, CELL_SELECTION_AREA, CELL_AUTO_FILL_AREA, INVALIDATE_SHEET_GEOMETRY,
    )
}
