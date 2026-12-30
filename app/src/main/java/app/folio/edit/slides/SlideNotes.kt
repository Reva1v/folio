package app.folio.edit.slides

import android.util.Log
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.folio.edit.office.OfficeCanvasState
import app.folio.exact.edit.OfficeException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

/**
 * The speaker notes of the slide on the screen, typed into a field of our own. What was typed goes to the engine when
 * the slide is left, the field loses the keyboard, the file is written or typing pauses, so a half typed word is never
 * lost.
 *
 * The engine tells the notes of all slides at once, but without their line breaks; the exact text is fetched from the
 * notes page, only when it is not known already.
 */
internal class SlideNotes(
    private val canvas: OfficeCanvasState, private val edited: () -> Unit, private val noBox: () -> Unit,
) {
    val field = TextFieldState()

    /** The slide (its hash) whose notes the field holds, null while there is none. */
    var slide by mutableStateOf<String?>(null)
        private set

    /** False when the notes page has no box for notes: there is nothing to type into. */
    var writable by mutableStateOf(true)
        private set

    /** The field has the keyboard. */
    var focused by mutableStateOf(false)

    /** Grows when what the field holds may be out of date: after undo and redo. */
    var outdated by mutableIntStateOf(0)
        private set

    /** Takes the keyboard from the field; set by the field. */
    var leave: () -> Unit = {}

    /** What the document has of the slide of the field. */
    private var kept = ""

    /** By slide: what the engine said about all notes when the text was read, and the text. */
    private val known = HashMap<String, Pair<String, String>>()

    /** What an empty box says: the engine is built with English only, and what is seen to be empty is added. */
    private val prompts = hashSetOf("Click to add Notes")
    private val lock = Mutex()

    /** Puts the notes of [wanted] into the field, after what was typed for the slide before went to the engine. */
    suspend fun show(wanted: String) {
        commit()
        lock.withLock {
            if (slide == wanted) return
            val index = canvas.parts.indexOfFirst { it.hash == wanted }
            if (index < 0) return
            attempt {
                val said = said(wanted)
                var canType = true
                val text = known[wanted]?.takeIf { it.first == said }?.second ?: if (said.isEmpty() || said in prompts) {
                    ""
                } else {
                    val exact = canvas.session.notes(index)
                    repaint()
                    if (exact == null) canType = false
                    else if (exact.isEmpty()) prompts.add(said)
                    exact ?: said
                }
                known[wanted] = said to text
                writable = canType
                kept = text
                field.setTextAndPlaceCursorAtEnd(text)
                slide = wanted
            }
        }
    }

    /** The field changed. */
    fun typed() {
        if (slide != null && field.text.toString() != kept) edited()
    }

    suspend fun commit() {
        lock.withLock {
            val of = slide ?: return
            val text = field.text.toString()
            if (text == kept || !writable) return
            val index = canvas.parts.indexOfFirst { it.hash == of }
            if (index < 0) return
            attempt {
                val written = canvas.session.setNotes(index, text)
                repaint()
                if (written) {
                    kept = text
                    known[of] = said(of) to text
                } else {
                    writable = false
                    noBox()
                }
            }
        }
    }

    /** Reads the field's notes again. */
    suspend fun forget() {
        lock.withLock {
            known.clear()
            slide = null
            outdated++
        }
    }

    /** The slide is as it was, but the engine tells of its changes only for what is painted since. */
    private fun repaint() = canvas.tiles.dirty(canvas.part, null)

    private suspend fun said(of: String): String {
        val json = canvas.session.presentation() ?: return ""
        return try {
            val slides = JSONObject(json).getJSONArray("slides")
            (0 until slides.length()).map(slides::getJSONObject).firstOrNull { it.optString("uniqueID") == of }
                ?.optString("notes").orEmpty()
        } catch (e: JSONException) {
            Log.w("FolioEdit", "the engine told something else than its slides", e)
            ""
        }
    }

    private inline fun attempt(block: () -> Unit) {
        try {
            block()
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "no notes", e)
        }
    }
}
