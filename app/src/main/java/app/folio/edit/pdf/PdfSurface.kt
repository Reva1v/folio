package app.folio.edit.pdf

import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.EditFailure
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
import kotlin.math.abs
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
    Box(modifier.fillMaxSize().background(Folio.docBg)) {
        if (editor.locked) {
            Locked(editor, room)
        } else {
            editor.shown?.let { shown -> key(shown) { Sheets(editor, shown, room, night) } }
        }
    }
    LaunchedEffect(editor.model.pages) { editor.refresh() }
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

    val actions = PagesActions(tap = editor::tap, hold = {}, holdMove = {}, shrink = {}, drag = editor::dragAt)
    PagesView(
        pages, actions,
        Modifier.fillMaxSize().onSizeChanged { size = it }.graphicsLayer { colorFilter = if (night) nightSheet else null },
    ) { index, corner, scale -> over(editor, painter, shown, index, corner, scale) }

    if (pages.scrolls) {
        ScrollHandle(
            { pages.progress }, stringResource(R.string.page_of, pages.current + 1, pages.count), true, abs(pages.speed) > 1500,
            PaddingValues(top = room.calculateTopPadding() + 8.dp, bottom = room.calculateBottomPadding() + 8.dp),
            onHeld = { pages.held = it }, onMove = pages::moveToProgress,
        )
    }
}

/** What lies on one page, drawn inside the page view and so inside the night filter. */
private fun DrawScope.over(editor: PdfEditor, painter: Painter, shown: Shown, index: Int, corner: Offset, scale: Float) {
    val ref = shown.pages.getOrNull(index) ?: return
    val page = OnScreen(editor.shape(ref), ref.turn, corner, scale)
    val live = editor.live
    val erasing = editor.erasing
    with(painter) {
        for (mark in editor.model.marks) {
            if (mark.page == ref.id && mark.id !in erasing && mark.id != live?.id) mark(mark, page)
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
