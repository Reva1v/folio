package app.folio.edit.office

import android.os.SystemClock
import android.text.format.Formatter
import android.util.Log
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.folio.R
import app.folio.edit.EditException
import app.folio.edit.EditFailure
import app.folio.edit.EditHost
import app.folio.edit.Editor
import app.folio.edit.EditorState
import app.folio.edit.ToolBar
import app.folio.edit.ToolButton
import app.folio.edit.ToolDock
import app.folio.exact.edit.OfficeEvent
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeFailure
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.OfficeKind
import app.folio.exact.edit.OfficeSession
import app.folio.exact.edit.Uno
import app.folio.ui.FieldBox
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Message
import app.folio.ui.Type
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/**
 * The common half of the Word, Excel and slides editors: opens the document in the engine, shows it on the canvas with
 * the keyboard, writes it, undoes, and tells the shell what went wrong. On its own it is a plain editor without tools.
 *
 * A subclass makes what it needs for the document in [onOpened], hears every event of the session in [onEvent] (there is
 * one collector, do not start another), hears of another sheet or slide in [onPartChanged], gives its own touches in
 * [gestures], draws over the document in [drawOver], puts heads or thumbnails around it in [Surface] and its tools in
 * [Tools]. What it changes past the canvas it reports with [edited]. Another sheet or slide is shown with
 * [OfficeCanvasState.showPart], commands go through [OfficeCanvasState.run]. What takes more than one command goes
 * through [whole]: nothing else gets in between, and one undo takes it back.
 */
open class OfficeEditor(protected val host: EditHost) : Editor {
    final override val state = EditorState()

    /** Null until the document is open: not yet, or it waits for a password, or it cannot be edited. */
    var canvas by mutableStateOf<OfficeCanvasState?>(null)
        private set

    /** The working copy, for an editor that reads the package itself. */
    protected var work: File? = null
        private set
    private var password: String? = null
    private var death: Job? = null
    private var openedAt = 0L

    /** One thing at a time with the document: a whole action, an undo, a redo, a saving. */
    private val queue = Mutex()
    private val groups = UndoGroups()

    /** Why there is no document to show: a string resource, or 0 when a password is asked for. */
    private var locked by mutableStateOf<Int?>(null)
    private var wrongPassword by mutableStateOf(false)

    /** The session is open and no event of it has been handled yet. */
    protected open fun onOpened(canvas: OfficeCanvasState) {}

    /** Every event of the session, in the engine's order, after the canvas has taken it in. */
    protected open fun onEvent(event: OfficeEvent) {}

    /** Another sheet or slide is on the screen; the engine has been turned to it. */
    protected open fun onPartChanged(index: Int) {}

    protected open fun gestures(canvas: OfficeCanvasState): OfficeGestures = OfficeTouch(canvas)

    /** Puts into the document what the editor still holds outside it: before saving, undo and redo. */
    protected open suspend fun flush() {}

    /** An undo or a redo has been carried out. */
    protected open fun stepped() {}

    /** Drawn over the document, in pixels of the canvas; read states of [canvas] to be drawn again when they change. */
    protected open fun DrawScope.drawOver(canvas: OfficeCanvasState) {}

    /**
     * The document itself. A subclass may put things around or over it: it passes [modifier] (focus and keyboard) on to
     * [OfficeCanvas] and widens [room] by what it covers.
     */
    @Composable
    protected open fun Surface(
        canvas: OfficeCanvasState, room: PaddingValues, night: Boolean, touches: OfficeGestures, modifier: Modifier,
    ) {
        OfficeCanvas(canvas, room, night, touches, modifier) { drawOver(canvas) }
    }

    /** The document was changed: the shell keeps a draft and asks before leaving. */
    fun edited() {
        state.revision++
    }

    // Opening and writing

    final override suspend fun open(work: File) {
        this.work = work
        state.info = "${work.extension.uppercase()} · ${Formatter.formatShortFileSize(host.context, work.length())}"
        load()
    }

    /** Another locale for the engine than that of the app. */
    protected open fun locale(): String? = null

    private suspend fun load() {
        val work = work ?: return
        val session = try {
            OfficeSession.open(host.context, work, locale() ?: LOCALE, password)
        } catch (e: OfficeException) {
            when (e.failure) {
                OfficeFailure.PASSWORD -> ask()
                OfficeFailure.READ_ONLY -> locked = R.string.office_read_only
                else -> throw EditException(shellFailure(e.failure), e)
            }
            return
        }
        val opened = OfficeCanvasState(session, Density(host.context))
        opened.onEdited = ::edited
        opened.onPartChanged = ::onPartChanged
        opened.busy = { state.busy > 0 }
        try {
            onOpened(opened)
            opened.listen(::handle)
            opened.load()
        } catch (e: Throwable) {
            opened.close()
            session.close()
            if (e is OfficeException) throw EditException(shellFailure(e.failure), e)
            throw e
        }
        locked = null
        openedAt = SystemClock.uptimeMillis()
        canvas = opened
        death = host.scope.launch { state.failure = shellFailure(session.died.await()) }
        // An empty new file is there to be typed in.
        if (host.file.size == 0L && opened.kind == OfficeKind.TEXT) opened.showKeyboard()
    }

