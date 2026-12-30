package app.folio.edit.slides

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.folio.R
import app.folio.edit.office.OfficeCanvasState
import app.folio.edit.office.officeNight
import app.folio.edit.office.paperColour
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Motion
import app.folio.ui.Type
import kotlin.math.roundToInt

private val Gap = 8.dp
private val Ring = 3.dp
private val EdgeZone = 40.dp
private val EdgeStep = 7.dp

/**
 * The small slides, in a row or, with [upright], in a column. A tap shows a slide, a tap on the shown one opens its
 * menu, a held one is dragged to another place.
 */
@Composable
internal fun SlideStrip(
    editor: SlidesEditor, canvas: OfficeCanvasState, night: Boolean, upright: Boolean, modifier: Modifier = Modifier,
) {
    val thumbs = editor.thumbs ?: return
    val count = canvas.parts.size
    val size = canvas.size
    if (count == 0 || size.width <= 0) return
    val wide = if (upright) 100.dp else SlidesEditor.THUMB_WIDTH.dp
    val tall = wide * (size.height.toFloat() / size.width)
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val step = with(density) { ((if (upright) tall else wide) + Gap).toPx() }
    val before = with(density) { (if (upright) 10.dp else 14.dp).toPx() }
    val haptic = LocalHapticFeedback.current

    // The slide that is dragged, how far, and where the finger is in the strip.
    var from by remember { mutableIntStateOf(-1) }
    var shift by remember { mutableFloatStateOf(0f) }
    var finger by remember { mutableFloatStateOf(0f) }
    var length by remember { mutableIntStateOf(0) }
    val to = if (from < 0) -1 else (from + (shift / step).roundToInt()).coerceIn(0, count - 1)
    val slides by rememberUpdatedState(count)
    val at by rememberUpdatedState(step)
    val landing by rememberUpdatedState(to)

    LaunchedEffect(canvas.part, step, length) {
        if (from >= 0 || length == 0) return@LaunchedEffect
        val start = canvas.part * step
        if (start < scroll.value || start + step + before > scroll.value + length) {
            scroll.animateScrollTo((start - length / 2f + step / 2f).roundToInt().coerceAtLeast(0))
        }
    }
    // Near an end the strip moves under the held slide.
    LaunchedEffect(from >= 0) {
        if (from < 0) return@LaunchedEffect
        val zone = with(density) { EdgeZone.toPx() }
        val pull = with(density) { EdgeStep.toPx() }
        while (true) {
            withFrameNanos { }
            val by = when {
                finger < zone -> -pull
                finger > length - zone -> pull
                else -> continue
            }
            shift += scroll.scrollBy(by)
        }
    }

    val gestures = Modifier.onSizeChanged { length = if (upright) it.height else it.width }.pointerInput(upright) {
        detectDragGesturesAfterLongPress(
            onDragStart = { down ->
                val place = if (upright) down.y else down.x
                val index = ((place + scroll.value - before) / at).toInt()
                if (index in 0 until slides) {
                    from = index
                    shift = 0f
                    finger = place
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
            },
            onDrag = { change, by ->
                if (from >= 0) {
                    change.consume()
                    shift += if (upright) by.y else by.x
                    finger = if (upright) change.position.y else change.position.x
                }
            },
            onDragEnd = {
                if (from >= 0) editor.moveSlide(from, landing)
                from = -1
            },
            onDragCancel = { from = -1 },
        )
    }

    @Composable
    fun Slides() {
        canvas.parts.forEachIndexed { index, part ->
            key(part.hash) {
                val dragged = index == from
                val aside = when {
                    from < 0 || dragged -> 0f
                    index in (from + 1)..to -> -step
                    index in to until from -> step
                    else -> 0f
                }
                val moved by animateFloatAsState(aside, tween(Motion.SPREAD, easing = Motion.Standard))
                val still = from < 0
                Thumb(
                    editor, canvas, part.hash, index, wide, tall, night, number = !upright,
                    modifier = Modifier.zIndex(if (dragged) 1f else 0f).graphicsLayer {
                        // Read here: the drag then only moves the layer.
                        val along = if (dragged) shift else if (still) 0f else moved
                        if (upright) translationY = along else translationX = along
                        if (dragged) {
                            scaleX = 1.08f
                            scaleY = 1.08f
                            rotationZ = 2f
                        }
                    },
                    lifted = dragged,
                ) {
                    // The release after a drag is not a tap.
                    if (from >= 0) return@Thumb
                    if (index == canvas.part) editor.sheet = SlideSheet.SLIDE else editor.showSlide(index)
                }
            }
        }
        val add = stringResource(R.string.slides_new)
        Box(
            Modifier.size(if (upright) wide else 64.dp, tall).clip(RoundedCornerShape(9.dp)).background(Folio.surface)
                .border(1.dp, Folio.line, RoundedCornerShape(9.dp))
                .clickable(role = Role.Button) { editor.sheet = SlideSheet.LAYOUT }.semantics { contentDescription = add },
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Plus, null, Modifier.size(24.dp), Folio.text) }
    }

    if (upright) {
        Column(
            modifier.then(gestures).verticalScroll(scroll, enabled = from < 0).padding(10.dp),
            Arrangement.spacedBy(Gap),
        ) { Slides() }
    } else {
        Row(
            modifier.then(gestures).horizontalScroll(scroll, enabled = from < 0)
                .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
            Arrangement.spacedBy(Gap),
        ) { Slides() }
    }
}

@Composable
private fun Thumb(
    editor: SlidesEditor, canvas: OfficeCanvasState, slide: String, index: Int,
    wide: androidx.compose.ui.unit.Dp, tall: androidx.compose.ui.unit.Dp, night: Boolean, number: Boolean,
    modifier: Modifier, lifted: Boolean, onClick: () -> Unit,
) {
    val thumbs = editor.thumbs ?: return
    DisposableEffect(slide) {
        thumbs.want(slide)
        onDispose { thumbs.unwant(slide) }
    }
    val current = index == canvas.part
    val label = stringResource(R.string.slides_sheet_title, index + 1)
    val accent = Folio.accent
    val shape = RoundedCornerShape(9.dp)
    Column(
        modifier.width(wide).clickable(role = Role.Button, onClick = onClick).semantics {
            contentDescription = label
            selected = current
        },
    ) {
        Box(
            Modifier.size(wide, tall)
                .drawBehind {
                    if (current || lifted) {
                        val ring = Ring.toPx()
                        drawRoundRect(
                            accent, Offset(-ring / 2, -ring / 2), Size(this.size.width + ring, this.size.height + ring),
                            CornerRadius(9.dp.toPx() + ring / 2), Stroke(ring),
                        )
                    }
                }
                .shadow(if (lifted) 10.dp else 0.dp, shape).clip(shape).background(paperColour(night)),
        ) {
            val picture = thumbs.picture(slide)
            if (picture != null) {
                Image(
                    picture, null, Modifier.size(wide, tall), contentScale = ContentScale.FillBounds,
                    colorFilter = if (night) officeNight else null,
                )
            }
        }
        if (number) {
            Text(
                "${index + 1}", Modifier.width(wide).height(21.dp).padding(top = 5.dp), Folio.textDim,
                textAlign = TextAlign.Center, style = Type.small, maxLines = 1,
            )
        }
    }
}
