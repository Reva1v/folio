package app.folio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Design tokens. The design from Claude Design replaces these values. */
object Folio {
    val Background = Color(0xFF0B0C0F)
    val Accent = Color(0xFF60CDFF)
    val OnAccent = Color(0xFF05202E)
    val Text = Color(0xFFF3F4F6)
    val TextDim = Color(0xFFA6ABB5)
    val Panel = Color(0xB31B1D22)
    val PanelSolid = Color(0xF21B1D22)
    val Control = Color(0x14FFFFFF)
    val ControlOn = Color(0x2BFFFFFF)
    val Outline = Color(0x1FFFFFFF)
    val Danger = Color(0xFFFF7A70)
}

@Composable
fun FolioTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Folio.Accent, onPrimary = Folio.OnAccent, background = Folio.Background, onBackground = Folio.Text,
        surface = Color(0xFF1B1D22), onSurface = Folio.Text, onSurfaceVariant = Folio.TextDim, error = Folio.Danger,
        surfaceContainerHigh = Color(0xFF1F2227), surfaceContainerLow = Color(0xFF17191D),
    ),
    content = content,
)

/** Near-black ground with soft grey light, the look of frame-rust. */
@Composable
fun Backdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) = Box(
    modifier.fillMaxSize().background(Folio.Background).drawBehind {
        drawRect(Brush.radialGradient(listOf(Color(0x40AEB6C4), Color.Transparent), Offset(size.width * .15f, 0f), size.width * .9f))
        drawRect(Brush.radialGradient(listOf(Color(0x2E8FA3B8), Color.Transparent), Offset(size.width, size.height * .6f), size.width))
    },
    content = content,
)
