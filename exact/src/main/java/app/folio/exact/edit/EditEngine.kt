package app.folio.exact.edit

import android.content.Context
import android.icu.util.ULocale
import android.net.Uri
import android.os.Process
import android.os.RemoteException
import android.os.SharedMemory
import android.telephony.TelephonyManager
import android.util.Log
import app.folio.exact.Engine
import app.folio.exact.ExactViewException
import org.json.JSONObject
import org.libreoffice.kit.LibreOfficeKit
import java.io.File
import java.util.Currency
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** LibreOffice in the `:edit` process: starts it, opens documents and carries out what [OfficeSession] asks for. */
internal class EditEngine(private val context: Context) : IEditEngine.Stub(), LokBridge.Listener {
    private val thread = EngineThread()
    private val documents = ConcurrentHashMap<Int, OpenDocument>()

    /** Set on the engine's thread. */
    @Volatile private var office = 0L

    /** On the engine's thread. */
    private var active: OpenDocument? = null

    /** The document being loaded: LibreOffice asks for the password in the middle of it, on any thread. */
    @Volatile private var loading: Loading? = null

    private class Loading(val password: String?) {
        @Volatile var asked = false
        var given = false
    }

    override fun pid(): Int = Process.myPid()

    // Opening and closing

    override fun open(
        document: Int, request: Int, path: String, locale: String, password: String?, client: IEditClient,
    ) = thread.post {
        val opened = OpenDocument(document, client, thread)
        try {
            start()
            load(opened, path, locale, password)
            val answer = JSONObject().put("kind", opened.kind.name)
            opened.reply(request, answer.toString().toByteArray())
        } catch (error: Throwable) {
            Log.e(TAG, "cannot open", error)
            discard(opened)
            fail(client, request, error, if (office == 0L) OfficeFailure.UNAVAILABLE else OfficeFailure.DAMAGED)
            // A start that failed leaves the library in an unknown state: the next document gets a new process.
            if (office == 0L) Process.killProcess(Process.myPid())
        }
    }

    private fun start() {
        if (office != 0L) return
        Engine.start(context, folder = "edit-engine", scratch = "edit-engine-tmp", settings = SETTINGS + currency(context))
        System.loadLibrary("folio_lok")
        LokBridge.listener = this
        val handle = LibreOfficeKit.getLibreOfficeKitHandle()
        office = LokBridge.attach(handle)
        if (office == 0L) throw OfficeException(OfficeFailure.UNAVAILABLE, "another version of LibreOffice")
    }

