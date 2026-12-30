package app.folio.edit.pdf

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.edit.DragHandler
import app.folio.ui.EditTokens
import app.folio.ui.Type
import kotlin.math.abs
import kotlin.math.roundToInt

/* Text boxes, notes and form fields: what is typed into, chosen and moved. */

/** What the keyboard is typing into. */
internal sealed interface Typing {
    /** A text box or a note. */
    data class Words(val id: Int) : Typing

    /** A field of the form, by its place in the list of all of them. */
    data class Field(val spot: Int) : Typing
}

private fun joined(id: Int) = "words:$id"

internal fun PdfEditor.startTyping(id: Int) {
    settle()
    selected = id
    typing = Typing.Words(id)
}

/** Ends the typing. A box or a note with nothing in it is not kept. */
internal fun PdfEditor.finishTyping() {
    val now = typing ?: return
    typing = null
    if (now is Typing.Words) {
        val mark = model.marks.find { it.id == now.id }
        if (mark is TextBox && mark.text.isBlank() || mark is Note && mark.text.isBlank()) {
            change(RemoveMarks(setOf(now.id)), joined(now.id))
            selected = null
        }
    }
    settle()
}

/** A new text box or note where the page was tapped; typing it in is one step of undo with its making. */
internal fun PdfEditor.newWords(place: Place) {
    val id = newId()
    val mark = if (tool == Tool.TEXT) {
        val shape = place.shape
        val turn = place.ref.turn
        val seen = place.point.turned(shape.width, shape.height, turn)
        val wide = if (turn % 180 == 0) shape.width else shape.height
        val width = minOf(200f, wide - seen.x - 4).coerceAtLeast(minOf(90f, wide))
        val x = minOf(seen.x, wide - width).coerceAtLeast(0f)
        val top = (seen.y - textSize * .9f).coerceAtLeast(0f)
        val area = Box(x, top, x + width, top + TextSet.height(1, textSize)).unturned(shape.width, shape.height, turn)
        TextBox(id, place.ref.id, area, "", textColor, textSize, turn)
    } else {
        Note(id, place.ref.id, place.point, "")
    }
    settle()
    change(AddMarks(listOf(mark)), joined(id))
    selected = id
    typing = Typing.Words(id)
}

internal fun PdfEditor.type(id: Int, text: String) {
    val next = when (val mark = model.marks.find { it.id == id }) {
        is TextBox -> mark.copy(text = text).fitted(shapeOf(mark.page) ?: return, widths)
        is Note -> mark.copy(text = text)
        else -> return
    }
    change(ChangeMark(next), joined(id))
}

/** The letters of a chosen box, or of the next one. */
internal fun PdfEditor.resizeLetters(by: Float) {
    val mark = model.marks.find { it.id == selected } as? TextBox
    textSize = ((mark?.size ?: textSize) + by).coerceIn(8f, 48f)
    if (mark != null) change(ChangeMark(mark.copy(size = textSize).fitted(shapeOf(mark.page) ?: return, widths)), "size:${mark.id}")
}

// Moving and resizing

private fun Box.moved(dx: Float, dy: Float, shape: PageShape): Box {
    val x = dx.coerceIn(minOf(-left, 0f), maxOf(shape.width - right, 0f))
    val y = dy.coerceIn(minOf(-top, 0f), maxOf(shape.height - bottom, 0f))
    return Box(left + x, top + y, right + x, bottom + y)
}

private fun PdfMark.moved(dx: Float, dy: Float, shape: PageShape): PdfMark = when (this) {
    is TextBox -> copy(area = area.moved(dx, dy, shape))
    is Signature -> copy(area = area.moved(dx, dy, shape))
    is Note -> copy(at = Pt((at.x + dx).coerceIn(0f, shape.width), (at.y + dy).coerceIn(0f, shape.height)))
    else -> this
}

/** Carries a box, a note or a signature with the finger. [from] is where the finger took it. */
internal class Move(private val editor: PdfEditor, private val mark: PdfMark, private val from: Place) : DragHandler {
    private var moved: PdfMark? = null
    private val began = editor.onScreen(from)
    private val slop = 8 * editor.context.resources.displayMetrics.density

    override fun move(at: Offset) {
        // A tap that trembles moves nothing
        if (moved == null && began != null && (at - began).getDistance() < slop) return
        val to = editor.place(at, from.index) ?: return
        editor.finishTyping()
        editor.selected = mark.id
        moved = mark.moved(to.point.x - from.point.x, to.point.y - from.point.y, from.shape)
        editor.live = moved
    }

    override fun end() {
        val now = moved
        if (now != null) {
            editor.change(ChangeMark(now))
        } else if (editor.selected == mark.id && mark !is Signature) {
            // The frame takes the finger before the page does: its tap is the second one on the words
            editor.startTyping(mark.id)
        }
        editor.live = null
    }

