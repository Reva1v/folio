package app.folio.edit.pdf

import android.graphics.PointF
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.pdf.PdfDocument
import androidx.pdf.SandboxedPdfLoader
import app.folio.R
import app.folio.edit.EditException
import app.folio.edit.EditFailure
import app.folio.edit.EditHost
import app.folio.edit.EditMenuItem
import app.folio.edit.Editor
import app.folio.edit.EditorState
import app.folio.ui.Icons
import app.folio.viewer.pdf.PagesState
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class Tool { MARKER, PEN, ERASER, TEXT, NOTE }

internal enum class Sheet { SIGNATURES, PAD, SIGNED }

/** The pages as the screen has them now: a copy without our marks, and which pages of the model it holds. */
internal class Shown(val document: PdfDocument, val pages: List<PdfPageRef>)

/** A place of the screen on a page: [index] of the shown pages, [point] as the model counts it. */
internal class Place(val index: Int, val ref: PdfPageRef, val shape: PageShape, val point: Pt)

internal class PdfEditor(val host: EditHost) : Editor {
    override val state = EditorState()

    val context get() = host.context
    val fileName get() = host.file.name
    private val font by lazy { context.resources.openRawResource(R.font.onest).use { it.readBytes() } }
    private val writer by lazy { PdfWriter(font) }
    val widths get() = writer.widths

    private lateinit var work: File
    private var password: String? = null
    private var content: PdfContent? = null
    private var history = PdfHistory(PdfModel(emptyList()))
    private val added = ArrayList<File>()
    private val addedShapes = ArrayList<List<PageShape>>()
    private var lastId = 0
    private var copies = 0
    private val showing = Mutex()

    var model by mutableStateOf(PdfModel(emptyList()))
        private set
    var shown by mutableStateOf<Shown?>(null)
        private set

    /** The file asks for a password that we do not have. */
    var locked by mutableStateOf(false)
        private set
    var wrongPassword by mutableStateOf(false)
        private set

    var tool by mutableStateOf<Tool?>(Tool.MARKER)
    var kind by mutableStateOf(TextKind.HIGHLIGHT)
    var markerColor by mutableStateOf(Inks.marker.first())
    var lineColor by mutableStateOf(Inks.lines.first())
    var penColor by mutableStateOf(Inks.pen.first())
    var penWidth by mutableStateOf(Inks.widths[1])

    /** The mark under the finger, not yet in the model, and what the eraser has passed over. */
    var live by mutableStateOf<PdfMark?>(null)
    var erasing by mutableStateOf(emptySet<Int>())

    var textColor by mutableStateOf(Inks.pen.first())
    var textSize by mutableStateOf(14f)

    /** The chosen text box, note or signature, and what the keyboard types into. */
    var selected by mutableStateOf<Int?>(null)
    var typing by mutableStateOf<Typing?>(null)

    var sheet by mutableStateOf<Sheet?>(null)
    var signatures by mutableStateOf(emptyList<KeptSignature>())
    /** A field with a list of values whose list is open. */
    var choosing by mutableStateOf<Int?>(null)

    var organising by mutableStateOf(false)
    var picked by mutableStateOf(emptySet<Int>())
    /** The user was told what changing pages does to an electronic signature. */
    var warned = false
    val signed get() = content?.signed == true

    val fields: List<FieldSpot> get() = content?.fields.orEmpty()

    var view: PagesState? = null
    /** The page to show when the pages are laid out again. */
    var at: Int? = null

    fun newId() = ++lastId

    fun string(id: Int, vararg values: Any): String = context.getString(id, *values)

    // Opening and writing

    override suspend fun open(work: File) {
        this.work = work
        withContext(Dispatchers.IO) { PDFBoxResourceLoader.init(context.applicationContext) }
        load()
    }

    private suspend fun load() {
        try {
            val read = withContext(Dispatchers.IO) {
                widths
                openPdf(work, password).use { readPdf(it) }
            }
            content = read
            history = PdfHistory(read.start)
            model = read.start
            lastId = read.shapes.size + read.origins.size
            at = read.start.pages.getOrNull(host.file.page - 1)?.id
            state.info = "PDF · " + Formatter.formatShortFileSize(context, host.file.size)
            show(read.start.pages)
            locked = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: InvalidPasswordException) {
            wrongPassword = password != null
            password = null
            locked = true
        } catch (e: OutOfMemoryError) {
            throw EditException(EditFailure.MEMORY, e)
        } catch (e: Exception) {
            throw EditException(EditFailure.DAMAGED, e)
        }
    }

    fun unlock(with: String) {
        password = with
        state.loading = true
        host.scope.launch {
            try {
                load()
            } catch (e: EditException) {
                state.failure = e.failure
            }
            state.loading = false
        }
    }

    /** Opens the pages for the screen: the working copy itself when nothing has to be taken out of it or moved. */
    private suspend fun show(pages: List<PdfPageRef>) = showing.withLock {
        val read = content ?: return@withLock
        if (shown?.pages == pages) return@withLock
        val files = added.toList()
        val file = if (read.origins.isEmpty() && pages == read.start.pages) {
            work
        } else {
            withContext(Dispatchers.IO) {
                File(work.parentFile, "view-${++copies}.pdf").also {
                    writer.write(work, password, read, files, PdfModel(pages), it, bare = true)
                }
            }
        }
        val document = SandboxedPdfLoader(context).openDocument(Uri.fromFile(file), password)
        val old = shown
        shown = Shown(document, pages)
        if (old != null) {
            host.scope.launch {
                // The screen lets go of the old one with its next picture
                delay(1000)
                runCatching { old.document.close() }
            }
        }
    }

