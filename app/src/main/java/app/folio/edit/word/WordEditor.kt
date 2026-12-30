package app.folio.edit.word

import android.net.Uri
import android.util.Log
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import app.folio.R
import app.folio.edit.EditHint
import app.folio.edit.EditHost
import app.folio.edit.EditMenuItem
import app.folio.edit.ToolDock
import app.folio.edit.office.OfficeCanvas
import app.folio.edit.office.OfficeCanvasState
import app.folio.edit.office.OfficeEditor
import app.folio.edit.office.OfficeGestures
import app.folio.edit.office.OfficeTouch
import app.folio.exact.edit.OfficeEvent
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import app.folio.ui.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** What stands in the keyboard's place. */
internal enum class WordPanel { NONE, FORMAT, INSERT }

/** A question before something is put into the document. */
internal sealed interface WordQuestion {
    data object Table : WordQuestion
    class Link(val text: String) : WordQuestion
}

/** The Word editor: the engine's canvas with the tools, the panels and the search of docs/design/editing/WordEdit. */
internal class WordEditor(host: EditHost) : OfficeEditor(host) {
    var panel by mutableStateOf(WordPanel.NONE)
        private set

    /** The tab of the panel «Формат»: false for «Текст», true for «Абзац». */
    var paragraphTab by mutableStateOf(false)
    var question by mutableStateOf<WordQuestion?>(null)
        private set
    var search by mutableStateOf<WordSearch?>(null)
        private set

    private var document by mutableStateOf(WordDocument.Empty)
    private var engineFonts by mutableStateOf(emptyList<String>())
    private var engineStyles by mutableStateOf(emptyList<String>())

    /** The fonts of the document, then those of the phone. */
    val fonts by derivedStateOf { WordFonts.offered(document.fonts, engineFonts) }
    val styles by derivedStateOf { WordStyles.offered(document.styles, engineStyles) }

    override fun onOpened(canvas: OfficeCanvasState) {
        val file = work ?: return
        canvas.scope.launch { document = withContext(Dispatchers.IO) { WordDocument.read(file) } }
        canvas.scope.launch {
            values(canvas, ".uno:CharFontName") { engineFonts = it.getJSONObject("commandValues").keys().asSequence().toList() }
            values(canvas, ".uno:StyleApply") {
                val names = it.getJSONObject("commandValues").getJSONArray("ParagraphStyles")
                engineStyles = List(names.length()) { i -> names.getString(i) }
            }
        }
    }

