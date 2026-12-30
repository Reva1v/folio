package app.folio.edit.pdf

import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box as Frame
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.pdf.PdfDocument
import androidx.pdf.SandboxedPdfLoader
import app.folio.R
import app.folio.edit.ActionSheet
import app.folio.edit.SheetAction
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Tone
import app.folio.ui.Type
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/* The pages as small pictures: choose, turn, delete, move, add from a file, save apart. */

internal fun PdfEditor.organise() {
    finishTyping()
    selected = null
    if (signed && !warned) {
        sheet = Sheet.SIGNED
    } else {
        picked = emptySet()
        organising = true
    }
}

internal fun PdfEditor.leavePages() {
    organising = false
    picked = emptySet()
}

internal fun PdfEditor.turnPicked() {
    settle()
    change(TurnPages(picked))
}

internal fun PdfEditor.deletePicked() {
    val numbers = model.pages.indices.filter { model.pages[it].id in picked }.map { it + 1 }
    if (numbers.isEmpty()) return
    if (numbers.size == model.pages.size) {
        state.say(string(R.string.pdf_keep_one))
        return
    }
    settle()
    change(RemovePages(picked))
    picked = emptySet()
    state.say(
        if (numbers.size == 1) string(R.string.pdf_page_deleted, numbers[0]) else string(R.string.pdf_pages_deleted, numbers.size),
        undo = true,
    )
}

/** «3», «2–5» for pages in a row, «1, 3» otherwise. */
private fun named(numbers: List<Int>) =
    if (numbers.size > 1 && numbers.last() - numbers.first() == numbers.size - 1) "${numbers.first()}–${numbers.last()}"
    else numbers.take(6).joinToString(", ")

internal fun PdfEditor.splitPicked() {
    val numbers = model.pages.indices.filter { model.pages[it].id in picked }.map { it + 1 }
    if (numbers.isEmpty()) return
    val pages = model.pages.filter { it.id in picked }
    val only = model.copy(pages = pages, marks = model.marks.filter { m -> pages.any { it.id == m.page } })
    val name = string(R.string.pdf_split_name, fileName.substringBeforeLast('.'), named(numbers))
    scope.launch {
        try {
            val part = writeApart(only)
            // The shell's sheet says itself where the copy went
            if (host.saveAside(part, name)) picked = emptySet()
            part.delete()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            state.say(string(R.string.pdf_split_failed))
        }
    }
}

