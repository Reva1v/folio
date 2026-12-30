package app.folio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Colours and sizes of editing (docs/design/editing). The colours here lie on the document, so they follow the sheet
 * (day or night) and not the theme of the app; those of the bars are in [Colors].
 */
object EditTokens {
    /** Selection handles, the frame of an object, the loupe's rim, the cell being edited. */
    val handle = Color(0xFFE88A12)
    val onHandle = Color(0xFF2B1900)
    /** The white middle of a knob of a frame or a range. */
    val knob = Color.White
    val caret = Color(0xFFD97800)
    val guide = Color(0xFFF0912B)

    val selection = Color(0xFFFFD596)
    val selectionInk = Color(0xFF1B1D20)
    val selectionNight = Color(0xFF6B4A1C)
    val selectionInkNight = Color.White

    val found = Color(0xFFFBE7B8)
    val foundCurrent = Color(0xFFFFA932)

    val cellEditing = Color(0xFFFFF0D9)
    val cellEditingNight = Color(0xFF3E2D15)
    val tableLine = Color(0xFF8D959C)

    /** The ranges of a formula, in the order they appear; white text on them. */
    val ranges = listOf(Color(0xFF7A4FCF), Color(0xFF1E7A46), Color(0xFFC03A63), Color(0xFF0E7C86))

    /** A note on a PDF page: its pin and its card. */
    val pin = Color(0xFFFFB85C)
    val note = Color(0xFFFFF0D2)
    val noteInk = Color(0xFF2B1900)

    /** A form field and a check box of a PDF; the focused one gets a [handle] rim. */
    val formFill = Color(0xFFFFF3DF)
    val formLine = Color(0xFFE3B06A)
    val checkLine = Color(0xFFC98A34)
    val formInk = Color(0xFF1B1D20)

    /** The pad a signature is drawn on, and its dashed line. */
    val pad = Color.White
    val padLine = Color(0xFFB9C0C7)

    val sheetDay = SheetColors(paper = Color.White, ink = Color(0xFF1B1D20), inkDim = Color(0xFF565B61))
    val sheetNight = SheetColors(paper = Color(0xFF17191C), ink = Color(0xFFD6D9DC), inkDim = Color(0xFFA3A9B0))

    val gridDay = GridColors(
        ground = Color.White, ink = Color(0xFF1B1D20), head = Color(0xFFE9ECEE), line = Color(0xFFD6DADD),
        selected = Color(0xFFFFE3B8), outline = Color(0xFFC26F00),
    )
    val gridNight = GridColors(
        ground = Color(0xFF17191C), ink = Color(0xFFE2E5E8), head = Color(0xFF24272B), line = Color(0xFF33373C),
        selected = Color(0xFF4A3517), outline = Color(0xFFFFB85C),
    )
}

/** The paper of a text document and of its loupe. */
class SheetColors(val paper: Color, val ink: Color, val inkDim: Color)

/** A spreadsheet: cells, heads, the selected cells and their outline. */
class GridColors(val ground: Color, val ink: Color, val head: Color, val line: Color, val selected: Color, val outline: Color)

object EditSizes {
    val touch = 48.dp
    val toolBar = 58.dp
    val tool = 50.dp
    /** Between the screen's edge, the bars and the keyboard. */
    val gap = 8.dp
    val barRadius = 22.dp
    /** A panel in the keyboard's place before the keyboard was ever seen; then it takes the keyboard's height. */
    val panel = 308.dp
    val keypadKey = 56.dp
    /** The selection handle: the circle, and how far below the line it hangs. */
    val handle = 21.dp
    val handleDrop = 26.dp
    val caret = 2.5.dp
    val loupeWidth = 168.dp
    val loupeHeight = 52.dp
    /** How far above the finger the loupe stands, and how much it enlarges. */
    val loupeLift = 66.dp
    const val LOUPE_ZOOM = 1.6f
    val frameLine = 2.dp
    val frameOut = 5.dp
    val frameKnob = 20.dp
    /** The turning knob, under the frame. */
    val frameTurn = 30.dp
    val frameTurnKnob = 32.dp
    /** Pull of a guide. */
    val snap = 4.dp
}
