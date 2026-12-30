package app.folio.exact.edit

import android.os.RemoteException
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A document in the engine process. All functions run on [EngineThread], except [onEvent].
 *
 * LibreOffice carries out keys, taps, composition and commands later, on its own main thread, and everything else at
 * once. So a paste right after a letter could land before it, and even a command and a letter could change places (seen
 * in 1-4 of 25 tries). [settle] waits until what was sent has been carried out: a harmless command is sent after it and
 * its answer awaited.
 */
internal class OpenDocument(val number: Int, val client: IEditClient, private val thread: EngineThread) {
    /** What is still on its way to the document. */
    private enum class Pending {
        NOTHING,

        /** Letters, composition, taps: they keep their order among themselves. */
        INPUT,

        /** A key becomes a command when it is read, and that waits once more. Keys keep their order too. */
        KEY,

        COMMAND,
    }

    var handle = 0L
    var view = 0
    var kind = OfficeKind.TEXT

    /** 0 slides, 2 notes: LibreOffice's EditMode. */
    var mode = 0

    /** x, y, width, height in twips. */
    @Volatile var visible: IntArray? = null

    /** Whether typing changes anything: a lock file or a protected document makes it false. */
    val editable = CompletableFuture<Boolean>()

    private var pending = Pending.NOTHING

    /** Letters may still lie in Word's own buffer, see [flushTyped]. */
    private var typed = false
    private var parts = ""

    /** The sheet or slide that the app knows to be current: what it asked for, or was told last. */
    @Volatile private var known = -1

    /** The current cell as the engine told it last: it says nothing when the new one is equal. */
    @Volatile private var cellAddress = ""
    @Volatile private var cellFormula = ""

    private val lock = Object()
    private val commands = HashMap<String, ArrayDeque<Int>>()
    private var fencesSent = 0
    private var fencesAnswered = 0

    /** An open chart takes all commands and answers none: then fences are not waited for. */
    private var silent = false

    // Input

    fun type(text: String) = text.forEach { character ->
        if (character == '\n') key(OfficeKey.ENTER.code)
        else {
            beforeInput(typing = true)
            LokBridge.key(handle, character.code, 0)
            typed = kind == OfficeKind.TEXT
        }
    }

    fun key(code: Int) {
        if (pending == Pending.COMMAND) settle()
        flushTyped()
        LokBridge.key(handle, 0, code)
        pending = Pending.KEY
    }

    fun tap(x: Int, y: Int, count: Int) {
        beforeInput()
        LokBridge.click(handle, x, y, count)
    }

    fun compose(text: String, done: Boolean) {
        beforeInput()
        LokBridge.compose(handle, text.toByteArray(), done)
    }

    fun deleteAround(before: Int, after: Int) {
        settle()
        LokBridge.deleteAround(handle, before, after)
        // It presses Backspace and Delete, which are already read by now.
        pending = Pending.COMMAND
    }

    /** [arguments] is JSON. The answer goes to [request]. */
    fun command(request: Int, name: String, arguments: String?) {
        settle()
        synchronized(lock) { commands.getOrPut(name, ::ArrayDeque).addLast(request) }
        LokBridge.command(handle, name.toByteArray(), arguments?.toByteArray())
        pending = Pending.COMMAND
    }

    fun forget(request: Int) = synchronized(lock) { commands.values.forEach { it.remove(request) } }

    private fun beforeInput(typing: Boolean = false) {
        if (pending > Pending.INPUT) settle()
        if (!typing) flushTyped()
        pending = Pending.INPUT
    }

    /**
     * On Android, Word keeps a typed letter in a buffer for up to 20 ms while any event waits in its queue, and ours
     * always does (SwEditWin::KeyInput, AndroidSalInstance::AnyInput). Neither saving nor pasting nor a command looks
     * there, so the letter was missing from the file. Any key that is not a letter empties the buffer; the key 0 does
     * nothing else.
     */
    private fun flushTyped() {
        if (!typed) return
        typed = false
        LokBridge.key(handle, 0, 0)
    }

