package app.folio.edit.office

import android.content.Context
import android.os.SystemClock
import android.text.Editable
import android.text.Selection
import android.text.SpannableStringBuilder
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.unit.IntRect
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.OfficeSession
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/**
 * The way from the keyboard to the engine. The engine cannot say what stands around its cursor, so the keyboard is
 * given a copy of what was typed since the cursor last jumped; after a jump it knows nothing, which only costs
 * suggestions.
 */
class OfficeInput internal constructor(private val canvas: OfficeCanvasState) {
    private val session: OfficeSession get() = canvas.session
    private val mirror: Editable = SpannableStringBuilder().also { Selection.setSelection(it, 0) }

    /** The engine holds an underlined composition, and this is its text. */
    private var composing: String? = null
    private var typedAt = 0L
    private var cursorAt: IntRect? = null
    private var view: View? = null
    private var batch = 0

    /** Ends the composition and leaves what is written: before anything that moves the cursor or changes the text. */
    fun commit() {
        val text = composing ?: return
        composing = null
        session.compose(text, done = true)
        BaseInputConnection.removeComposingSpans(mirror)
        report()
    }

    /** The cursor is somewhere else now: what the keyboard believes about the text around it is wrong. */
    fun jumped() {
        commit()
        if (mirror.isEmpty()) return
        mirror.clear()
        BaseInputConnection.removeComposingSpans(mirror)
        Selection.setSelection(mirror, 0)
        view?.let { manager(it).restartInput(it) }
    }

    /** A move that no letter explains: a command, an undo, a tap of another part of the app. */
    internal fun cursorMoved(to: IntRect?) {
        if (to == cursorAt) return
        cursorAt = to
        if (to != null && composing == null && SystemClock.uptimeMillis() - typedAt > SETTLED_MILLIS) jumped()
    }

    internal fun attach(to: View) {
        view = to
    }

    internal fun detach(from: View) {
        commit()
        if (view === from) view = null
    }

    internal fun connect(to: View, info: EditorInfo): InputConnection {
        info.inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE or
            EditorInfo.TYPE_TEXT_FLAG_AUTO_CORRECT or EditorInfo.TYPE_TEXT_FLAG_CAP_SENTENCES
        info.imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI
        info.initialSelStart = Selection.getSelectionStart(mirror)
        info.initialSelEnd = Selection.getSelectionEnd(mirror)
        info.initialCapsMode = 0
        return Connection(to)
    }

    /** A key of a real keyboard, or one the screen keyboard sends as such. False when it is not for the document. */
    internal fun press(event: KeyEvent): Boolean {
        if (event.isCtrlPressed || event.isMetaPressed) return false
        // Taken and dropped, under the veil that says the document is busy.
        if (canvas.busy()) return true
        val key = KEYS[event.keyCode]
        val char = event.unicodeChar
        val handled = key != null || (char != 0 && Character.isValidCodePoint(char) && !Character.isISOControl(char))
        if (!handled || event.action != KeyEvent.ACTION_DOWN) return handled
        commit()
        val at = Selection.getSelectionStart(mirror).coerceIn(0, mirror.length)
        if (key == null) {
            val text = String(Character.toChars(char))
            session.compose(text, done = true)
            mirror.insert(at, text)
            typed()
        } else {
            session.key(key, event.isShiftPressed)
            when (key) {
                OfficeKey.BACKSPACE -> {
                    if (at > 0 && canvas.selection.isEmpty) mirror.delete(Character.offsetByCodePoints(mirror, at, -1), at)
                    typed()
                }
                OfficeKey.ENTER -> {
                    mirror.insert(at, "\n")
                    typed()
                }
                OfficeKey.DELETE, OfficeKey.TAB -> typed()
                else -> jumped()
            }
        }
        report()
        return true
    }

    private fun typed() {
        typedAt = SystemClock.uptimeMillis()
        canvas.onEdited()
    }

    private fun report() {
        val view = view ?: return
        if (batch > 0) return
        manager(view).updateSelection(
            view, Selection.getSelectionStart(mirror), Selection.getSelectionEnd(mirror),
            BaseInputConnection.getComposingSpanStart(mirror), BaseInputConnection.getComposingSpanEnd(mirror),
        )
    }