    /** Without its lists the panel offers what the document says, so a failure here is only noted. */
    private suspend fun values(canvas: OfficeCanvasState, command: String, take: (JSONObject) -> Unit) {
        try {
            take(JSONObject(canvas.session.ask(command) ?: return))
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "$command got no answer", e)
        } catch (e: JSONException) {
            Log.w("FolioEdit", "$command gave something else", e)
        }
    }

    override fun onEvent(event: OfficeEvent) {
        if (event is OfficeEvent.Found) search?.found(event.json)
    }

    // What the engine says about the place of the cursor

    fun on(command: String): Boolean = canvas?.state(".uno:$command") == "true"

    fun value(command: String): String = canvas?.state(".uno:$command").orEmpty()

    fun enabled(command: String): Boolean = canvas?.state(".uno:$command") != "disabled"

    /** The engine offers to delete a table only while the cursor is in one. */
    val inTable: Boolean get() = canvas?.state(".uno:DeleteTable") == "enabled"

    val marked: Boolean get() = value("CharBackColor").toLongOrNull()?.let { it >= 0 } == true

    // Commands

    fun run(command: String, vararg args: Pair<String, UnoArg>) {
        val open = canvas ?: return
        val uno = Uno(command, mapOf(*args))
        open.menu = false
        open.scope.launch { open.run(uno) }
    }

    fun colour(rgb: Long) = run("Color", "Color" to UnoArg.number(rgb))

    fun highlight(rgb: Long) = run("CharBackColor", "CharBackColor" to UnoArg.number(rgb))

    fun size(points: Float) = run("FontHeight", "FontHeight.Height" to UnoArg.real(points.toDouble()))

    /** A font the phone cannot show is not applied: the engine would take its name and draw something else. */
    fun font(font: WordFont) {
        if (!font.here) {
            state.say(host.context.getString(R.string.word_font_missing, font.name))
            return
        }
        run("CharFontName", "CharFontName.FamilyName" to UnoArg.text(font.name))
    }

    fun style(name: String) {
        val open = canvas ?: return
        open.scope.launch {
            // Over a part of one paragraph the engine would cut that part off as a heading in the line. Word styles
            // the whole paragraph then, so the cursor is put at the start of the selection first.
            val first = open.selection.areas.firstOrNull()
            if (first != null) {
                val text = selected(open)
                if (text != null && '\n' !in text.trimEnd('\n')) open.tap(IntOffset(first.left + 1, first.center.y))
            }
            open.run(Uno("StyleApply", mapOf("Style" to UnoArg.text(name), "FamilyName" to UnoArg.text("ParagraphStyles"))))
        }
    }

    private suspend fun selected(open: OfficeCanvasState): String? {
        open.input.commit()
        return try {
            open.session.selected()?.decodeToString()
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "no selection", e)
            null
        }
    }

    /** A row, a column or the table: said with «Отменить». */
    fun delete(command: String, said: Int) {
        val open = canvas ?: return
        open.scope.launch {
            if (open.run(Uno(command))) state.say(host.context.getString(said), undo = true)
        }
    }

    // Panels and questions

    fun togglePanel(wanted: WordPanel) {
        val open = canvas ?: return
        if (panel == wanted) return closePanel()
        open.menu = false
        open.hideKeyboard()
        panel = wanted
    }

    /** Back to the keyboard. */
    fun closePanel() {
        panel = WordPanel.NONE
        canvas?.showKeyboard()
    }

    fun dismiss() {
        question = null
    }

    fun askTable() {
        panel = WordPanel.NONE
        question = WordQuestion.Table
    }

    fun askLink() {
        val open = canvas ?: return
        panel = WordPanel.NONE
        open.scope.launch {
            var text = ""
            val areas = open.selection.areas
            if (areas.isNotEmpty()) {
                val chosen = selected(open)?.trimEnd('\n').orEmpty()
                // A link in place of several paragraphs would take them away: it goes after them instead.
                if ('\n' in chosen) open.tap(IntOffset(areas.last().right, areas.last().center.y)) else text = chosen
            }
            question = WordQuestion.Link(text)
        }
    }

    // Inserts

    /** With an object chosen an insert would replace it. */
    private fun leaveObject(open: OfficeCanvasState) {
        if (open.target != null && open.cursor == null) open.key(OfficeKey.ESCAPE)
    }

    private fun insert(command: Uno, keyboard: Boolean = true, then: suspend (OfficeCanvasState) -> Unit = {}) {
        val open = canvas ?: return
        question = null
        panel = WordPanel.NONE
        leaveObject(open)
        open.scope.launch {
            if (open.run(command)) then(open)
            if (keyboard) open.showKeyboard()
        }
    }

    fun insertTable(rows: Int, columns: Int) = insert(
        Uno("InsertTable", mapOf("Columns" to UnoArg.number(columns.toLong()), "Rows" to UnoArg.number(rows.toLong()))),
    )

    fun insertLink(text: String, address: String) = insert(
        Uno("SetHyperlink", mapOf("Hyperlink.Text" to UnoArg.text(text), "Hyperlink.URL" to UnoArg.text(address))),
    )

    fun insertPageBreak() = insert(Uno("InsertPagebreak"))

    fun insertPicture() {
        val open = canvas ?: return
        panel = WordPanel.NONE
        host.scope.launch {
            val picked = host.pickImage() ?: return@launch
            val ready = withContext(Dispatchers.IO) { WordPictures.prepare(picked) }
            if (ready == null) {
                state.say(host.context.getString(R.string.word_picture_failed))
                return@launch
            }
            // The document may have been opened anew while the picker was on the screen.
            if (canvas !== open) return@launch
            // The engine shrinks a picture wider than the text to its width. The new one is left chosen, with its
            // frame, so the keyboard stays away.
            insert(
                Uno("InsertGraphic", mapOf("FileName" to UnoArg.text(Uri.fromFile(ready).toString()))),
                keyboard = false,
            ) {
                state.say(host.context.getString(R.string.word_picture_added), undo = true)
                // Its frame comes a moment after the answer; a picture put below the screen is brought into view.
                delay(SETTLED_MILLIS)
                it.target?.let { picture -> it.reveal(picture.area) }
            }
        }
    }

    // Find and replace

    private fun openSearch() {
        val open = canvas ?: return
        if (search != null) return
        panel = WordPanel.NONE
        open.menu = false
        open.hideKeyboard()
        open.handles = false
        val opened = WordSearch(open, state, host.context)
        search = opened
        open.scope.launch {
            // Word starts with the selected word.
            if (!open.selection.isEmpty) {
                selected(open)?.takeIf { '\n' !in it && it.length <= MOST_PREFILLED }?.let(opened::start)
            }
        }
    }

    fun closeSearch() {
        search?.close()
        search = null
        canvas?.handles = true
    }

    // The shell

    override fun menu(): List<EditMenuItem> = listOf(EditMenuItem(Icons.Search, R.string.word_find) { openSearch() })

    override fun back(): Boolean = when {
        search != null -> {
            closeSearch()
            true
        }
        panel != WordPanel.NONE -> {
            panel = WordPanel.NONE
            true
        }
        else -> super.back()
    }

    override fun gestures(canvas: OfficeCanvasState): OfficeGestures = WordTouch(canvas)

    /** While a panel or the search is open a touch moves the cursor and leaves the keyboard away. */
    private inner class WordTouch(canvas: OfficeCanvasState) : OfficeTouch(canvas) {
        private val quiet get() = panel != WordPanel.NONE || search != null

        override fun tap(at: IntOffset, count: Int) {
            if (!quiet) return super.tap(at, count)
            canvas.menu = false
            canvas.tap(at, count)
        }

        override fun hold(at: IntOffset) {
            if (!quiet) return super.hold(at)
            canvas.menu = false
            canvas.tap(at, 2)
        }
    }

    @Composable
    override fun Surface(
        canvas: OfficeCanvasState, room: PaddingValues, night: Boolean, touches: OfficeGestures, modifier: Modifier,
    ) {
        OfficeCanvas(canvas, room, night, touches, modifier) { search?.run { draw(night) } }
    }

    @Composable
    override fun Tools() {
        val open = canvas ?: return
        // Told only when the keyboard comes or goes, not for every frame of its way.
        val density = LocalDensity.current
        val ime = WindowInsets.ime
        val up by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
        // The keyboard asked for by anything else takes the place of the panel again.
        LaunchedEffect(open) {
            snapshotFlow { open.keyboardAsked }.drop(1).collect { panel = WordPanel.NONE }
        }
        // The panel may stand where the keyboard did not: the line under the cursor stays in sight.
        LaunchedEffect(open, panel) {
            if (panel != WordPanel.NONE) {
                delay(SETTLED_MILLIS)
                open.cursor?.let { open.reveal(it) }
            }
        }
        val content: (@Composable ColumnScope.() -> Unit)? = when (panel) {
            WordPanel.NONE -> null
            WordPanel.FORMAT -> {
                { FormatPanel(this@WordEditor) }
            }
            WordPanel.INSERT -> {
                { InsertPanel(this@WordEditor) }
            }
        }
        val found = search
        ToolDock(panel = content) {
            if (found != null) {
                FindBar(found, open, onClose = ::closeSearch)
            } else {
                EditHint("word", stringResource(R.string.word_hint))
                WordToolBar(this@WordEditor, open, up)
            }
        }
        when (val asked = question) {
            null -> Unit
            WordQuestion.Table -> TableSheet(this)
            is WordQuestion.Link -> LinkSheet(this, asked.text)
        }
    }

    private companion object {
        const val MOST_PREFILLED = 100
        const val SETTLED_MILLIS = 300L
    }
}
