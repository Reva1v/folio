package app.folio.edit.pdf

import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.systemGestureExclusion
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.ActionSheet
import app.folio.edit.EditFailure
import app.folio.edit.FrameKnob
import app.folio.edit.ObjectFrame
import app.folio.edit.SheetAction
import app.folio.ui.Tone
import app.folio.ui.FieldBox
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.MainButton
import app.folio.ui.Message
import app.folio.ui.Type
import app.folio.viewer.pdf.PagesActions
import app.folio.viewer.pdf.PagesState
import app.folio.viewer.pdf.PagesView
import app.folio.viewer.pdf.ScrollHandle
import app.folio.viewer.pdf.flyingFast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The dark sheet of the viewer: invert, then rotate the hue back by half a turn. */
internal val nightSheet = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            .574f, -1.43f, -.144f, 0f, 255f,
            -.426f, -.43f, -.144f, 0f, 255f,
            -.426f, -1.43f, .856f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

@Composable
internal fun PdfSurface(editor: PdfEditor, room: PaddingValues, night: Boolean, modifier: Modifier) {
    val direction = LocalLayoutDirection.current
    // The sides are what a display cutout covers in landscape
    Box(
        modifier.fillMaxSize().background(Folio.docBg)
            .padding(start = room.calculateStartPadding(direction), end = room.calculateEndPadding(direction)),
    ) {
        if (editor.locked) {
            Locked(editor, room)
        } else {
            editor.shown?.let { shown -> key(shown) { Sheets(editor, shown, room, night) } }
            if (editor.organising) PageGrid(editor, room)
        }
    }
    // Pages change while the grid covers them; the new copy is made once it is closed
    LaunchedEffect(editor.model.pages, editor.organising) { if (!editor.organising) editor.refresh() }
    SigningSheets(editor)
    SignedSheet(editor)
    Choices(editor)
}

/** The values of a field that offers a list. */
@Composable
private fun Choices(editor: PdfEditor) {
    val index = editor.choosing ?: return
    val spot = editor.fields[index]
    ActionSheet(
        stringResource(R.string.pdf_choose),
        spot.options.mapIndexed { i, value ->
            SheetAction(spot.labels.getOrNull(i) ?: value, if (editor.value(spot) == value) Tone.MAIN else Tone.PLAIN) { editor.choose(spot, value) }
        },
        { editor.choosing = null },
    )
}

/** The pages of one display copy with what is put on them. */
@Composable
private fun Sheets(editor: PdfEditor, shown: Shown, room: PaddingValues, night: Boolean) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()
    val pages = remember { PagesState(shown.document, scope, decay) }
    val painter = remember { Painter(context.resources.getFont(R.font.onest), editor.widths) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    DisposableEffect(pages) {
        editor.view = pages
        onDispose { if (editor.view === pages) editor.view = null }
    }
    LaunchedEffect(size, room) {
        if (size != IntSize.Zero) with(density) {
            pages.place(size.width, size.height, room.calculateTopPadding().toPx(), room.calculateBottomPadding().toPx(), 8.dp.toPx())
        }
    }
    LaunchedEffect(pages) {
        try {
            snapshotFlow { pages.width }.first { it > 0 }
            val sizes = launch { pages.measure() }
            snapshotFlow { pages.pageHeight(0) }.first { it > 0f }
            val back = shown.pages.indexOfFirst { it.id == editor.at }
            if (back > 0) pages.goTo(back)
            sizes.join()
            snapshotFlow { pages.current }.collect { editor.at = shown.pages.getOrNull(it)?.id }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            editor.state.failure = EditFailure.DAMAGED
        }
    }
    LaunchedEffect(pages) { pages.paint() }

    DrawToEdges()

    // What is typed stays above the keyboard
    val typing = editor.typing
    val typed = typed(editor, shown)
    LaunchedEffect(typing, typed?.second, room, size) {
        val (index, box) = typed ?: return@LaunchedEffect
        if (pages.width == 0 || pages.pageHeight(index) <= 0f) return@LaunchedEffect
        val scale = pages.scale(index)
        val page = editor.onScreen(pages, shown, index) ?: return@LaunchedEffect
        val rect = page.rect(box)
        val top = with(density) { room.calculateTopPadding().toPx() + 8.dp.toPx() }
        val bottom = with(density) { size.height - room.calculateBottomPadding().toPx() - 12.dp.toPx() }
        val below = if (editor.model.marks.any { it is Note && it.id == editor.selected }) 90 * density.density else 0f
        val down = when {
            rect.bottom + below > bottom -> bottom - rect.bottom - below
            rect.top < top -> top - rect.top
            else -> 0f
        }
        val across = when {
            rect.left < 0 -> -rect.left
            rect.right > size.width -> minOf(size.width - rect.right, -rect.left + 8 * scale)
            else -> 0f
        }
        if (down != 0f || across != 0f) pages.drag(Offset(across, down))
    }

    val actions = PagesActions(tap = editor::tap, hold = {}, holdMove = {}, shrink = {}, drag = editor::dragAt)
    PagesView(
        pages, actions,
        Modifier.fillMaxSize().systemGestureExclusion().onSizeChanged { size = it }.graphicsLayer { colorFilter = if (night) nightSheet else null },
    ) { index, corner, scale -> over(editor, painter, shown, index, corner, scale) }

    if (!editor.organising) Held(editor, shown, pages, size.width)

    if (pages.scrolls && typing == null) {
        ScrollHandle(
            { pages.progress }, stringResource(R.string.page_of, pages.current + 1, pages.count), true, flyingFast(pages),
            PaddingValues(top = room.calculateTopPadding() + 8.dp, bottom = room.calculateBottomPadding() + 8.dp),
            onHeld = { pages.held = it }, onMove = pages::moveToProgress,
        )
    }
}

