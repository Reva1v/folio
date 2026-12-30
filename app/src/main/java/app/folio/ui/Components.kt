package app.folio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazePerformanceMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur

val PanelShape = RoundedCornerShape(20.dp)
val ControlShape = RoundedCornerShape(12.dp)

private val glass = HazeBlurStyle {
    blurRadius(24.dp)
    backgroundColor(Folio.Background)
    noiseFactor(0f)
}

/** A glass panel. With [behind] it blurs what scrolls under it, without it the panel is nearly solid. */
fun Modifier.glass(behind: HazeState? = null, shape: Shape = PanelShape): Modifier = clip(shape)
    .then(
        if (behind == null) {
            Modifier.background(Folio.PanelSolid)
        } else {
            Modifier.hazeBlur(HazeInput.Sources(behind), glass, HazePerformanceMode.Performance).background(Folio.Panel)
        },
    )
    .border(1.dp, Folio.Outline, shape)

@Composable
fun IconButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, tint: Color = Folio.Text, onClick: () -> Unit) = Box(
    modifier.size(48.dp).clip(ControlShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
    contentAlignment = Alignment.Center,
) { Icon(icon, label, Modifier.size(22.dp), tint) }

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) = Box(
    Modifier.heightIn(min = 40.dp).clip(ControlShape).background(if (on) Folio.ControlOn else Folio.Control)
        .border(1.dp, if (on) Folio.Accent.copy(alpha = .6f) else Folio.Outline, ControlShape)
        .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = if (on) Folio.Text else Folio.TextDim, fontSize = 14.sp, fontWeight = FontWeight.Medium) }

@Composable
fun MainButton(text: String, modifier: Modifier = Modifier, accent: Boolean = true, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 48.dp).clip(ControlShape).background(if (accent) Folio.Accent else Folio.ControlOn)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp),
    contentAlignment = Alignment.Center,
) { Text(text, color = if (accent) Folio.OnAccent else Folio.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }

@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, onDone: () -> Unit = {}, onChange: (String) -> Unit) =
    BasicTextField(
        value, onChange, modifier, singleLine = true, cursorBrush = SolidColor(Folio.Accent),
        textStyle = TextStyle(Folio.Text, 16.sp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onDone() }),
        decorationBox = { inner ->
            Box(contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) Text(hint, color = Folio.TextDim, fontSize = 16.sp, maxLines = 1)
                inner()
            }
        },
    )

/** A whole-screen message: nothing found, no access, a file that cannot be shown. */
@Composable
fun Message(title: String, detail: String, modifier: Modifier = Modifier, actions: @Composable () -> Unit = {}) = Box(
    modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Folio.Text, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(detail, color = Folio.TextDim, fontSize = 15.sp, textAlign = TextAlign.Center)
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { actions() }
    }
}
