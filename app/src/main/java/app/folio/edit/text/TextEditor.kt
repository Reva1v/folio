@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package app.folio.edit.text

import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.data.Format
import app.folio.edit.EditException
import app.folio.edit.EditFailure
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorState
import app.folio.ui.EditTokens
import app.folio.ui.Type
import app.folio.viewer.OpenedFile
import app.folio.viewer.ViewerState
import app.folio.viewer.web.BarRoom
import app.folio.viewer.web.WebDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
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
    var field by mutableStateOf(TextFieldState())
        private set
    private var work: File? = null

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
        val opened = TextFieldState(read.text, TextRange.Zero)
        field = opened
        state.info = "${Format.extensionOf(host.file.name).uppercase()} · ${Formatter.formatShortFileSize(host.context, work.length())}"
        state.loading = false
        host.scope.launch {
            snapshotFlow { opened.text.toString() }.distinctUntilChanged().drop(1).collect {
                state.revision++
                history()
            }
        }
    }

    override suspend fun write(target: File) {
        val source = file ?: throw EditException(EditFailure.UNAVAILABLE)
        val text = field.text.toString()
        withContext(Dispatchers.IO) { target.writeBytes(source.bytes(text)) }
    }

    override fun undo() {
        if (field.undoState.canUndo) field.undoState.undo()
        history()
    }

    override fun redo() {
        if (field.undoState.canRedo) field.undoState.redo()
        history()
    }

    private fun history() {
        state.canUndo = field.undoState.canUndo
        state.canRedo = field.undoState.canRedo
    }

    override fun back(): Boolean {
        if (preview == null) return false
        showText()
        return true
    }

    override suspend fun close() {
        preview = null
    }

    fun showText() {
        preview = null
    }

    fun showPreview() {
        val beside = work?.parentFile ?: return
        val text = field.text.toString()
        host.scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching { File(beside, PREVIEW).apply { writeText(text) } }.getOrNull()
            } ?: return@launch
            preview = host.file.copy(uri = Uri.fromFile(written), size = written.length(), page = 1, place = null, doc = null)
        }
    }

    /** One change made by a button: a step of its own for «Отменить». */
    fun change(block: TextFieldBuffer.() -> Unit) = field.edit(block)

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
        val selection = TextSelectionColors(
            handleColor = EditTokens.handle,
            backgroundColor = if (night) EditTokens.selectionNight else EditTokens.selection,
        )
        val style = TextStyle(
            color = sheet.ink,
            fontFamily = if (prose) Type.body.fontFamily else FontFamily.Monospace,
            fontSize = if (prose) 16.sp else 14.sp,
            lineHeight = if (prose) 26.sp else 21.sp,
        )
        val marks = remember(night) { MarkdownLook(if (night) NIGHT_MARK else DAY_MARK) }
        CompositionLocalProvider(LocalTextSelectionColors provides selection) {
            BasicTextField(
                field,
                modifier.fillMaxSize().background(sheet.paper).padding(room).padding(horizontal = if (prose) 24.dp else 12.dp),
                textStyle = style,
                lineLimits = TextFieldLineLimits.MultiLine(),
                cursorBrush = SolidColor(EditTokens.caret),
                inputTransformation = remember(field) { Typing() },
                outputTransformation = if (markdown) marks else null,
            )
        }
    }

    @Composable
    override fun Tools() {}

    /** Keeps out what the file's encoding cannot write, and carries a list on to the next line. */
    private inner class Typing : InputTransformation {
        private val encoder = file?.charset?.takeUnless { it.name().startsWith("UTF") }?.newEncoder()

        override fun TextFieldBuffer.transformInput() {
            if (changes.changeCount != 1) return
            val added = changes.getRange(0)
            val text = asCharSequence().subSequence(added.min, added.max)
            if (encoder != null && !encoder.canEncode(text)) {
                revertAllChanges()
                state.say(host.context.getString(R.string.edit_text_no_letter, file!!.charset.name()))
                return
            }
            if (markdown && added.length == 1 && text[0] == '\n' && changes.getOriginalRange(0).collapsed) continueList(added.min)
        }
    }

    /** The source stays as typed; marks are coloured and headings stand out. */
    private class MarkdownLook(private val mark: Color) : OutputTransformation {
        override fun TextFieldBuffer.transformOutput() {
            val text = asCharSequence()
            for (found in MARKS.findAll(text)) {
                val range = found.range
                addStyle(SpanStyle(color = mark), range.first, range.last + 1)
                if (found.value.startsWith('#')) {
                    val end = text.indexOf('\n', range.first).let { if (it < 0) length else it }
                    val size = if (found.value.trimEnd().length == 1) 22.sp else 18.sp
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = size), range.first, end)
                }
            }
            for (bold in BOLD.findAll(text)) addStyle(SpanStyle(fontWeight = FontWeight.Bold), bold.range.first, bold.range.last + 1)
        }
    }

    private companion object {
        const val PREVIEW = "preview.md"
        val DAY_MARK = Color(0xFF9A5200)
        val NIGHT_MARK = Color(0xFFFFB85C)
        val MARKS = Regex("(?m)^(#{1,6} |[-*] \\[[ xX]] |[-*] |> |\\d+\\. )")
        val BOLD = Regex("\\*\\*[^*\n]+\\*\\*")
    }
}
