package app.folio.edit

import androidx.compose.ui.geometry.Offset

/** One finger drawing or selecting instead of scrolling. Points are pixels of the surface that gave the handler. */
interface DragHandler {
    fun move(at: Offset)

    /** The finger left the screen. */
    fun end()

    /** The drag turned into something else, a second finger came: take back what [move] did. */
    fun cancel()
}
