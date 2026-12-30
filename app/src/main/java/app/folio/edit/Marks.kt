package app.folio.edit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.ui.EditSizes
import app.folio.ui.EditTokens
import app.folio.ui.Icons
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Turns a finger on this element into a [DragHandler]. The handler gets the place [anchor] stood at, moved as the finger
 * moves: the caller never deals with where exactly the element was touched.
 */
@Composable
private fun Modifier.pulled(anchor: Offset, grab: () -> DragHandler?, toOuter: (Offset) -> Offset = { it }): Modifier {
    val from by rememberUpdatedState(anchor)
    val take by rememberUpdatedState(grab)
    val outer by rememberUpdatedState(toOuter)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val handler = take() ?: return@awaitEachGesture
            down.consume()
            var at = from
            var done = false
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val finger = event.changes.firstOrNull { it.id == down.id }
                    if (finger == null || event.changes.count { it.pressed } > 1) break
                    if (!finger.pressed) {
                        handler.end()
                        done = true
                        break
                    }
                    val step = finger.positionChange()
                    finger.consume()
                    if (step != Offset.Zero) {
                        at += outer(step)
                        handler.move(at)
                    }
                }
            } finally {
                if (!done) handler.cancel()
            }
        }
    }
}

/**
 * The handle at one end of a selection, for a child of a full-size box. [at] is the top of the line at that end and
 * [lineHeight] its height, both in pixels of the box. The handler of [grab] gets points at the middle of a line.
 */
@Composable
fun SelectionHandle(at: Offset, lineHeight: Float, grab: () -> DragHandler?, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val width = 48.dp
    val height = with(density) { lineHeight.toDp() } + EditSizes.handleDrop
    val label = stringResource(R.string.edit_handle)
    Canvas(
        modifier.offset { IntOffset((at.x - width.toPx() / 2).roundToInt(), at.y.roundToInt()) }.size(width, height)
            .semantics { contentDescription = label }.pulled(at + Offset(0f, lineHeight / 2), grab),
    ) {
        val knob = EditSizes.handle.toPx() / 2
        val x = size.width / 2
        drawLine(EditTokens.handle, Offset(x, 0f), Offset(x, size.height - 16.dp.toPx()), EditSizes.caret.toPx())
        drawCircle(EditTokens.handle, knob, Offset(x, size.height - 11.dp.toPx()))
    }
}

/**
 * A lens above the finger. [at] is the point of the full-size box under it; [content] draws that box's own picture,
 * the lens moves and enlarges it.
 */
@Composable
fun Loupe(at: Offset, paper: Color, modifier: Modifier = Modifier, content: DrawScope.() -> Unit) {
    Canvas(
        modifier.layout { measurable, limits ->
            val width = EditSizes.loupeWidth.roundToPx()
            val height = EditSizes.loupeHeight.roundToPx()
            val placed = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(width, height))
            val x = (at.x - width / 2f).roundToInt().coerceIn(0, (limits.maxWidth - width).coerceAtLeast(0))
            val y = (at.y - EditSizes.loupeLift.toPx()).roundToInt().coerceAtLeast(0)
            layout(width, height) { placed.place(x, y) }
        }.shadow(8.dp, androidx.compose.foundation.shape.RoundedCornerShape(26.dp)),
    ) {
        val round = CornerRadius(size.height / 2)
        val shape = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(Offset.Zero, size), round)) }
        clipPath(shape) {
            drawRect(paper)
            withTransform({
                translate(size.width / 2 - at.x * EditSizes.LOUPE_ZOOM, size.height / 2 - at.y * EditSizes.LOUPE_ZOOM)
                scale(EditSizes.LOUPE_ZOOM, EditSizes.LOUPE_ZOOM, Offset.Zero)
            }) { content() }
        }
        drawRoundRect(EditTokens.handle, cornerRadius = round, style = Stroke(2.dp.toPx()))
    }
}

enum class FrameKnob { BODY, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, TURN }

