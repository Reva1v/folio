package app.folio.edit.text

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.text.Selection
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.viewinterop.AndroidView
import app.folio.R
import app.folio.data.Format
import app.folio.edit.EditException
import app.folio.edit.EditFailure
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorState
import app.folio.ui.EditSizes
import app.folio.ui.EditTokens
import app.folio.viewer.OpenedFile
import app.folio.viewer.ViewerState
import app.folio.viewer.web.BarRoom
import app.folio.viewer.web.WebDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Plain text, code, csv and Markdown in one text field; Markdown also shows what it will look like. */
internal class TextEditor(private val host: EditHost) : Editor {
    override val state = EditorState()

    private val markdown = host.file.format == Format.MARKDOWN
    /** Notes are read in the app's own face, code and tables need letters of one width. */
    private val prose = markdown || Format.extensionOf(host.file.name) == "txt"

    private var file: TextFile? = null
    private var work: File? = null

    /**
     * The text while no field holds all of it: before the first one, and while one is being filled. Otherwise the
     * field's text is the only one.
     */
    private var stored = ""
    private var view: SourceView? = null
    /** How much of [stored] the field has got; -1 once it has all of it and can be typed in. */
    private var filled = 0
    private var place = 0 to 0
    private var scrolled = 0

    private val history = History()
    private val look = if (markdown) MarkdownLook() else null
    private val menu = SelectionMenu()
    /** A change of our own, which is neither checked nor recorded. */
    private var own = false
    private var replaying = false
    private var keyboardWanted by mutableStateOf(false)

    /** The unsaved text as the viewer draws it; null while the text is edited. */
    var preview by mutableStateOf<OpenedFile?>(null)
        private set

    override suspend fun open(work: File) {
        val read = withContext(Dispatchers.IO) {
            if (work.length() > TextFile.MAX_BYTES) throw EditException(EditFailure.MEMORY)
            TextFile.read(work.readBytes())
        } ?: throw EditException(EditFailure.DAMAGED)
        this.work = work
        file = read
        stored = read.text
        state.info = "${Format.extensionOf(host.file.name).uppercase()} · ${Formatter.formatShortFileSize(host.context, work.length())}"
        // Nothing to read in an empty file: straight to typing
        keyboardWanted = read.text.isEmpty()
        state.loading = false
    }

    private fun text(): String = view?.takeIf { filled < 0 }?.text?.toString() ?: stored

    override suspend fun write(target: File) {
        val source = file ?: throw EditException(EditFailure.UNAVAILABLE)
        val text = text()
        withContext(Dispatchers.IO) { target.writeBytes(source.bytes(text)) }
    }

    override fun undo() = replay(history::undo)

    override fun redo() = replay(history::redo)

    private fun replay(step: (Editable) -> Int?) {
        val field = view?.takeIf { filled < 0 } ?: return
        replaying = true
        own = true
        try {
            step(field.editableText)?.let {
                Selection.setSelection(field.editableText, it.coerceIn(0, field.length()))
                field.post { field.bringPointIntoView(field.selectionEnd) }
            }
        } finally {
            own = false
            replaying = false
        }
        changed(field)
    }

    /** The keyboard holds a word of its own, which is not there any more. */
    private fun changed(field: View) {
        field.context.getSystemService(InputMethodManager::class.java).restartInput(field)
        noteHistory()
    }

    private fun noteHistory() {
        state.canUndo = history.canUndo
        state.canRedo = history.canRedo
    }

    /** One change made by a button: a step of its own for «Отменить». */
    fun change(block: Editable.() -> Unit) {
        val field = view?.takeIf { filled < 0 } ?: return
        history.together { field.editableText.block() }
        changed(field)
    }

    override fun back(): Boolean {
        if (preview == null) return menu.close()
        showText()
        return true
    }

    override suspend fun close() {
        preview = null
        // A write that comes late still has the text
        stored = text()
        filled = 0
        menu.view = null
        view = null
    }

    fun showText() {
        preview = null
    }

    /** Back to the text if needed, and the keyboard up. */
    fun showKeyboard() {
        preview = null
        keyboardWanted = true
    }