    override fun cancel() {
        editor.live = null
    }
}

/** Pulls a corner of a frame: the opposite one stays. [frame] is the box before its turn by [angle], on the screen. */
internal class Resize(
    private val editor: PdfEditor, private val mark: PdfMark, private val index: Int,
    private val frame: Rect, private val angle: Float, private val opposite: Offset,
) : DragHandler {
    private var sized: PdfMark? = null

    override fun move(at: Offset) {
        val scale = editor.view?.scale(index) ?: return
        val centre = frame.center
        val local = app.folio.edit.turned(at, centre, -angle)
        val least = 24f * scale
        val width = abs(local.x - opposite.x).coerceAtLeast(least)
        val ratio = (mark as? Signature)?.shape?.ratio
        val height = if (ratio != null) width / ratio else frame.height
        val x = if (frame.center.x >= opposite.x) opposite.x + width / 2 else opposite.x - width / 2
        val y = if (frame.center.y >= opposite.y) opposite.y + height / 2 else opposite.y - height / 2
        val middle = app.folio.edit.turned(Offset(x, y), centre, angle)
        val sideways = abs(angle % 180) > 45
        val half = if (sideways) Offset(height / 2, width / 2) else Offset(width / 2, height / 2)
        val a = editor.place(middle - half, index) ?: return
        val b = editor.place(middle + half, index) ?: return
        val area = Box.of(a.point, b.point)
        if (area.width < 1 || area.height < 1) return
        sized = when (mark) {
            is Signature -> mark.copy(area = area)
            is TextBox -> mark.copy(area = area).fitted(a.shape, editor.widths)
            else -> return
        }
        editor.live = sized
    }

    override fun end() {
        sized?.let { editor.change(ChangeMark(it)) }
        editor.live = null
    }

    override fun cancel() {
        editor.live = null
    }
}

// Form fields

/** What the field holds now. */
internal fun PdfEditor.value(spot: FieldSpot) = model.fields[spot.name] ?: spot.value

private fun PdfEditor.set(spot: FieldSpot, value: String, join: Any? = null) {
    val asInFile = value == spot.value || value == "Off" && spot.value.isEmpty()
    change(SetField(spot.name, if (asInFile) null else value), join)
}

/** The form field under the finger, or -1. */
internal fun PdfEditor.fieldAt(place: Place): Int {
    if (place.ref.source != 0) return -1
    val slack = 8f / (view?.scale(place.index) ?: 1f)
    return fields.indexOfFirst { it.page == place.ref.index && it.box.contains(place.point, slack) }
}

internal fun PdfEditor.fill(index: Int) {
    val spot = fields[index]
    settle()
    when (spot.kind) {
        FieldKind.TEXT -> typing = Typing.Field(index)
        FieldKind.CHECK -> set(spot, if (value(spot) == spot.state) "Off" else spot.state)
        FieldKind.RADIO -> set(spot, spot.state)
        FieldKind.CHOICE -> choosing = index
    }
}

internal fun PdfEditor.choose(spot: FieldSpot, value: String) {
    set(spot, value)
    choosing = null
}

internal fun PdfEditor.typeField(spot: FieldSpot, text: String) {
    set(spot, if (spot.maxLength > 0) text.take(spot.maxLength) else text, "field:${spot.name}")
}

/** The next field that is typed into, on a page that is still there; -1 after the last. */
internal fun PdfEditor.nextField(after: Int): Int = fields.indices.firstOrNull { i ->
    i > after && fields[i].kind == FieldKind.TEXT && fields[i].name != fields[after].name &&
        model.pages.any { it.source == 0 && it.index == fields[i].page }
} ?: -1

internal fun PdfEditor.goToNextField() {
    val now = typing as? Typing.Field ?: return
    val next = nextField(now.spot)
    settle()
    typing = if (next < 0) null else Typing.Field(next)
}

// What is typed, over the page

/** An upright box of the page, turned with it: a child of the full-size surface. */
@Composable
private fun Modifier.laid(box: Upright): Modifier {
    val density = LocalDensity.current
    return wrapContentSize(Alignment.TopStart, unbounded = true)
        .graphicsLayer {
            translationX = box.corner.x
            translationY = box.corner.y
            rotationZ = box.angle
            transformOrigin = TransformOrigin(0f, 0f)
        }
        .size(with(density) { box.width.toDp() }, with(density) { box.height.toDp() })
}

