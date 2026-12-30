package app.folio.edit.office

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import app.folio.edit.DragHandler
import app.folio.edit.FrameKnob
import app.folio.edit.ObjectFrame
import app.folio.edit.turned
import app.folio.exact.edit.DragKind
import app.folio.exact.edit.OfficeKind
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import app.folio.ui.EditSizes
import app.folio.ui.EditTokens
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The frame of the chosen object, with its knobs, and the guides while it is being moved. */
@Composable
internal fun ObjectOverlay(canvas: OfficeCanvasState) {
    val target = canvas.preview ?: canvas.target ?: return
    val guideX = canvas.guideX
    val guideY = canvas.guideY
    if (guideX != null || guideY != null) {
        Canvas(Modifier.fillMaxSize()) {
            val slide = canvas.toScreen(IntRect(0, 0, canvas.size.width, canvas.size.height))
            val line = GUIDE.toPx()
            if (guideX != null) {
                val x = guideX * canvas.zoom - canvas.offset.x
                drawLine(EditTokens.guide, Offset(x, slide.top), Offset(x, slide.bottom), line)
            }
            if (guideY != null) {
                val y = guideY * canvas.zoom - canvas.offset.y
                drawLine(EditTokens.guide, Offset(slide.left, y), Offset(slide.right, y), line)
            }
        }
    }
    // What the engine did not take: the frame goes back.
    LaunchedEffect(canvas.preview, canvas.dragging) {
        if (canvas.preview != null && !canvas.dragging) {
            delay(PREVIEW_MILLIS)
            canvas.preview = null
        }
    }
    // While its text is being typed the frame is only shown.
    val knobs = when {
        canvas.cursor != null -> emptySet()
        canvas.kind == OfficeKind.TEXT -> CORNERS
        else -> CORNERS + FrameKnob.TURN
    }
    ObjectFrame(
        canvas.toScreen(target.frame), target.angle, { knob -> knobDrag(canvas, knob) }, knobs = knobs,
    )
}

/** The middle of the chosen object follows the finger. Null when [start] is not on it, or its text is being typed. */
internal fun objectDrag(canvas: OfficeCanvasState, start: Offset): DragHandler? {
    val target = canvas.target ?: return null
    if (canvas.cursor != null || !canvas.toScreen(target.area).contains(start)) return null
    val slop = with(canvas.density) { SLOP.toPx() }
    return object : DragHandler {
        private var to: ObjectTarget? = null

        override fun move(at: Offset) {
            // A finger that rests on the object moves nothing.
            if (!canvas.dragging && (at - start).getDistance() < slop) return
            canvas.dragging = true
            canvas.menu = false
            val by = (at - start) / canvas.zoom
            var moved = target.frame.translate(by.x, by.y)
            if (canvas.kind == OfficeKind.SLIDES) {
                val pull = with(canvas.density) { EditSizes.snap.toPx() } / canvas.zoom
                val width = canvas.size.width.toFloat()
                val height = canvas.size.height.toFloat()
                val dx = snapped(floatArrayOf(moved.left, moved.center.x, moved.right), width, pull)
                val dy = snapped(floatArrayOf(moved.top, moved.center.y, moved.bottom), height, pull)
                moved = moved.translate(dx?.first ?: 0f, dy?.first ?: 0f)
                canvas.guideX = dx?.second
                canvas.guideY = dy?.second
            }
            to = target.with(moved, target.angle)
            canvas.preview = to
        }

        override fun end() {
            finish(canvas)
            val landed = to ?: return
            val dx = landed.frame.left - target.frame.left
            val dy = landed.frame.top - target.frame.top
            if (canvas.kind == OfficeKind.TEXT) {
                val from = target.area.center
                canvas.session.drag(DragKind.OBJECT_START, from)
                canvas.session.drag(DragKind.OBJECT_END, from.copy(x = from.x + dx.roundToInt(), y = from.y + dy.roundToInt()))
                canvas.onEdited()
            } else {
                // The position is that of the box around the object, turned or not.
                transform(
                    canvas, "TransformPosX" to target.area.left + dx.roundToInt(),
                    "TransformPosY" to target.area.top + dy.roundToInt(),
                )
            }
        }

        override fun cancel() {
            finish(canvas)
            canvas.preview = null
        }
    }
}