    private fun load(document: OpenDocument, path: String, locale: String, password: String?) {
        val attempt = Loading(password)
        loading = attempt
        document.handle = try {
            LokBridge.load(office, url(path), "Language=$locale".toByteArray())
        } finally {
            loading = null
        }
        if (document.handle == 0L) {
            val message = LokBridge.error(office)?.decodeToString().orEmpty()
            throw OfficeException(
                when {
                    attempt.asked -> OfficeFailure.PASSWORD
                    "bad_alloc" in message || "out of memory" in message.lowercase() -> OfficeFailure.MEMORY
                    else -> OfficeFailure.DAMAGED
                },
                message,
            )
        }
        active = document
        document.view = LokBridge.view(document.handle)
        // LibreOfficeKitDocumentType: text, spreadsheet, presentation, drawing, other.
        document.kind = OfficeKind.entries.getOrNull(LokBridge.type(document.handle))
            ?: throw OfficeException(OfficeFailure.DAMAGED, "neither a text, a spreadsheet nor slides")
        documents[document.number] = document
        LokBridge.start(document.handle, document.number, RENDERING.toByteArray())
        val editable = try {
            document.editable.get(EDITABLE_SECONDS, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            Log.w(TAG, "the engine does not say whether the document can be edited")
            true
        }
        if (!editable) throw OfficeException(OfficeFailure.READ_ONLY, "the document is protected against changes")
        document.checkParts()
    }

    override fun close(document: Int, request: Int) {
        dropTiles { it.document.number == document }
        // After the savings that still wait.
        thread.postLate {
            val open = documents[document] ?: return@postLate
            discard(open)
            open.reply(request)
        }
    }

    private fun discard(document: OpenDocument) {
        documents.remove(document.number)
        val handle = document.handle
        if (handle == 0L) return
        activate(document)
        document.handle = 0
        active = null
        LokBridge.destroy(handle)
    }

    /** Several documents share one engine, which has one current view. */
    private fun activate(document: OpenDocument) {
        if (active === document) return
        // What the other one still has to do is not for the new view.
        active?.takeIf { it.handle != 0L }?.settle()
        LokBridge.setView(document.handle, document.view)
        active = document
    }

    // Requests

    /** Runs [action] on the engine's thread if the document is still open. */
    private fun with(number: Int, action: (OpenDocument) -> Unit): () -> Unit = {
        documents[number]?.let {
            activate(it)
            action(it)
        }
    }

    private fun answer(number: Int, request: Int, otherwise: OfficeFailure, action: (OpenDocument) -> ByteArray?) =
        with(number) { document ->
            try {
                document.reply(request, action(document))
            } catch (error: Throwable) {
                Log.e(TAG, "a request failed", error)
                fail(document.client, request, error, otherwise)
            }
        }

    private fun fail(client: IEditClient, request: Int, error: Throwable, otherwise: OfficeFailure) {
        val failure = when (error) {
            is OfficeException -> error.failure
            is ExactViewException -> OfficeFailure.of(error.reason)
            is OutOfMemoryError -> OfficeFailure.MEMORY
            else -> otherwise
        }
        try {
            client.reply(request, failure.name, Blob(error.message.orEmpty().toByteArray()))
        } catch (gone: RemoteException) {
            Log.w(TAG, "the app is gone", gone)
        }
    }

    override fun input(document: Int, operation: Int, a: Int, b: Int, c: Int, d: Int, text: String?) {
        // Before the queue, so that it counts for the tiles that wait already.
        if (operation == EditProtocol.VISIBLE) documents[document]?.visible = intArrayOf(a, b, c, d)
        val merge = when (operation) {
            EditProtocol.DRAG -> if (c in ENDS) "$document drag $c" else null
            EditProtocol.ZOOM, EditProtocol.VISIBLE -> "$document view $operation"
            else -> null
        }
        thread.post(EngineThread.Task(merge, with(document) {
            when (operation) {
                EditProtocol.TAP -> it.tap(a, b, c)
                EditProtocol.KEY -> it.key(a)
                EditProtocol.TYPE -> it.type(text.orEmpty())
                EditProtocol.COMPOSE -> it.compose(text.orEmpty(), done = a != 0)
                EditProtocol.DELETE_AROUND -> it.deleteAround(a, b)
                EditProtocol.DRAG -> {
                    it.settle()
                    when (DragKind.entries[c]) {
                        DragKind.TEXT_START -> LokBridge.selectText(it.handle, 0, a, b)
                        DragKind.TEXT_END -> LokBridge.selectText(it.handle, 1, a, b)
                        DragKind.OBJECT_START -> LokBridge.dragObject(it.handle, 0, a, b)
                        DragKind.OBJECT_END -> LokBridge.dragObject(it.handle, 1, a, b)
                    }
                }
                EditProtocol.ZOOM -> LokBridge.zoom(it.handle, a, b)
                EditProtocol.VISIBLE -> LokBridge.visibleArea(it.handle, a, b, c, d)
            }
        }))
    }

    override fun command(document: Int, request: Int, name: String, arguments: String?) =
        thread.post(with(document) { it.command(request, name, arguments) })

    override fun call(document: Int, request: Int, operation: Int, numbers: IntArray?, text: String?, data: Blob?) {
        val values = numbers ?: IntArray(0)
        val words = text.orEmpty()
        val bytes = data?.bytes ?: ByteArray(0)
        if (operation == EditProtocol.SAVE) {
            thread.postLate(answer(document, request, OfficeFailure.NOT_SAVED) {
                save(it, File(words), bytes)
                null
            })
            return
        }
        thread.post(answer(document, request, OfficeFailure.UNAVAILABLE) {
            it.settle()
            when (operation) {
                EditProtocol.SIZE -> it.size()
                EditProtocol.CELL -> it.cell()
                EditProtocol.PARTS -> it.parts().toString().toByteArray()
                EditProtocol.PAGES -> LokBridge.pageRectangles(it.handle)
                EditProtocol.SET_PART -> {
                    it.showPart(values[0])
                    null
                }
                EditProtocol.ASK -> LokBridge.values(it.handle, words.toByteArray())
                EditProtocol.SELECTED -> LokBridge.selected(it.handle, words.toByteArray())
                EditProtocol.PASTE -> {
                    val pasted = LokBridge.paste(it.handle, words.toByteArray(), bytes)
                    if (pasted) TRUE else FALSE
                }
                EditProtocol.MOVE_PARTS -> {
                    it.moveParts(values.copyOfRange(1, values.size), before = values[0])
                    null
                }
                EditProtocol.SET_MODE -> {
                    it.switchMode(values[0])
                    null
                }
                EditProtocol.PRESENTATION -> LokBridge.presentationInfo(it.handle)
                EditProtocol.NOTES_READ -> it.notes(values[0])
                EditProtocol.NOTES_WRITE -> if (it.setNotes(values[0], bytes)) TRUE else FALSE
                else -> error("unknown operation $operation")
            }
        })
    }

    /** [data] is the format, then after a zero byte the password to keep the file under, if it has one. */
    private fun save(document: OpenDocument, target: File, data: ByteArray) {
        val zero = data.indexOf(0.toByte())
        val format = if (zero < 0) data else data.copyOfRange(0, zero)
        val password = if (zero < 0) null else data.copyOfRange(zero + 1, data.size).decodeToString()
        // In the form LibreOffice takes it from: the leading comma and the end mark are not decoration.
        val options = password?.let { ",Password=${it}PASSWORDEND" }.orEmpty()
        document.settle()
        // The engine would make the folder and call it a success.
        if (target.parentFile?.isDirectory != true) throw OfficeException(OfficeFailure.NOT_SAVED, "no such folder")
        val done = LokBridge.save(document.handle, url(target.path), format, options.toByteArray())
        if (done && target.length() > 0) return
        // What LibreOffice says may quote the options: not with a password in them.
        val message = if (password == null) LokBridge.error(office)?.decodeToString().orEmpty() else ""
        target.delete()
        throw OfficeException(OfficeFailure.NOT_SAVED, message)
    }

    // Tiles

    private inner class Tile(
        val document: OpenDocument, val request: Int, val part: Int, val area: IntArray,
        val width: Int, val height: Int, val memory: SharedMemory,
    ) : EngineThread.Tile {
        override val visible: Boolean
            get() {
                val screen = document.visible ?: return true
                return area[0] < screen[0] + screen[2] && screen[0] < area[0] + area[2] &&
                    area[1] < screen[1] + screen[3] && screen[1] < area[1] + area[3]
            }

        override fun run() {
            try {
                if (document.handle == 0L) throw OfficeException(OfficeFailure.ENGINE_DIED, "closed")
                activate(document)
                // Otherwise painting could keep a letter waiting for longer than this tile.
                document.settle()
                val pixels = memory.mapReadWrite()
                try {
                    val (x, y, w, h) = area
                    check(LokBridge.paint(document.handle, pixels, part, document.mode, width, height, x, y, w, h))
                } finally {
                    SharedMemory.unmap(pixels)
                }
                document.reply(request)
            } catch (error: Throwable) {
                Log.e(TAG, "a tile failed", error)
                fail(document.client, request, error, OfficeFailure.UNAVAILABLE)
            } finally {
                memory.close()
            }
        }

        fun drop() {
            memory.close()
            try {
                document.client.reply(request, EditProtocol.CANCELLED, null)
            } catch (gone: RemoteException) {
                Log.w(TAG, "the app is gone", gone)
            }
        }
    }

    override fun paint(
        document: Int, request: Int, part: Int, area: IntArray, width: Int, height: Int, target: SharedMemory,
    ) {
        val open = documents[document]
        if (open == null) target.close()
        else thread.paint(Tile(open, request, part, area, width, height, target))
    }

    override fun cancel(document: Int, request: Int) {
        dropTiles { it.request == request }
        documents[document]?.forget(request)
    }

    private fun dropTiles(which: (Tile) -> Boolean) =
        thread.removeTiles { which(it as Tile) }.forEach { (it as Tile).drop() }

    // From the engine

    override fun onEvent(document: Int, type: Int, payload: ByteArray) {
        if (document != 0) documents[document]?.onEvent(type, payload)
        else if (type == Lok.DOCUMENT_PASSWORD || type == Lok.DOCUMENT_PASSWORD_TO_MODIFY) {
            val attempt = loading
            // Asked again, it was wrong. A document locked only against changes opens without it, for reading.
            val password = attempt?.password.takeIf { attempt?.given == false }
            attempt?.given = true
            if (type == Lok.DOCUMENT_PASSWORD) attempt?.asked = true
            LokBridge.setPassword(office, payload, password?.toByteArray())
        }
    }

    private companion object {
        const val TAG = "FolioEdit"
        const val EDITABLE_SECONDS = 10L

        /** The frame around the text of an object, painted into the tiles under our own frame: as pale as it gets. */
        val SETTINGS = mapOf(
            ("/org.openoffice.Office.Common/Drawinglayer" to "TransparentSelectionPercent") to "90",
            // 100 by default: a filter alone makes a step for every run of rows it hides, up to 300 of them.
            ("/org.openoffice.Office.Common/Undo" to "Steps") to "500",
        )

        /**
         * The money of the country the phone is in, which its language does not tell: «UAH-uk-UA». Without it the
         * engine writes dollars. Nothing when the country or its money is not known.
         */
        fun currency(context: Context): Map<Pair<String, String>, String> {
            val phone = context.getSystemService(TelephonyManager::class.java)
            val country = listOf(phone?.simCountryIso, phone?.networkCountryIso, Locale.getDefault().country)
                .firstOrNull { !it.isNullOrBlank() }?.uppercase(Locale.ROOT) ?: return emptyMap()
            val money = runCatching { Currency.getInstance(Locale.Builder().setRegion(country).build()) }.getOrNull()
                ?: return emptyMap()
            val language = ULocale.addLikelySubtags(ULocale("und_$country")).language
            val node = "/org.openoffice.Setup/L10N"
            return mapOf(
                (node to "ooSetupCurrency") to "${money.currencyCode}-$language-$country",
                // «Money» of a cell without a country of its own follows this one, not the currency above
                (node to "ooSetupSystemLocale") to "$language-$country",
            )
        }

        /** Red lines under words need dictionaries, which are not here, and cost time. */
        const val RENDERING = """{".uno:SpellOnline":{"type":"boolean","value":"false"}}"""

        /** The drags that come with every frame. */
        val ENDS = setOf(DragKind.TEXT_START.ordinal, DragKind.TEXT_END.ordinal)
        val TRUE = byteArrayOf(1)
        val FALSE = byteArrayOf(0)

        fun url(path: String): ByteArray = Uri.fromFile(File(path)).toString().toByteArray()
    }
}
