package app.folio.edit.sheet

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset

/** Which list of actions is open at the bottom. */
internal enum class SheetMenu { ROW, COLUMN, INSERT, SORT, CELLS, TAB }

/** What is open and what a finger is doing over the grid. */
@Stable
internal class GridUi {
    /** «Вырезать · Копировать · Вставить · Заполнить» over the selection. */
    var context by mutableStateOf(false)

    /** The handle of the selection fills instead of stretching it. */
    var fill by mutableStateOf(false)

    /** How far the fill has been dragged: the whole block that will be filled, the source included. */
    var fillTo by mutableStateOf<Block?>(null)

    /** The column whose width is being dragged, and where its right edge is on the screen. */
    var resized by mutableStateOf<Int?>(null)
    var resizeEdge by mutableFloatStateOf(0f)

    /** The format panel stands in the keyboard's place. */
    var format by mutableStateOf(false)

    var menu by mutableStateOf<SheetMenu?>(null)

    /** The sheet tab asks for a new name. */
    var renaming by mutableStateOf(false)

    /** Merging would lose values: it is asked about first. */
    var merge by mutableStateOf<Block?>(null)

    /** The keypad or the panel stands at the right of a screen on its side: the sheet keeps clear of it. */
    var sidePanel by mutableStateOf(false)

    /** Where the finger last came down, in pixels of the canvas. Not observed: it only serves the gestures. */
    var down: Offset = Offset.Zero
}