    /** After pages were turned, moved or removed. */
    suspend fun refresh() {
        try {
            if (content != null && shown?.pages != model.pages) show(model.pages)
        } catch (e: CancellationException) {
            throw e
        } catch (_: OutOfMemoryError) {
            state.failure = EditFailure.MEMORY
        } catch (_: Exception) {
            state.failure = EditFailure.DAMAGED
        }
    }

    override suspend fun write(target: File) {
        val read = content ?: throw EditException(EditFailure.UNAVAILABLE)
        val now = model.copy(marks = model.marks.filterNot { it is TextBox && it.text.isBlank() })
        val files = added.toList()
        try {
            withContext(Dispatchers.IO) { writer.write(work, password, read, files, now, target) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw EditException(EditFailure.MEMORY, e)
        } catch (e: Exception) {
            throw EditException(EditFailure.DAMAGED, e)
        }
    }

    override suspend fun close() {
        withContext(NonCancellable) {
            runCatching { shown?.document?.close() }
            shown = null
            withContext(Dispatchers.IO) {
                work.parentFile?.listFiles { it -> it.name.startsWith("view-") || it.name.startsWith("apart-") }?.forEach { it.delete() }
            }
        }
    }

    // Changes

    fun change(op: PdfOp, join: Any? = null) {
        if (history.apply(op, join)) publish()
    }

    private fun publish() {
        model = history.model
        if (selected != null && model.marks.none { it.id == selected }) selected = null
        (typing as? Typing.Words)?.let { words -> if (model.marks.none { it.id == words.id }) typing = null }
        state.canUndo = history.canUndo
        state.canRedo = history.canRedo
        state.revision++
    }

    fun settle() = history.settle()

    override fun undo() {
        if (history.undo()) publish()
    }

    override fun redo() {
        if (history.redo()) publish()
    }

    override fun back(): Boolean {
        when {
            sheet != null -> sheet = null
            choosing != null -> choosing = null
            organising -> leavePages()
            typing != null -> finishTyping()
            selected != null -> selected = null
            else -> return false
        }
        return true
    }

    override fun menu() = listOf(EditMenuItem(Icons.Pages, R.string.pdf_pages) { organise() })

    // Pages of other files

    /** The file the pages of a source come from, with its password. */
    fun sourceFile(source: Int): Pair<File, String?> = if (source == 0) work to password else added[source - 1] to null

    /** Copies a PDF beside the working one and puts its pages at the end. Returns how many. */
    suspend fun addPages(uri: Uri): Int {
        val (file, shapes) = withContext(Dispatchers.IO) {
            val file = File(work.parentFile, "added-${++copies}.pdf")
            context.contentResolver.openInputStream(uri)!!.use { from -> file.outputStream().use { from.copyTo(it) } }
            file to openPdf(file, null).use { it.shapes() }
        }
        added.add(file)
        addedShapes.add(shapes)
        settle()
        change(AddPages(shapes.indices.map { PdfPageRef(newId(), added.size, it) }))
        return shapes.size
    }

    /** Writes [only] what is in it, to a file beside the working one. */
    suspend fun writeApart(only: PdfModel): File {
        val read = content!!
        val files = added.toList()
        return withContext(Dispatchers.IO) {
            File(work.parentFile, "apart-${++copies}.pdf").also { writer.write(work, password, read, files, only, it) }
        }
    }

    // Places

    fun shapeOf(page: Int): PageShape? = model.pages.find { it.id == page }?.let(::shape)

    fun shape(ref: PdfPageRef): PageShape = if (ref.source == 0) content!!.shapes[ref.index] else addedShapes[ref.source - 1][ref.index]

    /** The place under a point of the screen, kept on the page [index] when the point is outside it. */
    fun place(at: Offset, index: Int): Place? {
        val pages = view ?: return null
        val ref = shown?.pages?.getOrNull(index) ?: return null
        val shape = shape(ref)
        val scale = pages.scale(index)
        if (scale <= 0f) return null
        val seenWide = if (ref.turn % 180 == 0) shape.width else shape.height
        val seenTall = if (ref.turn % 180 == 0) shape.height else shape.width
        val seen = Pt(((pages.x + at.x) / scale).coerceIn(0f, seenWide), ((pages.y + at.y - pages.top(index)) / scale).coerceIn(0f, seenTall))
        return Place(index, ref, shape, seen.unturned(shape.width, shape.height, ref.turn))
    }

    fun place(at: Offset): Place? {
        val index = view?.pointAt(at)?.first ?: return null
        return place(at, index)
    }

    /** Where a place is on the screen now. */
    fun onScreen(place: Place): Offset? {
        val pages = view ?: return null
        val scale = pages.scale(place.index)
        val seen = place.point.turned(place.shape.width, place.shape.height, place.ref.turn)
        return Offset(seen.x * scale - pages.x, pages.top(place.index) + seen.y * scale - pages.y)
    }

    /** The same place as the engine that shows the page counts it. */
    fun onShown(place: Place): PointF {
        val seen = place.point.turned(place.shape.width, place.shape.height, place.ref.turn)
        return PointF(seen.x, seen.y)
    }

    // Fingers

    fun tap(at: Offset) = tapOn(this, at)

    fun dragAt(at: Offset) = dragOn(this, at)

    val scope get() = host.scope

    @Composable
    override fun Document(room: PaddingValues, night: Boolean, modifier: Modifier) = PdfSurface(this, room, night, modifier)

    @Composable
    override fun Tools() = PdfTools(this)
}