    /** Before a command and before what acts at once: waits until all that was sent has been carried out. */
    fun settle() {
        if (pending == Pending.NOTHING) return
        flushTyped()
        // The first answer: the key was read. The second: the command it became was carried out.
        repeat(if (pending == Pending.KEY) 2 else 1) { fence() }
        pending = Pending.NOTHING
    }

    private fun fence() {
        val number = synchronized(lock) { ++fencesSent }
        LokBridge.command(handle, FENCE.toByteArray(), null)
        val end = System.nanoTime() + (if (silent) SILENT_MILLIS else FENCE_MILLIS) * 1_000_000
        synchronized(lock) {
            while (fencesAnswered < number) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) {
                    if (!silent) Log.w(TAG, "the engine did not answer a fence")
                    silent = true
                    return
                }
                lock.wait(left)
            }
            silent = false
        }
    }

    // Parts

    /** JSON: name, visible and hash of every part, for Word the document is one part. */
    fun parts(): JSONArray {
        val list = JSONArray()
        if (kind == OfficeKind.TEXT) return list.put(JSONObject().put("name", "").put("visible", true).put("hash", ""))
        for (part in 0 until LokBridge.parts(handle)) {
            val info = json(LokBridge.partInfo(handle, part)?.decodeToString())
            list.put(
                JSONObject()
                    .put("name", LokBridge.partName(handle, part)?.decodeToString().orEmpty())
                    .put("visible", info?.optString("visible", "1") != "0")
                    .put("hash", info?.optString("hash").orEmpty())
                    .put("locked", info?.optString("protected") == "1"),
            )
        }
        return list
    }

    /** The app turns to [part]. */
    fun showPart(part: Int) {
        known = part
        LokBridge.setPart(handle, part)
    }

    /**
     * Tells the app when a command added, removed, renamed or moved parts, or left another part current: undo and redo
     * of a spreadsheet go to the sheet of the change and say nothing of it.
     */
    fun checkParts() {
        settle()
        val now = parts().toString()
        // In Word this is the page of the cursor, not a part.
        val current = if (kind == OfficeKind.TEXT) 0 else LokBridge.part(handle)
        if (now == parts && current == known) return
        parts = now
        known = current
        event(EditProtocol.PARTS_CHANGED, current.toString().toByteArray())
    }

    /** Puts [moved] together before the part that is [before] now. */
    fun moveParts(moved: IntArray, before: Int) {
        settle()
        val count = LokBridge.parts(handle)
        // The current slide moves in any case, so it has to be one of them.
        LokBridge.setPart(handle, moved.first())
        for (part in 0 until count) LokBridge.selectPart(handle, part, part in moved)
        LokBridge.moveSelectedParts(handle, before - 1)
        checkParts()
    }

    fun switchMode(wanted: Int) {
        settle()
        LokBridge.setPartMode(handle, if (wanted == NOTES) 1 else 0)
        mode = LokBridge.editMode(handle)
    }

    // Speaker notes: LibreOffice edits them on notes pages of their own, so they are read and written there and the
    // app sees nothing of the trip (exact/probe/notes.py).

    /** While on the notes pages: what the engine says about cursors, frames and pictures is not for the app. */
    @Volatile private var muted = false
    @Volatile private var picked = ""

    fun notes(part: Int): ByteArray? = onNotes(part, reading = true) {
        selectAll()
        LokBridge.selected(handle, PLAIN) ?: ByteArray(0)
    }

    fun setNotes(part: Int, text: ByteArray): Boolean = onNotes(part, reading = false) {
        selectAll()
        if (text.isEmpty()) clearNotes() else LokBridge.paste(handle, PLAIN, text)
        true
    } == true

    /**
     * Emptying a box makes no step of undo, however it is done, and the next undo would take back what was done before.
     * So a space is written over the selected text first: that is a step, and it brings the old text back. Then, in an
     * editing of its own, the space is deleted without one (exact/probe/notes.py).
     */
    private fun clearNotes() {
        LokBridge.paste(handle, PLAIN, SPACE)
        leaveText()
        if (!enterNotes()) return
        selectAll()
        key(OfficeKey.DELETE.code)
    }

    /** Runs [action] with the cursor in the notes of [part]; null when there are none to be in. */
    private fun <T> onNotes(part: Int, reading: Boolean, action: () -> T): T? {
        settle()
        val back = LokBridge.part(handle)
        muted = true
        try {
            LokBridge.setPartMode(handle, 1)
            mode = LokBridge.editMode(handle)
            LokBridge.setPart(handle, part)
            fence()
            val steps = undoSteps()
            if (!enterNotes()) return null
            val result = action()
            leaveText()
            // Entering an empty box counts as a step (it takes the «Click to add Notes» away): reading takes it back.
            if (reading && undoSteps() > steps) {
                LokBridge.command(handle, UNDO.toByteArray(), null)
                pending = Pending.COMMAND
                settle()
            }
            return result
        } finally {
            LokBridge.setPartMode(handle, 0)
            mode = LokBridge.editMode(handle)
            LokBridge.setPart(handle, back)
            fence()
            muted = false
        }
    }

    /** The notes box is the object of the notes page that is not the picture of the slide. */
    private fun enterNotes(): Boolean {
        repeat(NOTES_OBJECTS) {
            picked = ""
            key(OfficeKey.TAB.code)
            settle()
            val type = TYPE.find(picked)?.groupValues?.get(1)?.toIntOrNull()
            if (type != null && type != PAGE_OBJECT) {
                key(OfficeKey.ENTER.code)
                settle()
                return true
            }
        }
        leaveText()
        return false
    }

    private fun selectAll() {
        LokBridge.command(handle, SELECT_ALL.toByteArray(), null)
        pending = Pending.COMMAND
        settle()
    }

    /** Out of the text, then off its box. */
    private fun leaveText() {
        repeat(2) {
            key(OfficeKey.ESCAPE.code)
            settle()
        }
    }

    private fun undoSteps(): Int =
        json(LokBridge.values(handle, UNDO.toByteArray())?.decodeToString())?.optJSONArray("actions")?.length() ?: 0

    // The displayed value of the current cell

    @Volatile private var range = false
    @Volatile private var cellEdited = false
    @Volatile private var objectSelected = false
    private val oneCell get() = kind == OfficeKind.SHEET && !range && !cellEdited && !objectSelected
    private val shownAsked = AtomicBoolean()

    /** LibreOffice has no callback for it, but the current cell is its selection, and that can be read. */
    private fun askShown() {
        if (!oneCell || !shownAsked.compareAndSet(false, true)) return
        thread.post {
            shownAsked.set(false)
            // Sent also when it is the same: the app may have moved to another cell with the same value.
            if (handle != 0L && oneCell) {
                event(EditProtocol.CELL_SHOWN, LokBridge.selected(handle, PLAIN) ?: ByteArray(0))
            }
        }
    }

    // Events

    fun reply(request: Int, data: ByteArray? = null) = send { client.reply(request, null, data?.let(::Blob)) }

    fun event(type: Int, payload: ByteArray) = send { client.event(type, Blob(payload)) }

    private inline fun send(call: () -> Unit) {
        try {
            call()
        } catch (error: RemoteException) {
            Log.w(TAG, "the app is gone", error)
        }
    }

    /** From a thread of LibreOffice, which holds its lock: only notes and passes on. */
    fun onEvent(type: Int, payload: ByteArray) {
        if (type == Lok.GRAPHIC_SELECTION) picked = payload.decodeToString()
        if (muted && type != Lok.UNO_COMMAND_RESULT && type != Lok.WINDOW && type != Lok.STATE_CHANGED) return
        when (type) {
            Lok.UNO_COMMAND_RESULT -> commandDone(payload.decodeToString())
            Lok.WINDOW -> closeDialog(payload.decodeToString())
            // The payload is often empty.
            Lok.DOCUMENT_SIZE_CHANGED -> thread.post(EngineThread.Task(merge = this) {
                if (handle != 0L) event(type, size())
            })
            // In Word this is the page of the cursor, not a part.
            Lok.SET_PART -> if (kind != OfficeKind.TEXT) {
                payload.decodeToString().trim().toIntOrNull()?.let { known = it }
                event(EditProtocol.PARTS_CHANGED, payload)
            }
            in Lok.FORWARDED -> {
                if (type == Lok.STATE_CHANGED && !editable.isDone) {
                    val state = payload.decodeToString()
                    if (state.startsWith(EDITABLE)) editable.complete(state.endsWith("=true"))
                }
                // Noted before the app hears of it.
                when (type) {
                    Lok.CELL_ADDRESS -> cellAddress = payload.decodeToString()
                    Lok.CELL_FORMULA -> cellFormula = payload.decodeToString()
                }
                event(type, payload)
                when (type) {
                    Lok.CELL_ADDRESS -> range = ':' in payload.decodeToString()
                    // The text cursor is seen only while a cell is being typed in.
                    Lok.CURSOR_VISIBLE -> cellEdited = payload.decodeToString() == "true"
                    Lok.GRAPHIC_SELECTION -> objectSelected = !payload.decodeToString().startsWith("EMPTY")
                }
                if (type in CHANGE_CELL) askShown()
            }
        }
    }

    /** The current cell of a spreadsheet; the caller has let the engine carry out what was sent. */
    fun cell(): ByteArray = JSONObject()
        .put("part", LokBridge.part(handle))
        .put("address", cellAddress)
        .put("formula", cellFormula)
        .toString().toByteArray()

    fun size(): ByteArray {
        val size = LokBridge.size(handle)
        return "${size shr 32}, ${size.toInt()}".toByteArray()
    }

    private fun commandDone(payload: String) {
        val name = json(payload)?.optString("commandName").orEmpty()
        val request = synchronized(lock) {
            if (name == FENCE) {
                // After silence nobody knows how many answers were lost.
                fencesAnswered = if (silent) fencesSent else fencesAnswered + 1
                lock.notifyAll()
                return
            }
            commands[name]?.removeFirstOrNull()
        }
        if (request != null) reply(request)
        askShown()
        if (name in CHANGE_PARTS) thread.post { if (handle != 0L) checkParts() }
    }

    /** Nobody can see a dialog of LibreOffice, and an open one holds up the commands that wait for its answer. */
    private fun closeDialog(payload: String) {
        val window = json(payload) ?: return
        if (window.optString("action") != "created" || window.optString("type") != "dialog") return
        val id = window.optString("id").toIntOrNull() ?: return
        Log.w(TAG, "closed a dialog: ${window.optString("title")}")
        thread.post { if (handle != 0L) LokBridge.closeWindow(handle, id) }
    }

    private fun json(text: String?): JSONObject? = try {
        text?.let(::JSONObject)
    } catch (_: JSONException) {
        null
    }

    companion object {
        private const val TAG = "FolioEdit"
        const val NOTES = 2

        /** Does nothing in Word, Excel and slides, and is answered. Not in [UnoCatalog], so no answer is mistaken. */
        private const val FENCE = ".uno:ModifiedStatus"
        private const val EDITABLE = ".uno:EditDoc="
        private val PLAIN = OfficeSession.TEXT.toByteArray()
        private val SPACE = " ".toByteArray()
        private val CHANGE_CELL = setOf(
            Lok.CELL_ADDRESS, Lok.CELL_CURSOR, Lok.CELL_FORMULA, Lok.CURSOR_VISIBLE, Lok.GRAPHIC_SELECTION,
        )
        private const val SELECT_ALL = ".uno:SelectAll"
        private const val UNDO = ".uno:Undo"

        /** SdrObjKind::Page, the picture of the slide on its notes page. */
        private const val PAGE_OBJECT = 28
        private const val NOTES_OBJECTS = 6
        private val TYPE = Regex("\"type\"\\s*:\\s*(\\d+)")
        private const val FENCE_MILLIS = 3_000L
        private const val SILENT_MILLIS = 30L

        private val CHANGE_PARTS = setOf(
            "InsertPage", "DuplicatePage", "DeletePage", "Insert", "Name", "Remove", "DuplicateSheet", "Move", "Hide",
            "Show", "Undo", "Redo",
        ).mapTo(HashSet()) { ".uno:$it" }
    }
}