internal fun PdfEditor.addFile() {
    scope.launch {
        val uri = host.pickFile("application/pdf") ?: return@launch
        try {
            val count = addPages(uri)
            state.say(string(R.string.pdf_pages_added, count), undo = true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: InvalidPasswordException) {
            state.say(string(R.string.pdf_add_locked))
        } catch (_: Exception) {
            state.say(string(R.string.pdf_add_failed))
        }
    }
}

/** Small pictures of pages, drawn by the engine that shows them. */
internal class Thumbs(private val editor: PdfEditor) {
    private val opened = HashMap<Int, PdfDocument>()
    private val kept = HashMap<String, Bitmap>()
    private val lock = Mutex()

    /** The picture of a page and how far it is already turned. */
    suspend fun of(ref: PdfPageRef, context: android.content.Context): Pair<Bitmap, Int>? {
        val shown = editor.shown
        val at = shown?.pages?.indexOfFirst { it.id == ref.id } ?: -1
        val turn = if (at >= 0) shown!!.pages[at].turn else 0
        val key = if (at >= 0) "s${System.identityHashCode(shown)}:$at" else "f${ref.source}:${ref.index}"
        kept[key]?.let { return it to turn }
        return lock.withLock {
            try {
                val document = if (at >= 0) {
                    shown!!.document
                } else {
                    opened.getOrPut(ref.source) {
                        val (file, password) = editor.sourceFile(ref.source)
                        SandboxedPdfLoader(context).openDocument(Uri.fromFile(file), password)
                    }
                }
                val page = if (at >= 0) at else ref.index
                val info = document.getPageInfo(page)
                val height = (THUMB * info.height / info.width.coerceAtLeast(1)).coerceIn(1, THUMB * 2)
                val picture = document.getPageBitmapSource(page).use { it.getBitmap(Size(THUMB, height)) }
                kept[key] = picture
                picture to turn
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    fun close() {
        opened.values.forEach { runCatching { it.close() } }
        opened.clear()
        kept.clear()
    }

    private companion object {
        const val THUMB = 240
    }
}

@Composable
internal fun PageGrid(editor: PdfEditor, room: PaddingValues) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val grid = rememberLazyGridState()
    val thumbs = remember { Thumbs(editor) }
    DisposableEffect(thumbs) { onDispose { thumbs.close() } }
    val painter = remember { Painter(context.resources.getFont(R.font.onest), editor.widths) }
    // Where the cards are, for the finger that taps and drags over the grid
    val cards = remember { HashMap<Int, androidx.compose.ui.geometry.Rect>() }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var lifted by remember { mutableStateOf<Int?>(null) }
    fun cardAt(at: Offset): Int? {
        val there = at + origin
        val seen = grid.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? Int }.toSet()
        return cards.entries.firstOrNull { it.key in seen && it.value.contains(there) }?.key
    }
    fun toggle(id: Int) {
        editor.picked = if (id in editor.picked) editor.picked - id else editor.picked + id
    }

    Frame(
        Modifier.fillMaxSize().background(Folio.bg).onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(Unit) { detectTapGestures(onLongPress = {}) { at -> cardAt(at)?.let(::toggle) } }
            .pointerInput(Unit) {
                var drags = 0
                var finger = Offset.Zero
                detectDragGesturesAfterLongPress(
                    onDragStart = { at ->
                        drags++
                        finger = at
                        editor.settle()
                        lifted = cardAt(at)
                    },
                    onDragEnd = {
                        lifted = null
                        editor.settle()
                    },
                    onDragCancel = {
                        lifted = null
                        editor.settle()
                    },
                ) { change, by ->
                    change.consume()
                    finger += by
                    val id = lifted ?: return@detectDragGesturesAfterLongPress
                    val over = cardAt(finger)
                    if (over != null && over != id) {
                        editor.change(MovePage(id, editor.model.pages.indexOfFirst { it.id == over }), "move:$drags")
                    }
                    val edge = 96.dp.toPx()
                    val push = if (finger.y < edge) -24f else if (finger.y > size.height - edge) 24f else 0f
                    if (push != 0f) scope.launch { grid.scrollBy(push) }
                }
            },
    ) {
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize(), grid,
            PaddingValues(start = 12.dp, end = 12.dp, top = room.calculateTopPadding() + 4.dp, bottom = room.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
            // Or the finger that carries a page would scroll the grid instead
            userScrollEnabled = lifted == null,
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.pdf_pages_hint), Modifier.padding(horizontal = 6.dp), Folio.textDim, style = Type.body)
            }
            itemsIndexed(editor.model.pages, key = { _, ref -> ref.id }) { i, ref ->
                val on = ref.id in editor.picked
                val label = stringResource(R.string.pdf_page, i + 1)
                val picture by produceState<Pair<Bitmap, Int>?>(null, ref.id, ref.turn, editor.shown) { value = thumbs.of(ref, context) }
                Column(
                    Modifier.animateItem().scale(if (lifted == ref.id) 1.06f else 1f).semantics {
                        role = Role.Checkbox
                        selected = on
                        contentDescription = label
                        onClick {
                            toggle(ref.id)
                            true
                        }
                    },
                    Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally,
                ) {
                    val shape = RoundedCornerShape(12.dp)
                    Frame(
                        Modifier.fillMaxWidth().aspectRatio(.707f).onGloballyPositioned { cards[ref.id] = it.boundsInRoot() }.clip(shape)
                            .background(Folio.surface).border(if (on) 3.dp else 1.dp, if (on) Folio.accent else Folio.line, shape),
                    ) {
                        Canvas(Modifier.fillMaxSize().padding(4.dp)) {
                            val (bitmap, baked) = picture ?: return@Canvas
                            val page = editor.shape(ref)
                            val wide = if (ref.turn % 180 == 0) page.width else page.height
                            val tall = if (ref.turn % 180 == 0) page.height else page.width
                            val points = minOf(size.width / wide, size.height / tall)
                            val corner = Offset((size.width - wide * points) / 2, (size.height - tall * points) / 2)
                            val turn = (ref.turn - baked + 360) % 360
                            val drawn = if (turn % 180 == 0) Offset(wide * points, tall * points) else Offset(tall * points, wide * points)
                            drawRect(Color.White, corner, androidx.compose.ui.geometry.Size(wide * points, tall * points))
                            rotate(turn.toFloat()) {
                                drawImage(
                                    bitmap.asImageBitmap(),
                                    dstOffset = IntOffset(((size.width - drawn.x) / 2).roundToInt(), ((size.height - drawn.y) / 2).roundToInt()),
                                    dstSize = IntSize(drawn.x.roundToInt(), drawn.y.roundToInt()),
                                )
                            }
                            val on2 = OnScreen(page, ref.turn, corner, points)
                            with(painter) { editor.model.marks.forEach { if (it.page == ref.id) mark(it, on2) } }
                        }
                        if (on) {
                            Frame(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(Folio.accent),
                                contentAlignment = Alignment.Center,
                            ) { Icon(Icons.Check, null, Modifier.size(16.dp), Folio.onAccent) }
                        }
                    }
                    Text("${i + 1}", color = if (on) Folio.accentText else Folio.textDim, style = Type.small)
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val shape = RoundedCornerShape(12.dp)
                    val label = stringResource(R.string.pdf_add_pages)
                    Frame(
                        Modifier.fillMaxWidth().aspectRatio(.707f).clip(shape).background(Folio.surface).border(1.dp, Folio.line, shape)
                            .pointerInput(Unit) { detectTapGestures { editor.addFile() } }
                            .semantics {
                                role = Role.Button
                                contentDescription = label
                                onClick {
                                    editor.addFile()
                                    true
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Plus, null, Modifier.size(24.dp), Folio.text) }
                    Text(stringResource(R.string.pdf_from_file), color = Folio.textDim, style = Type.small)
                }
            }
        }
    }
}

/** A file with an electronic signature: the user is told before pages change. */
@Composable
internal fun SignedSheet(editor: PdfEditor) {
    if (editor.sheet != Sheet.SIGNED) return
    ActionSheet(
        stringResource(R.string.pdf_signed_title),
        listOf(
            SheetAction(stringResource(R.string.pdf_signed_go), Tone.MAIN) {
                editor.warned = true
                editor.sheet = null
                editor.organise()
            },
            SheetAction(stringResource(R.string.pdf_cancel)) { editor.sheet = null },
        ),
        { editor.sheet = null }, text = stringResource(R.string.pdf_signed_text), icon = Icons.Lock,
    )
}
