package app.folio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.data.Format
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import kotlin.math.roundToInt

/** A glass panel. With [behind] it blurs what scrolls under it, without it the panel is nearly solid. */
@Composable
fun Modifier.glass(shape: Shape, behind: HazeState? = null): Modifier {
    val colors = Folio
    val style = remember(colors.bg) {
        HazeBlurStyle {
            blurRadius(24.dp)
            backgroundColor(colors.bg)
            noiseFactor(0f)
        }
    }
    val ground = if (behind == null) {
        Modifier.background(colors.glassDoc)
    } else {
        Modifier.hazeBlur(HazeInput.Sources(behind), style, HazePerformanceMode.Performance).background(colors.glass)
    }
    return clip(shape).then(ground).border(1.dp, colors.line, shape)
}

@Composable
fun Modifier.panel(radius: Dp = 20.dp): Modifier = RoundedCornerShape(radius).let {
    clip(it).background(Folio.surface).border(1.dp, Folio.lineSoft, it)
}

@Composable
fun IconButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Folio.text, small: Boolean = false, onClick: () -> Unit) = Box(
    modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, Modifier.size(if (small) 20.dp else 24.dp), tint) }

/** 36 dp to see, 48 dp to touch. */
@Composable
fun Chip(text: String, on: Boolean, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val ground by animateColorAsState(if (on) Folio.accent else Folio.surface, tween(160, easing = Motion.Standard))
    val ink = if (on) Folio.onAccent else Folio.text
    Box(
        Modifier.height(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            Modifier.height(36.dp).clip(shape).background(ground).border(1.dp, if (on) Color.Transparent else Folio.line, shape).padding(horizontal = 14.dp),
            Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
        ) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp), ink)
            Text(text, color = ink, style = Type.body, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        }
    }
}

/** A row of choices, one of them on. [content] draws one choice in the given ink. */
@Composable
fun <T> Segments(choices: List<T>, chosen: T, modifier: Modifier, onChoose: (T) -> Unit, content: @Composable (T, Color) -> Unit) = Box(
    modifier.height(48.dp), contentAlignment = Alignment.Center,
) {
    val shape = RoundedCornerShape(13.dp)
    Box(Modifier.fillMaxWidth().height(40.dp).clip(shape).background(Folio.surface).border(1.dp, Folio.line, shape))
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        choices.forEach { choice ->
            val on = choice == chosen
            val ground by animateColorAsState(if (on) Folio.accent else Color.Transparent, tween(200, easing = Motion.Standard))
            Box(
                Modifier.weight(1f).height(48.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.RadioButton) { onChoose(choice) },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxWidth().height(32.dp).clip(RoundedCornerShape(9.dp)).background(ground), contentAlignment = Alignment.Center) {
                    content(choice, if (on) Folio.onAccent else Folio.textDim)
                }
            }
        }
    }
}

@Composable
fun <T> TextSegments(choices: List<Pair<T, String>>, chosen: T, modifier: Modifier = Modifier, onChoose: (T) -> Unit) =
    Segments(choices.map { it.first }, chosen, modifier, onChoose) { choice, ink ->
        Text(choices.first { it.first == choice }.second, color = ink, style = Type.name, maxLines = 1)
    }

enum class Tone { MAIN, PLAIN, DANGER }

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.MAIN, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) {
    val (ground, ink) = when {
        !enabled -> Folio.surface to Folio.textDim
        tone == Tone.MAIN -> Folio.accent to Folio.onAccent
        tone == Tone.DANGER -> Folio.dangerSoft to Folio.danger
        else -> Folio.surfaceStrong to Folio.text
    }
    Row(
        modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(ground)
            .clickable(enabled, role = Role.Button, onClick = onClick).padding(horizontal = 16.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(20.dp), ink)
        Text(text, color = ink, style = Type.body, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** The coloured mark of a file's type. */
@Composable
fun Tag(name: String, modifier: Modifier = Modifier) = Box(
    modifier.height(22.dp).clip(RoundedCornerShape(7.dp)).background(Format.ofName(name).category.color).padding(horizontal = 7.dp),
    contentAlignment = Alignment.Center,
) {
    Text(Format.extensionOf(name).uppercase(), color = Color.White, style = Type.small, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
}

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (String) -> Unit) =
    BasicTextField(
        value, onChange, modifier, singleLine = true, cursorBrush = SolidColor(Folio.accentText),
        textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = Folio.textDim, fontSize = 16.sp, maxLines = 1)
                inner()
            }
        },
    )

/** The frame of a search field, as in the design's bottom bars. */
@Composable
fun FieldBox(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.height(52.dp).clip(shape).background(Folio.surface).border(1.5.dp, Folio.accentText, shape).padding(horizontal = 14.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically, content,
    )
}

/** Pages from 1 to [pages]. Tells every step while dragged and [onDone] with the last one when let go. */
@Composable
fun PageSlider(page: Int, pages: Int, modifier: Modifier, onDrag: (Int) -> Unit, onDone: (Int) -> Unit) {
    val colors = Folio
    val dragged by rememberUpdatedState(onDrag)
    val done by rememberUpdatedState(onDone)
    Canvas(
        modifier.height(48.dp).semantics {
            progressBarRangeInfo = ProgressBarRangeInfo(page.toFloat(), 1f..pages.toFloat(), pages)
            setProgress { done(it.roundToInt().coerceIn(1, pages)); true }
        }.pointerInput(pages) {
            awaitEachGesture {
                val edge = 12.dp.toPx()
                fun at(x: Float) = (1 + (x - edge) / (size.width - 2 * edge) * (pages - 1)).roundToInt().coerceIn(1, pages)
                val down = awaitFirstDown()
                var last = at(down.position.x)
                dragged(last)
                drag(down.id) {
                    it.consume()
                    last = at(it.position.x)
                    dragged(last)
                }
                done(last)
            }
        },
    ) {
        val edge = 12.dp.toPx()
        val y = size.height / 2
        val x = edge + (size.width - 2 * edge) * (page - 1) / (pages - 1).coerceAtLeast(1)
        drawLine(colors.surfaceStrong, Offset(edge, y), Offset(size.width - edge, y), 6.dp.toPx(), StrokeCap.Round)
        drawLine(colors.accent, Offset(edge, y), Offset(x, y), 6.dp.toPx(), StrokeCap.Round)
        drawCircle(colors.accent, 12.dp.toPx(), Offset(x, y))
        drawCircle(Color(0xFF16191C), 10.5.dp.toPx(), Offset(x, y))
        drawCircle(colors.accent, 6.dp.toPx(), Offset(x, y))
    }
}

/** A whole-screen state: an icon on glass, what happened, what to do. */
@Composable
fun Message(icon: ImageVector, title: String, detail: String, modifier: Modifier = Modifier, actions: @Composable ColumnScope.() -> Unit = {}) = Column(
    modifier.fillMaxSize().padding(horizontal = 24.dp), Arrangement.Center, Alignment.CenterHorizontally,
) {
    Box(Modifier.size(72.dp).glass(RoundedCornerShape(22.dp)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(32.dp), Folio.textDim)
    }
    Text(title, Modifier.padding(top = 22.dp), Folio.text, style = Type.large, textAlign = TextAlign.Center)
    Text(detail, Modifier.padding(top = 10.dp, bottom = 22.dp).width(320.dp), Folio.textDim, style = Type.body, fontSize = 15.sp, lineHeight = 22.sp, textAlign = TextAlign.Center)
    Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), content = actions)
}