/**
 * Text often starts at the very edge, where a swipe means «Back» to Android. It gives up its edges over the whole height
 * only while the navigation bar is hidden.
 */
@Composable
private fun DrawToEdges() {
    val view = LocalView.current
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, view)
        val before = bars.systemBarsBehavior
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.navigationBars())
        onDispose {
            bars.show(WindowInsetsCompat.Type.navigationBars())
            bars.systemBarsBehavior = before
        }
    }
}

/** The page of the screen and the place on it that the keyboard types into. */
private fun typed(editor: PdfEditor, shown: Shown): Pair<Int, app.folio.edit.pdf.Box>? {
    val typing = editor.typing ?: return null
    val (page, box) = when (typing) {
        is Typing.Words -> when (val mark = editor.model.marks.find { it.id == typing.id }) {
            is TextBox -> mark.page to mark.area
            is Note -> mark.page to app.folio.edit.pdf.Box(mark.at.x - PIN, mark.at.y - PIN, mark.at.x + PIN, mark.at.y + PIN)
            else -> return null
        }
        is Typing.Field -> {
            val spot = editor.fields[typing.spot]
            (shown.pages.find { it.source == 0 && it.index == spot.page }?.id ?: return null) to spot.box
        }
    }
    val index = shown.pages.indexOfFirst { it.id == page }
    return if (index < 0) null else index to box
}

private fun PdfEditor.onScreen(pages: PagesState, shown: Shown, index: Int): OnScreen? {
    val ref = shown.pages.getOrNull(index) ?: return null
    return OnScreen(shape(ref), ref.turn, Offset(-pages.x, pages.top(index) - pages.y), pages.scale(index))
}