/** [point] turned around [centre] by [degrees], clockwise on the screen. */
fun turned(point: Offset, centre: Offset, degrees: Float): Offset {
    val a = Math.toRadians(degrees.toDouble())
    val c = cos(a).toFloat()
    val s = sin(a).toFloat()
    val d = point - centre
    return centre + Offset(d.x * c - d.y * s, d.x * s + d.y * c)
}

/**
 * The frame of a chosen object, for a full-size box of its own. [area] is the object before turning, in pixels of that
 * box, [angle] its turn in degrees. [knobs] are what may be pulled; none while its text is being edited.
 *
 * The handler of [grab] gets, as the finger moves: the new centre for BODY, the new corner for a corner, the place of
 * the turning knob for TURN. All points are on the screen, turned like the object.
 */
@Composable
fun ObjectFrame(
    area: Rect, angle: Float, grab: (FrameKnob) -> DragHandler?, modifier: Modifier = Modifier,
    knobs: Set<FrameKnob> = FrameKnob.entries.toSet(),
) {
    val density = LocalDensity.current
    val out = with(density) { EditSizes.frameOut.toPx() }
    val drop = with(density) { EditSizes.frameTurn.toPx() }
    Box(modifier.fillMaxSize()) {
        val centre = area.center
        Canvas(Modifier.fillMaxSize()) {
            withTransform({ rotate(angle, centre) }) {
                drawRoundRect(
                    EditTokens.handle, Offset(area.left - out, area.top - out), Size(area.width + 2 * out, area.height + 2 * out),
                    CornerRadius(EditSizes.frameLine.toPx()), Stroke(EditSizes.frameLine.toPx(), cap = StrokeCap.Round),
                )
            }
        }
        if (FrameKnob.BODY in knobs) {
            Box(
                Modifier.offset { IntOffset(area.left.roundToInt(), area.top.roundToInt()) }
                    .size(with(density) { area.width.toDp() }, with(density) { area.height.toDp() })
                    .graphicsLayer { rotationZ = angle }
                    .pulled(centre, { grab(FrameKnob.BODY) }) { turned(it, Offset.Zero, angle) },
            )
        }
        listOf(
            FrameKnob.TOP_LEFT to area.topLeft, FrameKnob.TOP_RIGHT to area.topRight,
            FrameKnob.BOTTOM_LEFT to area.bottomLeft, FrameKnob.BOTTOM_RIGHT to area.bottomRight,
        ).forEach { (knob, corner) ->
            if (knob !in knobs) return@forEach
            val seen = corner + Offset(if (corner.x < centre.x) -out else out, if (corner.y < centre.y) -out else out)
            Knob(turned(seen, centre, angle), turned(corner, centre, angle), stringResource(R.string.edit_knob_size), { grab(knob) }) {
                Canvas(Modifier.size(EditSizes.frameKnob)) {
                    drawCircle(EditTokens.handle)
                    drawCircle(EditTokens.knob, size.minDimension / 2 - 4.dp.toPx())
                }
            }
        }
        if (FrameKnob.TURN in knobs) {
            val place = turned(Offset(centre.x, area.bottom + out + drop), centre, angle)
            Knob(place, place, stringResource(R.string.edit_knob_turn), { grab(FrameKnob.TURN) }) {
                Box(Modifier.size(EditSizes.frameTurnKnob), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) { drawCircle(EditTokens.handle) }
                    Icon(Icons.Rotate, null, Modifier.size(19.dp), EditTokens.onHandle)
                }
            }
        }
    }
}

@Composable
private fun Knob(at: Offset, anchor: Offset, label: String, grab: () -> DragHandler?, look: @Composable () -> Unit) {
    Box(
        Modifier.offset { IntOffset((at.x - 24.dp.toPx()).roundToInt(), (at.y - 24.dp.toPx()).roundToInt()) }.size(48.dp)
            .semantics { contentDescription = label }.pulled(anchor, grab),
        contentAlignment = Alignment.Center,
    ) { look() }
}