private fun knobDrag(canvas: OfficeCanvasState, knob: FrameKnob): DragHandler? {
    val target = canvas.target ?: return null
    val frame = target.frame
    val centre = frame.center
    val angle = target.angle
    var moved: ObjectTarget? = null
    fun show(next: ObjectTarget) {
        moved = next
        canvas.preview = next
    }
    fun drop(run: (ObjectTarget) -> Unit) {
        finish(canvas)
        moved?.let(run)
    }
    return when (knob) {
        FrameKnob.BODY -> null
        FrameKnob.TURN -> object : DragHandler {
            override fun move(at: Offset) {
                canvas.dragging = true
                val middle = canvas.toScreen(frame).center
                // The knob hangs below the middle.
                var turn = Math.toDegrees(atan2((at.y - middle.y).toDouble(), (at.x - middle.x).toDouble())).toFloat() - 90f
                turn = (turn + 540f) % 360f - 180f
                val step = (turn / TURN_STEP).roundToInt() * TURN_STEP
                if (abs(turn - step) < TURN_PULL) turn = step.toFloat()
                show(target.with(frame, turn))
            }

            override fun end() = drop { to ->
                // The engine counts counterclockwise, in hundredths.
                val by = ((-(to.angle - angle) * 100).roundToInt() % 36000 + 36000) % 36000
                if (by != 0) {
                    val at = target.area.center
                    transform(
                        canvas, "TransformRotationDeltaAngle" to by, "TransformRotationX" to at.x,
                        "TransformRotationY" to at.y,
                    )
                }
            }

            override fun cancel() {
                finish(canvas)
                canvas.preview = null
            }
        }
        else -> object : DragHandler {
            private val left = knob == FrameKnob.TOP_LEFT || knob == FrameKnob.BOTTOM_LEFT
            private val top = knob == FrameKnob.TOP_LEFT || knob == FrameKnob.TOP_RIGHT
            private val corner = Offset(if (left) frame.left else frame.right, if (top) frame.top else frame.bottom)
            private val opposite = Offset(if (left) frame.right else frame.left, if (top) frame.bottom else frame.top)
            private val fixed = turned(opposite, centre, angle)

            override fun move(at: Offset) {
                canvas.dragging = true
                var pulled = (at + canvas.offset) / canvas.zoom
                if (angle == 0f && canvas.kind == OfficeKind.SLIDES) {
                    val pull = with(canvas.density) { EditSizes.snap.toPx() } / canvas.zoom
                    val dx = snapped(floatArrayOf(pulled.x), canvas.size.width.toFloat(), pull)
                    val dy = snapped(floatArrayOf(pulled.y), canvas.size.height.toFloat(), pull)
                    pulled += Offset(dx?.first ?: 0f, dy?.first ?: 0f)
                    canvas.guideX = dx?.second
                    canvas.guideY = dy?.second
                }
                // In the object's own directions.
                val across = turned(pulled, fixed, -angle) - fixed
                var width = abs(across.x).coerceAtLeast(SMALLEST)
                var height = abs(across.y).coerceAtLeast(SMALLEST)
                if (target.keepsShape && frame.width > 0 && frame.height > 0) {
                    val grown = maxOf(width / frame.width, height / frame.height)
                    width = frame.width * grown
                    height = frame.height * grown
                }
                val half = Offset(width / 2 * sign(corner.x - opposite.x), height / 2 * sign(corner.y - opposite.y))
                val middle = turned(fixed + half, fixed, angle)
                val next = Rect(middle.x - width / 2, middle.y - height / 2, middle.x + width / 2, middle.y + height / 2)
                show(target.with(next, angle))
            }

            override fun end() = drop { to ->
                if (canvas.kind != OfficeKind.TEXT && angle == 0f) {
                    transform(
                        canvas, "TransformPosX" to to.frame.left.roundToInt(), "TransformPosY" to to.frame.top.roundToInt(),
                        "TransformWidth" to to.frame.width.roundToInt(), "TransformHeight" to to.frame.height.roundToInt(),
                    )
                } else {
                    // By its handle, which stands at the corner.
                    val new = to.frame
                    val landed = turned(
                        Offset(if (left) new.left else new.right, if (top) new.top else new.bottom), new.center, angle,
                    )
                    val held = turned(corner, centre, angle)
                    canvas.session.drag(DragKind.OBJECT_START, held.round())
                    canvas.session.drag(DragKind.OBJECT_END, landed.round())
                    canvas.onEdited()
                }
            }

            override fun cancel() {
                finish(canvas)
                canvas.preview = null
            }
        }
    }
}

private fun finish(canvas: OfficeCanvasState) {
    canvas.dragging = false
    canvas.guideX = null
    canvas.guideY = null
}

private fun Offset.round() = androidx.compose.ui.unit.IntOffset(x.roundToInt(), y.roundToInt())

/** The shift that brings one of [places] onto the start, the middle or the end of [length], and that line. */
private fun snapped(places: FloatArray, length: Float, pull: Float): Pair<Float, Float>? {
    var best: Pair<Float, Float>? = null
    for (line in floatArrayOf(0f, length / 2, length)) {
        for (place in places) {
            val shift = line - place
            if (abs(shift) <= pull && (best == null || abs(shift) < abs(best.first))) best = shift to line
        }
    }
    return best
}

/** Turning is a command of its own, apart from moving and resizing: together they ended the engine. */
private fun transform(canvas: OfficeCanvasState, vararg values: Pair<String, Int>) {
    canvas.scope.launch {
        canvas.run(Uno("TransformDialog", values.associate { it.first to UnoArg.number(it.second.toLong()) }))
    }
}

private val CORNERS = setOf(FrameKnob.TOP_LEFT, FrameKnob.TOP_RIGHT, FrameKnob.BOTTOM_LEFT, FrameKnob.BOTTOM_RIGHT)
private val GUIDE = 1.5.dp
private val SLOP = 8.dp
private const val PREVIEW_MILLIS = 1_500L
private const val TURN_STEP = 15
private const val TURN_PULL = 4f
private const val SMALLEST = 100f
