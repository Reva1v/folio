package app.folio.edit.slides

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.office.OfficeCanvas
import app.folio.edit.office.OfficeCanvasState
import app.folio.edit.office.OfficeGestures
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Type
import app.folio.ui.glass
import kotlin.math.roundToInt
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/** The slide with what stands around it: the notes under it, in landscape the slides and the tools beside it. */
@Composable
internal fun SlideScreen(
    editor: SlidesEditor, canvas: OfficeCanvasState, room: PaddingValues, night: Boolean, touches: OfficeGestures,
    modifier: Modifier,
) {
    val notes = editor.notes ?: return
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val landscape = landscape()
    val keyboard = WindowInsets.ime.getBottom(density)
    val up = keyboard > 0 || editor.panel
    val focus = LocalFocusManager.current
    notes.leave = { focus.clearFocus() }

    val current = canvas.parts.getOrNull(canvas.part)?.hash
    LaunchedEffect(current, notes.outdated) {
        if (current == null) return@LaunchedEffect
        // The picture of the slide comes first, and fetching notes must not take anybody out of a text box.
        delay(NOTES_AFTER)
        while (!notes.focused && (canvas.cursor != null || canvas.target != null)) delay(NOTES_AFTER)
        notes.show(current)
    }
    LaunchedEffect(notes) {
        snapshotFlow { notes.field.text.toString() }.collectLatest {
            notes.typed()
            delay(PAUSE)
            withContext(NonCancellable) { notes.commit() }
        }
    }

    // Zoomed in, the slide may take all the room, and the notes would only be in its way.
    val zoomed by remember(canvas) { derivedStateOf { canvas.zoom > canvas.fit * ZOOMED } }
    // While the slide is typed on it stands in the middle of what is left, else right under the top bar.
    val raised = when {
        editor.panel || zoomed -> 1f
        notes.focused -> 0f
        else -> (keyboard / with(density) { RAISED.toPx() }).coerceAtMost(1f)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val left = room.calculateStartPadding(direction) + if (landscape && !up) COLUMN_LEFT else 0.dp
        val right = room.calculateEndPadding(direction) + when {
            !landscape -> 0.dp
            up -> GRID_RIGHT
            else -> COLUMN_RIGHT
        }
        val top = room.calculateTopPadding()
        val below = room.calculateBottomPadding()
        val size = canvas.size
        val bottom = if (landscape || size.width <= 0) below else {
            val slide = (maxWidth - left - right) * (size.height.toFloat() / size.width)
            val pinned = (maxHeight - top - slide - 12.dp).coerceAtLeast(below)
            pinned + (below - pinned) * raised
        }
        OfficeCanvas(canvas, PaddingValues(left, top, right, bottom.coerceAtLeast(0.dp)), night, touches, modifier)

        val typingOnSlide = canvas.cursor != null && up
        val under = !landscape && !typingOnSlide && !editor.panel && !zoomed
        val show = notes.focused || editor.noting || under
        if (show) {
            Notes(
                editor, canvas, notes, current,
                Modifier.layout { measurable, limits ->
                    // Under the slide, wherever it stands; over it when there is too little room left.
                    canvas.offset
                    canvas.zoom
                    val slide = canvas.toScreen(IntRect(0, 0, canvas.size.width, canvas.size.height))
                    val floor = limits.maxHeight - below.roundToPx()
                    val highest = top.roundToPx()
                    val least = LEAST_NOTES.roundToPx()
                    val from = if (landscape) highest else
                        (slide.bottom.roundToInt() + 8.dp.roundToPx()).coerceAtMost(floor - least).coerceAtLeast(highest)
                    val across = if (landscape) left.roundToPx() else room.calculateStartPadding(direction).roundToPx()
                    val wide = if (landscape) limits.maxWidth - across - right.roundToPx()
                    else limits.maxWidth - across - room.calculateEndPadding(direction).roundToPx()
                    val placed = measurable.measure(
                        Constraints(wide.coerceAtLeast(0), wide.coerceAtLeast(0), 0, (floor - from).coerceAtLeast(0)),
                    )
                    layout(limits.maxWidth, limits.maxHeight) {
                        // In landscape it stands at the bottom, over the slide.
                        placed.place(across, if (landscape) floor - placed.height else from)
                    }
                },
                over = landscape,
            )
        }
        if (landscape) SlideColumns(editor, canvas, night, up, top, room)
    }
}