    /** The document wants a password, or did not take the one it got. */
    private fun ask() {
        val extension = work?.extension?.lowercase()
        // Saved without its password a file would lose its protection without a word: such a file is not edited.
        if (extension !in OfficeFiles.PROTECTED) {
            locked = R.string.office_password_format
            return
        }
        wrongPassword = password != null
        password = null
        locked = 0
    }

    private fun unlock(with: String) {
        if (!OfficeSession.keepsPassword(work?.extension.orEmpty(), with)) {
            locked = R.string.office_password_cannot
            return
        }
        password = with
        state.loading = true
        host.scope.launch {
            try {
                load()
                if (canvas != null) state.say(host.context.getString(R.string.office_password_kept))
            } catch (e: CancellationException) {
                throw e
            } catch (e: EditException) {
                state.failure = e.failure
            }
            state.loading = false
        }
    }

    final override suspend fun write(target: File) {
        val open = canvas ?: throw EditException(EditFailure.UNAVAILABLE)
        // Saving would close the cell under the typing fingers: the draft waits until it is closed.
        if (open.cellOpen) throw EditException(EditFailure.UNAVAILABLE)
        try {
            // Not in the middle of an action: half of it must not get into the file.
            queue.withLock {
                flush()
                open.session.save(target, target.extension.lowercase(), password)
            }
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "not written: ${e.failure}")
            throw EditException(shellFailure(e.failure), e)
        }
    }

    private fun shellFailure(failure: OfficeFailure): EditFailure = when (failure) {
        OfficeFailure.ENGINE_DIED -> EditFailure.ENGINE_DIED
        OfficeFailure.MEMORY -> EditFailure.MEMORY
        OfficeFailure.DAMAGED -> EditFailure.DAMAGED
        OfficeFailure.PASSWORD -> EditFailure.PASSWORD
        // A protected document never gets this far, and a failed save leaves the editor as it is: the shell then shows
        // its own sheet for a failed save.
        OfficeFailure.UNAVAILABLE, OfficeFailure.READ_ONLY, OfficeFailure.NOT_SAVED -> EditFailure.UNAVAILABLE
    }

    private fun handle(event: OfficeEvent) {
        if (event is OfficeEvent.State) {
            when (event.command) {
                ".uno:Undo" -> state.canUndo = event.value == ENABLED
                // Slides offer to «repeat» what the engine did as it opened them
                ".uno:Redo" -> state.canRedo = event.value == ENABLED && state.revision > 0L
                // The net under edited(): a change that nobody reported must not let «Готово» leave without a word.
                // It comes once, with the first change; what the engine does while it opens a file is not one.
                ".uno:ModifiedStatus" -> if (event.value == "true" && openedAt > 0 &&
                    SystemClock.uptimeMillis() - openedAt > LOADING_MILLIS && state.revision == 0L
                ) {
                    edited()
                }
            }
        }
        onEvent(event)
    }

    // Actions and undo

    /** Runs [action] after what runs now; touches and keys are refused until it is done. */
    protected suspend fun <T> queued(action: suspend () -> T): T {
        state.busy++
        try {
            return queue.withLock { action() }
        } finally {
            state.busy--
        }
    }

    /**
     * Carries [action] out as one action of the user, whole: its commands reach the engine with nothing between them,
     * and one undo takes all of them back. Returns how many steps of the engine it made, zero when nothing changed.
     */
    protected suspend fun whole(action: suspend () -> Unit): Int {
        val open = canvas ?: return 0
        return queued {
            open.input.commit()
            val before = steps(open, UNDO)
            action()
            val after = steps(open, UNDO)
            if (before == null || after == null) 0 else groups.note(before, after)
        }
    }

    /**
     * For what is one command: [send] sends it before returning. True when it made a step, false when the engine did
     * not do it. The questions around it are sent at once too, so the order of all that goes to the engine holds.
     */
    protected suspend fun makesStep(send: () -> Unit): Boolean = coroutineScope {
        val open = canvas ?: return@coroutineScope false
        val before = async(start = CoroutineStart.UNDISPATCHED) { steps(open, UNDO) }
        send()
        val after = async(start = CoroutineStart.UNDISPATCHED) { steps(open, UNDO) }
        val old = before.await()?.firstOrNull()
        val new = after.await()?.firstOrNull()
        new != null && new != old
    }

    private suspend fun follow(open: OfficeCanvasState) {
        val part = try {
            open.session.cell().part
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "no current sheet", e)
            return
        }
        if (part != open.part) open.showPart(part)
    }

    /** The engine's list of steps of [command], the one it would take next first; null when it does not answer. */
    private suspend fun steps(open: OfficeCanvasState, command: String): List<String>? {
        val answer = try {
            open.session.ask(command) ?: return null
        } catch (e: OfficeException) {
            Log.w("FolioEdit", "no list of steps", e)
            return null
        }
        return withContext(Dispatchers.Default) {
            try {
                // Nothing to undo comes as an empty string instead of a list.
                val list = JSONObject(answer).optJSONArray("actions")
                // The name of a step may change later, the moment it was made does not.
                val moments = List(list?.length() ?: 0) { list!!.getJSONObject(it).getString("dateTime") }
                // What can be done again is listed the other way round: the next one comes last.
                if (command == REDO) moments.asReversed() else moments
            } catch (e: JSONException) {
                Log.w("FolioEdit", "the engine told something else than its steps", e)
                null
            }
        }
    }

    // The shell

    override fun undo() = step(back = true)

    override fun redo() = step(back = false)

    private fun step(back: Boolean) {
        val open = canvas ?: return
        open.commitCell()
        open.scope.launch {
            queued {
                try {
                    flush()
                } catch (e: OfficeException) {
                    Log.w("FolioEdit", "not flushed: ${e.failure}")
                }
                // While a text of a slide is open, undo works on its letters, and the list is not of them.
                val times = if (open.kind == OfficeKind.SLIDES && open.cursor != null) {
                    1
                } else {
                    val list = steps(open, if (back) UNDO else REDO) ?: return@queued
                    if (back) groups.undo(list) else groups.redo(list)
                }
                if (times == 0) {
                    state.say(host.context.getString(R.string.office_history_end))
                    return@queued
                }
                repeat(times) { open.run(Uno(if (back) "Undo" else "Redo")) }
                // A spreadsheet has turned to the sheet of the change: the screen is there before a touch gets in.
                if (open.kind == OfficeKind.SHEET) follow(open)
                // With an object selected the engine does not tell that a step changed the slide.
                if (open.kind == OfficeKind.SLIDES) open.tiles.dirty(-1, null)
                stepped()
            }
        }
    }

    override fun back(): Boolean {
        val open = canvas ?: return false
        return when {
            open.menu -> {
                open.menu = false
                true
            }
            open.cellOpen -> {
                open.commitCell()
                true
            }
            // Out of the text of an object, then off the object.
            open.kind != OfficeKind.SHEET && (open.target != null || open.kind == OfficeKind.SLIDES && open.cursor != null) -> {
                open.key(OfficeKey.ESCAPE)
                open.hideKeyboard()
                true
            }
            else -> false
        }
    }

    @Composable
    override fun Document(room: PaddingValues, night: Boolean, modifier: Modifier) {
        val why = locked
        val open = canvas
        if (open == null) {
            when (why) {
                null -> Unit
                0 -> Password(room, modifier)
                else -> Message(
                    Icons.Lock,
                    stringResource(if (why == R.string.office_read_only) why else R.string.office_password_title),
                    stringResource(if (why == R.string.office_read_only) R.string.office_read_only_text else why),
                    modifier.padding(room),
                )
            }
            return
        }
        // The keyboard's place may open while a cell is typed in; what is typed must be in the draft of a stopped app.
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { open.commitCell() }
        val keys = Modifier.officeKeyboard(open, open.typing)
        val touches = remember(open) { gestures(open) }
        Surface(
            open, room, night, touches,
            // The shell takes the focus away before it asks about saving: an open cell is closed first.
            modifier.onFocusChanged { if (!it.hasFocus) open.commitCell() }.then(keys),
        )
    }

    @Composable
    private fun Password(room: PaddingValues, modifier: Modifier) {
        val typed = rememberTextFieldState()
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val go = { if (typed.text.isNotEmpty()) unlock(typed.text.toString()) }
        Message(
            Icons.Lock, stringResource(R.string.office_password_title),
            if (wrongPassword) stringResource(R.string.office_password_wrong) else "",
            modifier.padding(room),
        ) {
            val label = stringResource(R.string.office_password_hint)
            FieldBox {
                BasicSecureTextField(
                    typed, Modifier.weight(1f).focusRequester(focus),
                    textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp),
                    cursorBrush = SolidColor(Folio.accentText),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    onKeyboardAction = { go() },
                    decorator = { field ->
                        if (typed.text.isEmpty()) Text(label, color = Folio.textDim, fontSize = 16.sp)
                        field()
                    },
                )
            }
            MainButton(stringResource(R.string.office_password_open), Modifier.fillMaxWidth(), onClick = { go() })
        }
    }

    @Composable
    override fun Tools() {
        val open = canvas ?: return
        val up = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        ToolDock {
            ToolBar {
                ToolButton(
                    stringResource(if (up) R.string.office_keyboard_hide else R.string.office_keyboard_show),
                    icon = if (up) Icons.KeyboardHide else Icons.Keyboard,
                ) { if (up) open.hideKeyboard() else open.showKeyboard() }
            }
        }
    }

    override suspend fun close() {
        death?.cancel()
        canvas?.let {
            it.close()
            it.session.close()
        }
    }

    private companion object {
        const val LOADING_MILLIS = 1_500L

        /** Decides the decimal comma and the «;» between arguments. */
        const val LOCALE = "ru-RU"
        const val ENABLED = "enabled"
        const val UNDO = ".uno:Undo"
        const val REDO = ".uno:Redo"
    }
}