    fun showPreview() {
        val beside = work?.parentFile ?: return
        val text = text()
        view?.let {
            menu.close()
            it.context.getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0)
            it.clearFocus()
        }
        host.scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching { File(beside, PREVIEW).apply { writeText(text) } }.getOrNull()
            } ?: return@launch
            preview = host.file.copy(uri = Uri.fromFile(written), size = written.length(), page = 1, place = null, doc = null)
        }
    }

    @Composable
    override fun Document(room: PaddingValues, night: Boolean, modifier: Modifier) {
        val sheet = if (night) EditTokens.sheetNight else EditTokens.sheetDay
        val shown = preview
        if (shown != null) {
            // The page follows the theme of the app, as in the viewer
            val viewer = remember(shown) { ViewerState(shown) }
            WebDocument(shown, viewer, night, BarRoom(0, 0, 0), modifier.fillMaxSize().padding(room))
            return
        }
        if (state.loading) {
            Box(modifier.fillMaxSize().background(sheet.paper))
            return
        }
        // A window that has just opened gives the focus to its first button and does not show the keyboard yet
        val ready = LocalWindowInfo.current.isWindowFocused
        var whole by remember { mutableStateOf(filled < 0) }
        LaunchedEffect(keyboardWanted, ready, whole) {
            if (!keyboardWanted || !ready || !whole) return@LaunchedEffect
            withFrameNanos { }
            view?.let {
                it.requestFocus()
                it.context.getSystemService(InputMethodManager::class.java).showSoftInput(it, 0)
            }
            keyboardWanted = false
        }
        Box(modifier.fillMaxSize().background(sheet.paper).padding(room)) {
            AndroidView(
                factory = { context -> field(context) { whole = true } },
                modifier = Modifier.fillMaxSize(),
                update = { paint(it, night) },
            )
            menu.Bar()
        }
    }

    @Composable
    override fun Tools() = TextTools(this, markdown)

    /** The one field of this opening, taken along through the preview; a new one for a new activity. */
    private fun field(context: Context, onWhole: () -> Unit): SourceView {
        view?.let { old ->
            if (old.context === context) {
                (old.parent as? ViewGroup)?.removeView(old)
                if (filled < 0) onWhole()
                return old
            }
            if (filled < 0) stored = old.text.toString()
            place = old.selectionStart to old.selectionEnd
            scrolled = old.scrollY
        }
        menu.close()
        val field = SourceView(context, ::undo, ::redo)
        view = field
        menu.view = field
        setUp(field)
        filled = 0
        fill(field, onWhole)
        return field
    }

    /**
     * Puts the text in piece by piece, one a frame: the layout of two megabytes at once would hold the screen for a
     * second, and a piece added at the end costs only its own lines. Until it is all there, nothing can be typed.
     */
    private fun fill(field: SourceView, onWhole: () -> Unit) {
        if (view !== field || filled < 0) return
        var end = minOf(filled + PIECE, stored.length)
        if (end < stored.length) end = stored.indexOf('\n', end).let { if (it < 0) stored.length else it + 1 }
        val piece = SpannableStringBuilder(stored, filled, end)
        look?.style(piece, 0, piece.length)
        own = true
        field.editableText.append(piece)
        own = false
        if (filled == 0) Selection.setSelection(field.editableText, 0)
        filled = end
        if (end < stored.length) {
            field.post { fill(field, onWhole) }
            return
        }
        filled = -1
        stored = ""
        field.isFocusable = true
        field.isFocusableInTouchMode = true
        // Only for a field made anew: otherwise the page may have been scrolled meanwhile
        if (place != 0 to 0) {
            Selection.setSelection(field.editableText, place.first.coerceIn(0, field.length()), place.second.coerceIn(0, field.length()))
        }
        if (scrolled > 0) field.post { field.scrollTo(0, scrolled) }
        onWhole()
    }

    private fun setUp(field: SourceView) {
        val density = field.resources.displayMetrics
        fun sp(value: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, density)
        val side = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, if (prose) 24f else 12f, density).toInt()
        field.layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        field.background = null
        field.gravity = Gravity.TOP or Gravity.START
        field.setPadding(side, 0, side, 0)
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        // A full-screen keyboard and autofill would both copy the whole text at every change
        field.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        field.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        // Megabytes of text do not fit in the saved state of an activity
        field.isSaveEnabled = false
        field.breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
        field.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
        if (prose) {
            field.typeface = field.resources.getFont(R.font.onest)
            field.fontVariationSettings = "'wght' 400"
        } else {
            field.typeface = Typeface.MONOSPACE
        }
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (prose) 16f else 14f)
        field.lineHeight = sp(if (prose) 26f else 21f).toInt()
        field.isFocusable = false
        field.filters = arrayOf(encodable())
        field.addTextChangedListener(Recorder(field))
        field.customSelectionActionModeCallback = menu
        field.customInsertionActionModeCallback = menu
        field.onMoved = menu::place
    }

    private fun paint(field: SourceView, night: Boolean) {
        // Called at every frame of the keyboard coming up; the colours change only with the sheet
        if (field.tag == night) return
        field.tag = night
        val sheet = if (night) EditTokens.sheetNight else EditTokens.sheetDay
        val caret = EditTokens.caret.toArgb()
        val handle = EditTokens.handle.toArgb()
        look?.markColor = (if (night) NIGHT_MARK else DAY_MARK).toArgb()
        // Also redraws the cached lines, so the marks take their new colour
        field.setTextColor(sheet.ink.toArgb())
        field.highlightColor = (if (night) EditTokens.selectionNight else EditTokens.selection).toArgb()
        val width = (EditSizes.caret.value * field.resources.displayMetrics.density).toInt()
        field.textCursorDrawable = GradientDrawable().apply {
            setColor(caret)
            setSize(width, 0)
        }
        field.textSelectHandle?.mutate()?.let { it.setTint(handle); field.setTextSelectHandle(it) }
        field.textSelectHandleLeft?.mutate()?.let { it.setTint(handle); field.setTextSelectHandleLeft(it) }
        field.textSelectHandleRight?.mutate()?.let { it.setTint(handle); field.setTextSelectHandleRight(it) }
    }

    /** Keeps out what the file's encoding cannot write. */
    private fun encodable(): InputFilter {
        val encoder = file?.charset?.takeUnless { it.name().startsWith("UTF") }?.newEncoder()
        return InputFilter { source, start, end, dest, from, to ->
            when {
                own -> null
                // Still being filled: what is there stays
                filled >= 0 -> dest.subSequence(from, to)
                encoder == null || encoder.canEncode(source.subSequence(start, end)) -> null
                else -> {
                    state.say(host.context.getString(R.string.edit_text_no_letter, file?.charset?.name()))
                    dest.subSequence(from, to)
                }
            }
        }
    }

    /** Sees every change: the history, the marks of the changed lines, and the next item of a list. */
    private inner class Recorder(private val field: SourceView) : TextWatcher {
        private var removed = ""
        private var newLine = -1
        private var start = 0
        private var end = 0

        override fun beforeTextChanged(s: CharSequence, at: Int, count: Int, after: Int) {
            if (filled < 0) removed = s.subSequence(at, at + count).toString()
        }

        override fun onTextChanged(s: CharSequence, at: Int, before: Int, count: Int) {
            if (filled >= 0) return
            start = at
            end = at + count
            val added = s.subSequence(at, at + count).toString()
            // The keyboard replaces whole words: only what differs is the change
            val head = removed.commonPrefixWith(added).length
            val tail = removed.substring(head).commonSuffixWith(added.substring(head)).length
            val gone = removed.substring(head, removed.length - tail)
            val put = added.substring(head, added.length - tail)
            if (gone.isEmpty() && put.isEmpty()) return
            state.revision++
            if (replaying) return
            history.record(at + head, gone, put)
            if (markdown && !own && gone.isEmpty() && put == "\n") newLine = at + head
        }

        override fun afterTextChanged(s: Editable) {
            if (filled >= 0) return
            look?.style(s, start.coerceAtMost(s.length), end.coerceAtMost(s.length))
            val at = newLine
            newLine = -1
            if (at >= 0) history.together(onto = true) { s.continueList(at) }
            noteHistory()
        }
    }

    private companion object {
        const val PREVIEW = "preview.md"
        /** Characters put into the field in one frame. */
        const val PIECE = 32 * 1024
        val DAY_MARK = Color(0xFF9A5200)
        val NIGHT_MARK = Color(0xFFFFB85C)
    }
}