@Composable
internal fun landscape(): Boolean = with(LocalConfiguration.current) { screenWidthDp > screenHeightDp }

/** «Слайд 2 из 6» with the arrows, and the field of the notes. [over] is set where it lies on the slide. */
@Composable
private fun Notes(
    editor: SlidesEditor, canvas: OfficeCanvasState, notes: SlideNotes, current: String?, modifier: Modifier,
    over: Boolean,
) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Asked for by the tool.
    LaunchedEffect(editor.noting) {
        if (editor.noting && !notes.focused) {
            withFrameNanos { }
            focus.requestFocus()
        }
    }
    LaunchedEffect(notes.focused) {
        if (notes.focused) {
            // The keyboard of the slide goes first.
            repeat(2) { withFrameNanos { } }
            keyboard?.show()
        }
    }
    val ready = current != null && notes.slide == current
    Column(modifier.then(if (over) Modifier.glass(RoundedCornerShape(22.dp)) else Modifier).padding(horizontal = 8.dp)) {
        if (!over) {
            Row(Modifier.padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.slides_of, canvas.part + 1, canvas.parts.size), Modifier.weight(1f),
                    Folio.text, style = Type.medium,
                )
                val first = canvas.part <= 0
                val last = canvas.part >= canvas.parts.size - 1
                IconButton(Icons.Left, stringResource(R.string.slides_previous), Modifier.alpha(if (first) .36f else 1f)) {
                    editor.showSlide(canvas.part - 1)
                }
                IconButton(Icons.Right, stringResource(R.string.slides_next), Modifier.alpha(if (last) .36f else 1f)) {
                    editor.showSlide(canvas.part + 1)
                }
            }
        }
        val shape = RoundedCornerShape(18.dp)
        val active = if (notes.focused) {
            Modifier.background(Folio.surface).border(1.5.dp, Folio.accentText, shape)
        } else {
            Modifier
        }
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().clip(shape).then(active)
                .clickable(remember { MutableInteractionSource() }, null) { focus.requestFocus() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                Modifier.padding(bottom = 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.slides_notes), color = Folio.textDim, style = Type.small, fontSize = 13.sp)
                Icon(Icons.Edit, null, Modifier.size(16.dp), Folio.textDim)
            }
            BasicTextField(
                notes.field,
                Modifier.fillMaxWidth().heightIn(min = 48.dp).weight(1f, fill = false).alpha(if (ready) 1f else 0f)
                    .focusRequester(focus).onFocusChanged {
                        if (it.isFocused == notes.focused) return@onFocusChanged
                        notes.focused = it.isFocused
                        if (it.isFocused) editor.startNote() else editor.noteLeft()
                    },
                readOnly = !ready || !notes.writable,
                textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp, lineHeight = 24.sp),
                cursorBrush = SolidColor(Folio.accentText),
                decorator = { field ->
                    Box {
                        if (notes.field.text.isEmpty() && ready) {
                            Text(
                                stringResource(if (notes.writable) R.string.slides_notes_hint else R.string.slides_notes_none),
                                color = Folio.textDim, style = Type.body, fontSize = 16.sp, lineHeight = 24.sp,
                            )
                        }
                        field()
                    }
                },
            )
        }
    }
}

private const val NOTES_AFTER = 300L

/** A rest in typing after which the notes go to the document. */
private const val PAUSE = 1_200L
private const val ZOOMED = 1.05f

/** A keyboard this high is up. */
private val RAISED = 200.dp
private val LEAST_NOTES = 140.dp
private val COLUMN_LEFT = 136.dp
private val COLUMN_RIGHT = 74.dp
private val GRID_RIGHT = 170.dp
