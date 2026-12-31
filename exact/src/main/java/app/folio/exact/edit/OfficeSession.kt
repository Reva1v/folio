package app.folio.exact.edit

import android.content.Context
import android.graphics.Bitmap
import android.os.Process
import android.os.RemoteException
import android.util.Log
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import app.folio.exact.ExactViewException
import app.folio.exact.Payload
import app.folio.exact.requireReadable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * A document open in the engine. Units are twips (1/1440 inch), parts count from 0. The functions may be called from
 * any thread; what is not `suspend` returns at once and is carried out in the order of the calls. A suspending one
 * throws [OfficeException] when the engine cannot do it or is gone.
 */
class OfficeSession private constructor(
    private val link: EngineLink,
    private val connection: EngineLink.Connection,
    private val copy: File,
) {
    private val number = numbers.incrementAndGet()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val replies = ConcurrentHashMap<Int, CompletableDeferred<ByteArray?>>()
    private val requests = AtomicInteger()
    private val tiles = TilePool()
    private val parser = EventParser()
    private val incoming = Channel<OfficeEvent>(Channel.UNLIMITED)
    private val flow = MutableSharedFlow<OfficeEvent>()
    private val gone = CompletableDeferred<OfficeFailure>()
    @Volatile private var closed = false

    lateinit var kind: OfficeKind
        private set

    /** In the engine's order. What comes before the first collector is kept for it. */
    val events: SharedFlow<OfficeEvent> = flow.asSharedFlow()

    /** Completes when the engine process is gone while the document is open. Open the draft in a new session then. */
    val died: Deferred<OfficeFailure> get() = gone

    /** Of the engine process, for measuring it. */
    internal val pid: Int get() = connection.pid

    private val client = object : IEditClient.Stub() {
        override fun reply(request: Int, failure: String?, data: Blob?) {
            val waiting = replies.remove(request) ?: return
            if (failure == null) {
                waiting.complete(data?.bytes)
                return
            }
            val reason = OfficeFailure.entries.firstOrNull { it.name == failure } ?: OfficeFailure.ENGINE_DIED
            waiting.completeExceptionally(OfficeException(reason, data?.bytes?.decodeToString()))
        }

        // Binder delivers one-way calls of one object one after another.
        override fun event(type: Int, payload: Blob) {
            parser.parse(type, payload.bytes.decodeToString())?.let(incoming::trySend)
        }
    }

    init {
        scope.launch {
            flow.subscriptionCount.first { it > 0 }
            for (event in incoming) flow.emit(event)
        }
        scope.launch {
            val reason = connection.died.await()
            gone.complete(reason)
            failAll(reason)
        }
    }

    // The document

    /** Of the current part. */
    suspend fun size(): IntSize = EventParser.size(text(call(EditProtocol.SIZE))) ?: IntSize.Zero

    /** For Word one part without a name. */
    suspend fun parts(): List<OfficePart> {
        val list = JSONArray(text(call(EditProtocol.PARTS)))
        return List(list.length()) {
            val part = list.getJSONObject(it)
            OfficePart(part.getString("name"), part.getBoolean("visible"), part.getString("hash"), part.optBoolean("locked"))
        }
    }

    /** Word only. */
    suspend fun pages(): List<IntRect> = EventParser.rects(text(call(EditProtocol.PAGES)))

    suspend fun setPart(part: Int) {
        call(EditProtocol.SET_PART, intArrayOf(part))
    }

    /**
     * Excel: what the current cell holds, after all that was sent before has been carried out. The engine does not
     * repeat a formula equal to the one it told last, so after a move only this says what the new cell holds.
     */
    suspend fun cell(): OfficeCellContent {
        val json = org.json.JSONObject(text(call(EditProtocol.CELL)))
        return OfficeCellContent(json.getInt("part"), json.getString("address"), json.getString("formula"))
    }

    /**
     * Paints [area] over the whole of [into], a mutable ARGB_8888 bitmap, 512 × 512 at best. Cancelling gives the tile
     * up if it was not started. Tiles that touch [visible] go first.
     */
    suspend fun paint(part: Int, area: IntRect, into: Bitmap) {
        require(into.config == Bitmap.Config.ARGB_8888 && into.isMutable) { "a mutable ARGB_8888 bitmap is needed" }
        val buffer = tiles.take(into.width * into.height * 4)
        val request = requests.incrementAndGet()
        val reply = CompletableDeferred<ByteArray?>()
        var painted = false
        try {
            send(request, reply) {
                it.paint(number, request, part, area.values(), into.width, into.height, buffer.memory)
            }
            reply.await()
            painted = true
            // Until the end: the memory goes to the next tile after this.
            withContext(NonCancellable + Dispatchers.Default) { buffer.copyTo(into) }
        } finally {
            if (painted) tiles.give(buffer)
            else {
                if (!reply.isCompleted) tell { it.cancel(number, request) }
                // The engine may be painting into it right now.
                reply.invokeOnCompletion { tiles.give(buffer) }
            }
        }
    }

    /** How many pixels stand for how many twips, for example 512 for the width of a tile. Excel paints by it. */
    fun zoom(pixels: Int, twips: Int) = input(EditProtocol.ZOOM, pixels, twips)

    fun visible(area: IntRect) = input(EditProtocol.VISIBLE, area.left, area.top, area.width, area.height)

    // Input

    fun tap(at: IntOffset, count: Int = 1) = input(EditProtocol.TAP, at.x, at.y, count)

    fun drag(kind: DragKind, at: IntOffset) = input(EditProtocol.DRAG, at.x, at.y, kind.ordinal)

    fun key(key: OfficeKey, shift: Boolean = false) = input(EditProtocol.KEY, key.code or if (shift) SHIFT else 0)

    /** As from a hardware keyboard, with the engine's autocorrection; a line break is Enter. Long texts: [paste]. */
    fun type(text: String) = input(EditProtocol.TYPE, text = text)

    /** The text being composed, underlined, instead of the one before; [done] leaves it in the document. */
    fun compose(text: String, done: Boolean) = input(EditProtocol.COMPOSE, if (done) 1 else 0, text = text)

    /** Characters on both sides of the cursor; an emoji of one code point is one character. */
    fun deleteAround(before: Int, after: Int) = input(EditProtocol.DELETE_AROUND, before, after)

    // Commands

    /**
     * Waits until the engine has carried [command] out; false after [limit] ms, 10 s by itself. True does not mean that
     * something changed: the engine's own word for that is wrong, look at the state and at [OfficeEvent.Dirty].
     */
    suspend fun run(command: Uno, limit: Long = COMMAND_MILLIS): Boolean {
        UnoCatalog.check(command)
        val request = requests.incrementAndGet()
        val reply = CompletableDeferred<ByteArray?>()
        try {
            send(request, reply) { it.command(number, request, ".uno:${command.name}", command.json()) }
            return withTimeoutOrNull(limit) { reply.await() } != null || reply.isCompleted
        } finally {
            if (replies.remove(request) != null) tell { it.cancel(number, request) }
        }
    }

    /** Values of [command], for example «.uno:StyleApply», as JSON. */
    suspend fun ask(command: String): String? {
        UnoCatalog.checkQuestion(command)
        return call(EditProtocol.ASK, text = command)?.decodeToString()
    }

    /** The selection in a text format (plain, html, rtf). */
    suspend fun selected(mime: String = TEXT): ByteArray? = call(EditProtocol.SELECTED, text = mime)

    suspend fun paste(mime: String, data: ByteArray): Boolean {
        val answer = withTimeoutOrNull(PASTE_MILLIS) { call(EditProtocol.PASTE, text = mime, data = data) ?: NOTHING }
        if (answer == null) {
            // It waits inside for a dialog that nobody sees, for ever. The draft is kept by the editor.
            if (link.isAlone(connection)) Process.killProcess(connection.pid)
            throw OfficeException(OfficeFailure.ENGINE_DIED, "the paste did not come back")
        }
        return answer.firstOrNull() == 1.toByte()
    }

    /** Slides: puts [parts] before the one that has the number [before] now; the number of slides for the end. */
    suspend fun moveParts(parts: List<Int>, before: Int) {
        if (parts.isEmpty()) return
        call(EditProtocol.MOVE_PARTS, intArrayOf(before, *parts.toIntArray()))
    }

    /** Slides: 0 page, 2 notes. */
    suspend fun setMode(mode: Int) {
        call(EditProtocol.SET_MODE, intArrayOf(mode))
    }

    /** Slides: JSON about every slide, with «uniqueID» (the hash of its [OfficePart]) and «notes» without line breaks. */
    suspend fun presentation(): String? = call(EditProtocol.PRESENTATION)?.decodeToString()

    /**
     * Slides: the speaker notes of the slide [part], with its line breaks; null when its notes page has no box for them.
     * The engine goes to the notes pages and back, unseen by [events]; text being edited on a slide is left. After it,
     * as after [setNotes], the pictures of the slide on the screen must be painted anew: the engine forgets what was
     * painted and would not tell of its changes any more.
     */
    suspend fun notes(part: Int): String? = call(EditProtocol.NOTES_READ, intArrayOf(part))?.decodeToString()

    /** Slides: writes [text] over the notes of the slide [part], as one step of undo. False when there is no box. */
    suspend fun setNotes(part: Int, text: String): Boolean =
        call(EditProtocol.NOTES_WRITE, intArrayOf(part), data = text.toByteArray())?.firstOrNull() == 1.toByte()

    /**
     * Writes the document as [format] («docx», «xlsx», …) to the new file [to] and checks that something is there. A
     * document that was opened with a password is written without it unless [password] is given here: then the file
     * is encrypted with it, or the call fails. Only for what [keepsPassword] says yes to.
     */
    suspend fun save(to: File, format: String, password: String? = null) {
        if (password != null && !keepsPassword(format, password)) {
            throw OfficeException(OfficeFailure.NOT_SAVED, "the password cannot be kept")
        }
        val data = if (password == null) format else "$format\u0000$password"
        call(EditProtocol.SAVE, text = to.path, data = data.toByteArray())
        withContext(Dispatchers.IO) {
            try {
                requireReadable(to, format)
                // An encrypted package is not a zip: a zip here means that the password was passed over.
                if (password != null && to.inputStream().use { it.read() == 'P'.code }) {
                    to.delete()
                    throw OfficeException(OfficeFailure.NOT_SAVED, "written without the password")
                }
            } catch (error: ExactViewException) {
                to.delete()
                throw OfficeException(OfficeFailure.NOT_SAVED, error.message)
            }
        }
    }

    /** Savings that were asked for before are finished. */
    fun close() {
        if (closed) return
        closed = true
        scope.launch {
            val reply = CompletableDeferred<ByteArray?>()
            val request = requests.incrementAndGet()
            replies[request] = reply
            tell { it.close(number, request) }
            // Nobody answers for a dead process.
            if (gone.isCompleted) reply.complete(null)
            withTimeoutOrNull(CLOSE_MILLIS) { runCatching { reply.await() } }
            leave()
        }
    }

    // Inside

    private fun leave() {
        closed = true
        failAll(OfficeFailure.ENGINE_DIED)
        incoming.close()
        tiles.close()
        link.release(connection)
        copy.delete()
        lock(copy).delete()
        scope.cancel()
    }

    private suspend fun load(locale: String, password: String?) {
        val request = requests.incrementAndGet()
        val reply = CompletableDeferred<ByteArray?>()
        try {
            send(request, reply) { it.open(number, request, copy.path, locale, password, client) }
            val answer = withTimeoutOrNull(OPEN_MILLIS) { reply.await() }
                ?: throw OfficeException(OfficeFailure.ENGINE_DIED, "opening took too long")
            kind = OfficeKind.valueOf(org.json.JSONObject(text(answer)).getString("kind"))
        } catch (error: Throwable) {
            if (!reply.isCompleted) {
                // Loading cannot be interrupted, so the process ends, unless it holds other documents.
                if (link.isAlone(connection)) Process.killProcess(connection.pid)
                else tell { it.close(number, requests.incrementAndGet()) }
            }
            leave()
            throw error
        }
    }

    private suspend fun call(
        operation: Int, numbers: IntArray? = null, text: String? = null, data: ByteArray? = null,
    ): ByteArray? {
        val request = requests.incrementAndGet()
        val reply = CompletableDeferred<ByteArray?>()
        try {
            send(request, reply) { it.call(number, request, operation, numbers, text, data?.let(::Blob)) }
            return reply.await()
        } finally {
            replies.remove(request)
        }
    }

    private fun input(operation: Int, a: Int = 0, b: Int = 0, c: Int = 0, d: Int = 0, text: String? = null) {
        if (!closed) tell { it.input(number, operation, a, b, c, d, text) }
    }

    /** Sends a request whose answer completes [reply]. */
    private inline fun send(request: Int, reply: CompletableDeferred<ByteArray?>, call: (IEditEngine) -> Unit) {
        if (closed) throw OfficeException(OfficeFailure.ENGINE_DIED, "the document is closed")
        replies[request] = reply
        try {
            call(connection.engine)
        } catch (error: RemoteException) {
            replies.remove(request)
            val lost = OfficeException(OfficeFailure.ENGINE_DIED, error.toString())
            reply.completeExceptionally(lost)
            throw lost
        }
        // The process may have died before the request was noted.
        if (gone.isCompleted) failAll(OfficeFailure.ENGINE_DIED)
    }

    /** What needs no answer. A dead process is reported by [died]. */
    private inline fun tell(call: (IEditEngine) -> Unit) {
        try {
            call(connection.engine)
        } catch (error: RemoteException) {
            Log.w("FolioEdit", "the engine is gone", error)
        }
    }

    private fun failAll(reason: OfficeFailure) {
        for (request in replies.keys) replies.remove(request)?.completeExceptionally(OfficeException(reason))
    }

    companion object {
        const val TEXT = "text/plain;charset=utf-8"

        private const val OPEN_MILLIS = 120_000L
        private const val COMMAND_MILLIS = 10_000L

        /** A page of text takes a second or two on a phone. */
        private const val PASTE_MILLIS = 40_000L
        private val NOTHING = ByteArray(0)
        private const val CLOSE_MILLIS = 60_000L

        /** com.sun.star.awt.KeyModifier as VCL adds it to a code. */
        private const val SHIFT = 0x1000

        private const val PREFIX = "engine-"

        private val numbers = AtomicInteger()
        private val live = ConcurrentHashMap.newKeySet<String>()

        /**
         * Whether [save] can write [format] under [password]. The engine takes the password from a list of options
         * that is cut at its own marks, so one that holds such a mark would be saved as something else.
         */
        fun keepsPassword(format: String, password: String): Boolean =
            format.lowercase() in PROTECTABLE && password.isNotEmpty() && password.length <= 255 &&
                password.toByteArray().decodeToString() == password &&
                listOf("\u0000", "PASSWORDEND", ",Watermark=", ",FullSheetPreview=").none { it in password }

        /** Seen encrypted and opened again only with the password (exact/probe/password.py). */
        private val PROTECTABLE = setOf("docx", "xlsx", "pptx")

        /** Whether this build and phone have the engine at all. Reads a small file. */
        fun available(context: Context): Boolean = Payload.read(context.applicationContext) != null

        /**
         * Opens [file] by a copy beside it, which is removed on [close]: LibreOffice finds the lock of a killed process
         * by the name and would open the file for reading only. [locale], for example «ru-RU», decides the decimal
         * comma. Cancelling stops the engine.
         *
         * @throws OfficeException
         */
        suspend fun open(context: Context, file: File, locale: String, password: String? = null): OfficeSession {
            val app = context.applicationContext
            val copy = withContext(Dispatchers.IO) { prepare(app, file) }
            val link = EngineLink.of(app)
            val connection = try {
                link.acquire()
            } catch (error: Throwable) {
                copy.delete()
                throw error
            }
            return OfficeSession(link, connection, copy).apply { load(locale, password) }
        }

        private fun prepare(app: Context, file: File): File {
            if (Payload.read(app) == null) throw OfficeException(OfficeFailure.UNAVAILABLE, "no engine in this build")
            val extension = file.extension.lowercase()
            val folder = file.absoluteFile.parentFile ?: throw OfficeException(OfficeFailure.DAMAGED, "no folder")
            folder.listFiles().orEmpty()
                .filter { it.name.startsWith(PREFIX) || it.name.startsWith(".~lock.$PREFIX") }
                .filter { old -> live.none { it in old.name } }
                .forEach(File::delete)
            val id = UUID.randomUUID().toString()
            live.add(id)
            val copy = File(folder, "$PREFIX$id.$extension")
            try {
                requireReadable(file, extension)
                file.copyTo(copy)
            } catch (error: ExactViewException) {
                throw OfficeException(OfficeFailure.of(error.reason), error.message)
            } catch (error: IOException) {
                copy.delete()
                throw OfficeException(OfficeFailure.MEMORY, error.message)
            }
            return copy
        }

        private fun lock(file: File) = File(file.parentFile, ".~lock.${file.name}#")

        private fun text(bytes: ByteArray?): String = bytes?.decodeToString().orEmpty()

        private fun IntRect.values() = intArrayOf(left, top, width, height)
    }
}