/** A field that takes the keyboard as it appears and follows the text of the model, which undo may change. */
@Composable
private fun Typed(
    key: Any, text: String, onText: (String) -> Unit, style: TextStyle, modifier: Modifier, label: String,
    single: Boolean = false, options: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
    actions: KeyboardActions = KeyboardActions.Default, look: VisualTransformation = VisualTransformation.None,
) {
    var value by remember(key) { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    if (value.text != text) value = TextFieldValue(text, TextRange(text.length))
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(key) {
        focus.requestFocus()
        keyboard?.show()
    }
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    BasicTextField(
        value,
        {
            value = it
            if (it.text != text) onText(it.text)
        },
        modifier.focusRequester(focus).semantics { contentDescription = label },
        textStyle = style, singleLine = single, keyboardOptions = options, keyboardActions = actions,
        visualTransformation = look, cursorBrush = SolidColor(EditTokens.caret),
    )
}

private fun letters(pixels: Float, color: Color, density: androidx.compose.ui.unit.Density) = with(density) {
    Type.body.copy(color = color, fontSize = pixels.toSp(), lineHeight = (pixels * TextSet.LINE).toSp(), fontWeight = FontWeight.Normal)
}

/** The text box being typed, standing where it will lie on the page. */
@Composable
internal fun BoxTyping(editor: PdfEditor, mark: TextBox, page: OnScreen) {
    val density = LocalDensity.current
    val box = page.upright(mark.area, mark.turn)
    Box(Modifier.laid(box).background(EditTokens.handle.copy(alpha = .08f))) {
        Typed(
            mark.id, mark.text, { editor.type(mark.id, it) }, letters(mark.size * page.scale, Color(mark.color), density),
            with(density) { Modifier.padding(horizontal = (TextSet.PAD_X * page.scale).toDp(), vertical = (TextSet.PAD_Y * page.scale).toDp()) }
                .size(with(density) { box.width.toDp() }, with(density) { box.height.toDp() }),
            stringResource(R.string.pdf_text),
        )
    }
}

/** The card of a chosen note, beside its pin; typed into when [typing]. */
@Composable
internal fun NoteCard(editor: PdfEditor, mark: Note, page: OnScreen, width: Int, typing: Boolean) {
    val at = page.at(mark.at)
    val shape = RoundedCornerShape(14.dp)
    val style = Type.body.copy(color = EditTokens.noteInk)
    Box(
        Modifier
            .offset {
                val card = 220.dp.roundToPx()
                IntOffset(
                    at.x.roundToInt().coerceIn(8.dp.roundToPx(), (width - card - 8.dp.roundToPx()).coerceAtLeast(8.dp.roundToPx())),
                    (at.y + PIN / 2 * page.scale + 6.dp.toPx()).roundToInt(),
                )
            }
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .width(220.dp).shadow(6.dp, shape).clip(shape).background(EditTokens.note)
            .clickable { if (!typing) editor.startTyping(mark.id) }.padding(12.dp),
    ) {
        val hint = stringResource(R.string.pdf_note_hint)
        if (typing) {
            if (mark.text.isEmpty()) Text(hint, color = EditTokens.noteInk.copy(alpha = .5f), style = Type.body)
            Typed(mark.id, mark.text, { editor.type(mark.id, it) }, style, Modifier.width(196.dp), hint)
        } else {
            Text(mark.text, Modifier.widthIn(max = 196.dp), style = style, maxLines = 8)
        }
    }
}

@Composable
internal fun FieldTyping(editor: PdfEditor, index: Int, page: OnScreen) {
    val density = LocalDensity.current
    val spot = editor.fields[index]
    val box = page.upright(spot.box, spot.turn)
    val points = if (spot.size > 0) spot.size else if (spot.multiline) 10f else minOf(box.height / page.scale * .66f, 14f)
    val next = editor.nextField(index) >= 0
    Box(Modifier.laid(box), contentAlignment = if (spot.multiline) Alignment.TopStart else Alignment.CenterStart) {
        Typed(
            index, editor.value(spot), { editor.typeField(spot, it) }, letters(points * page.scale, EditTokens.formInk, density),
            with(density) { Modifier.padding(horizontal = (2 * page.scale).toDp()) }.size(
                with(density) { box.width.toDp() },
                with(density) { if (spot.multiline) box.height.toDp() else (points * page.scale * TextSet.LINE).toDp() },
            ),
            stringResource(R.string.pdf_field, spot.name), single = !spot.multiline,
            options = KeyboardOptions(
                keyboardType = if (spot.secret) KeyboardType.Password else KeyboardType.Text,
                imeAction = if (spot.multiline) ImeAction.Default else if (next) ImeAction.Next else ImeAction.Done,
            ),
            actions = KeyboardActions(onNext = { editor.goToNextField() }, onDone = { editor.finishTyping() }),
            look = if (spot.secret) PasswordVisualTransformation() else VisualTransformation.None,
        )
    }
}