    private fun manager(view: View) = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    /**
     * The keyboard may ask to compose over words that are already in the document. The engine has no composing region,
     * so those characters are deleted first. Positions are those of the mirror.
     */
    private fun takeRegion() {
        if (composing != null) return
        val a = BaseInputConnection.getComposingSpanStart(mirror)
        val b = BaseInputConnection.getComposingSpanEnd(mirror)
        if (a < 0 || b < 0 || a == b) return
        val start = minOf(a, b)
        val end = maxOf(a, b)
        var cursor = Selection.getSelectionStart(mirror)
        if (cursor > end) {
            repeat(Character.codePointCount(mirror, end, cursor)) { session.key(OfficeKey.LEFT) }
            cursor = end
        } else if (cursor < start) {
            repeat(Character.codePointCount(mirror, cursor, start)) { session.key(OfficeKey.RIGHT) }
            cursor = start
        }
        session.deleteAround(Character.codePointCount(mirror, start, cursor), Character.codePointCount(mirror, cursor, end))
    }

    /** Puts [text] into the document for good; a line break is Enter. */
    private fun enter(text: String) {
        if (text.length > PASTE_FROM) {
            commit()
            canvas.scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    session.paste(OfficeSession.TEXT, text.toByteArray())
                } catch (e: OfficeException) {
                    Log.w("FolioEdit", "the text was not pasted", e)
                }
            }
            return
        }
        text.split('\n').forEachIndexed { i, line ->
            if (i > 0) session.key(OfficeKey.ENTER)
            if (line.isNotEmpty() || (i == 0 && composing != null)) session.compose(line, done = true)
            composing = null
        }
    }

    private inner class Connection(private val owner: View) : BaseInputConnection(owner, true) {
        override fun getEditable(): Editable = mirror

        override fun beginBatchEdit(): Boolean {
            batch++
            return true
        }

        override fun endBatchEdit(): Boolean {
            if (batch > 0) batch--
            report()
            return batch > 0
        }

        override fun closeConnection() {
            batch = 0
            super.closeConnection()
        }

        override fun setComposingText(text: CharSequence, newCursorPosition: Int): Boolean {
            val written = text.toString()
            takeRegion()
            session.compose(written, done = written.isEmpty())
            composing = written.takeIf { it.isNotEmpty() }
            super.setComposingText(text, newCursorPosition)
            typed()
            report()
            return true
        }

        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            takeRegion()
            enter(text.toString())
            super.commitText(text, newCursorPosition)
            trim()
            typed()
            report()
            return true
        }

        override fun finishComposingText(): Boolean {
            commit()
            super.finishComposingText()
            report()
            return true
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean {
            commit()
            super.setComposingRegion(start, end)
            report()
            return true
        }

        /** Swiping over the space bar and the like: the engine's cursor follows with arrows, inside what is known. */
        override fun setSelection(start: Int, end: Int): Boolean {
            if (start < 0 || end < 0 || start > mirror.length || end > mirror.length) return true
            commit()
            var at = Selection.getSelectionStart(mirror)
            fun walk(to: Int, shift: Boolean) {
                if (to == at) return
                val key = if (to < at) OfficeKey.LEFT else OfficeKey.RIGHT
                repeat(Character.codePointCount(mirror, minOf(at, to), maxOf(at, to))) { session.key(key, shift) }
                at = to
            }
            if (start == Selection.getSelectionStart(mirror) && end == Selection.getSelectionEnd(mirror)) return true
            walk(start, shift = false)
            walk(end, shift = true)
            typedAt = SystemClock.uptimeMillis()
            super.setSelection(start, end)
            report()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            // Around the selection and the composition, which both stay.
            var at = Selection.getSelectionStart(mirror).coerceIn(0, mirror.length)
            var to = Selection.getSelectionEnd(mirror).coerceIn(at, mirror.length)
            val a = BaseInputConnection.getComposingSpanStart(mirror)
            val b = BaseInputConnection.getComposingSpanEnd(mirror)
            if (composing != null && a >= 0 && b >= 0) {
                at = minOf(at, a, b)
                to = maxOf(to, a, b)
            }
            // The keyboard counts UTF-16 units, the engine characters.
            val known = minOf(beforeLength, at)
            val before = Character.codePointCount(mirror, at - known, at) + (beforeLength - known)
            val ahead = minOf(afterLength, mirror.length - to)
            val after = Character.codePointCount(mirror, to, to + ahead) + (afterLength - ahead)
            delete(before, after)
            super.deleteSurroundingText(beforeLength, afterLength)
            typed()
            report()
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            delete(beforeLength, afterLength)
            super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
            typed()
            report()
            return true
        }

        private fun delete(before: Int, after: Int) {
            // The engine deletes around its cursor, which stands after the composition: it is lifted out and put back.
            val kept = composing
            if (kept != null) session.compose("", done = true)
            when {
                before <= 0 && after <= 0 -> Unit
                // With a selection one press removes it, and nothing beside it.
                !canvas.selection.isEmpty && before + after == 1 -> session.key(OfficeKey.BACKSPACE)
                before == 1 && after == 0 -> session.key(OfficeKey.BACKSPACE)
                before == 0 && after == 1 -> session.key(OfficeKey.DELETE)
                else -> session.deleteAround(before.coerceAtLeast(0), after.coerceAtLeast(0))
            }
            if (kept != null) session.compose(kept, done = false)
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            press(event)
            return true
        }

        override fun performEditorAction(actionCode: Int): Boolean {
            enter("\n")
            mirror.insert(Selection.getSelectionStart(mirror).coerceIn(0, mirror.length), "\n")
            typed()
            report()
            return true
        }

        override fun performContextMenuAction(id: Int): Boolean {
            val clipboard = OfficeClipboard(owner.context, canvas)
            when (id) {
                android.R.id.copy -> canvas.scope.launch { clipboard.copy() }
                android.R.id.cut -> canvas.scope.launch { clipboard.cut() }
                android.R.id.paste, android.R.id.pasteAsPlainText -> canvas.scope.launch { clipboard.paste() }
                android.R.id.selectAll -> canvas.scope.launch { clipboard.selectAll() }
                else -> return false
            }
            return true
        }

        /** Knowing nothing is not the start of a sentence. */
        override fun getCursorCapsMode(reqModes: Int): Int = if (mirror.isEmpty()) 0 else super.getCursorCapsMode(reqModes)

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText = ExtractedText().also {
            it.text = mirror.toString()
            it.selectionStart = Selection.getSelectionStart(mirror)
            it.selectionEnd = Selection.getSelectionEnd(mirror)
        }

        /** The copy does not grow with the document. */
        private fun trim() {
            if (mirror.length > KEPT * 2 && composing == null) mirror.delete(0, mirror.length - KEPT)
        }
    }

    private companion object {
        /** A cursor move this long after a letter is not the letter's. */
        const val SETTLED_MILLIS = 700L
        const val KEPT = 500
        const val PASTE_FROM = 300

        val KEYS = mapOf(
            KeyEvent.KEYCODE_DEL to OfficeKey.BACKSPACE, KeyEvent.KEYCODE_FORWARD_DEL to OfficeKey.DELETE,
            KeyEvent.KEYCODE_ENTER to OfficeKey.ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER to OfficeKey.ENTER,
            KeyEvent.KEYCODE_TAB to OfficeKey.TAB, KeyEvent.KEYCODE_ESCAPE to OfficeKey.ESCAPE,
            KeyEvent.KEYCODE_DPAD_LEFT to OfficeKey.LEFT, KeyEvent.KEYCODE_DPAD_RIGHT to OfficeKey.RIGHT,
            KeyEvent.KEYCODE_DPAD_UP to OfficeKey.UP, KeyEvent.KEYCODE_DPAD_DOWN to OfficeKey.DOWN,
            KeyEvent.KEYCODE_MOVE_HOME to OfficeKey.HOME, KeyEvent.KEYCODE_MOVE_END to OfficeKey.END,
            KeyEvent.KEYCODE_PAGE_UP to OfficeKey.PAGE_UP, KeyEvent.KEYCODE_PAGE_DOWN to OfficeKey.PAGE_DOWN,
        )
    }
}