/** What lies over the chosen or typed thing: its frame, its card, its field. */
@Composable
private fun Held(editor: PdfEditor, shown: Shown, pages: PagesState, width: Int) {
    if (pages.width == 0) return
    fun on(page: Int): Pair<Int, OnScreen>? {
        val index = shown.pages.indexOfFirst { it.id == page }
        if (index < 0 || pages.pageHeight(index) <= 0f) return null
        return index to (editor.onScreen(pages, shown, index) ?: return null)
    }

    val typing = editor.typing
    if (typing is Typing.Field) {
        val spot = editor.fields[typing.spot]
        val ref = shown.pages.find { it.source == 0 && it.index == spot.page } ?: return
        val (_, page) = on(ref.id) ?: return
        key(typing.spot) { FieldTyping(editor, typing.spot, page) }
        return
    }

    val stored = editor.model.marks.find { it.id == editor.selected } ?: return
    val mark = editor.live?.takeIf { it.id == stored.id } ?: stored
    val (index, page) = on(mark.page) ?: return
    val typed = typing is Typing.Words && typing.id == mark.id
    when (mark) {
        is Note -> key(mark.id, typed) { NoteCard(editor, mark, page, width, typed) }
        is TextBox -> if (typed) key(mark.id) { BoxTyping(editor, mark, page) } else Framed(editor, mark, mark.area, mark.turn, index, page)
        is Signature -> Framed(editor, mark, mark.area, mark.turn, index, page)
        else -> Unit
    }
}

@Composable
private fun Framed(editor: PdfEditor, mark: PdfMark, box: app.folio.edit.pdf.Box, turn: Int, index: Int, page: OnScreen) {
    val centre = page.rect(box).center
    val upright = page.upright(box, turn)
    val frame = Rect(centre - Offset(upright.width / 2, upright.height / 2), androidx.compose.ui.geometry.Size(upright.width, upright.height))
    ObjectFrame(
        frame, upright.angle,
        grab = { knob ->
            val stored = editor.model.marks.find { it.id == mark.id }
            val start = editor.place(centre, index)
            when {
                stored == null || start == null -> null
                knob == FrameKnob.BODY -> Move(editor, stored, start)
                else -> {
                    val opposite = when (knob) {
                        FrameKnob.TOP_LEFT -> frame.bottomRight
                        FrameKnob.TOP_RIGHT -> frame.bottomLeft
                        FrameKnob.BOTTOM_LEFT -> frame.topRight
                        else -> frame.topLeft
                    }
                    Resize(editor, stored, index, frame, upright.angle, opposite)
                }
            }
        },
        knobs = setOf(FrameKnob.BODY, FrameKnob.TOP_LEFT, FrameKnob.TOP_RIGHT, FrameKnob.BOTTOM_LEFT, FrameKnob.BOTTOM_RIGHT),
    )
}

/** What lies on one page, drawn inside the page view and so inside the night filter. */
private fun DrawScope.over(editor: PdfEditor, painter: Painter, shown: Shown, index: Int, corner: Offset, scale: Float) {
    val ref = shown.pages.getOrNull(index) ?: return
    val page = OnScreen(editor.shape(ref), ref.turn, corner, scale)
    val live = editor.live
    val erasing = editor.erasing
    val typing = editor.typing
    // The words being typed are shown by the field over them
    val words = (typing as? Typing.Words)?.id
    with(painter) {
        if (ref.source == 0) {
            editor.fields.forEachIndexed { i, spot ->
                if (spot.page == ref.index) field(spot, editor.value(spot), page, typing == Typing.Field(i))
            }
        }
        for (mark in editor.model.marks) {
            if (mark.page == ref.id && mark.id !in erasing && mark.id != live?.id && !(mark.id == words && mark is TextBox)) mark(mark, page)
        }
        if (live != null && live.page == ref.id) mark(live, page)
    }
}

@Composable
private fun Locked(editor: PdfEditor, room: PaddingValues) {
    var password by remember { mutableStateOf("") }
    val open = { if (password.isNotEmpty()) editor.unlock(password) }
    Message(
        Icons.Lock, stringResource(R.string.pdf_password_title),
        if (editor.wrongPassword) stringResource(R.string.pdf_password_wrong) else "",
        Modifier.padding(room),
    ) {
        val label = stringResource(R.string.pdf_password_hint)
        FieldBox {
            BasicTextField(
                password, { password = it }, Modifier.weight(1f), singleLine = true,
                textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp), cursorBrush = SolidColor(Folio.accentText),
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { open() }),
                decorationBox = { field ->
                    if (password.isEmpty()) androidx.compose.material3.Text(label, color = Folio.textDim, fontSize = 16.sp)
                    field()
                },
            )
        }
        MainButton(stringResource(R.string.pdf_password_open), Modifier.fillMaxWidth(), onClick = { open() })
    }
}
