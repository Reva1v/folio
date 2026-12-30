@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package app.folio.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import app.folio.R
import app.folio.data.Look

/** Design tokens; the source is docs/design/folio.css. */
@Immutable
data class Colors(
    val light: Boolean,
    val bg: Color, val docBg: Color, val surface: Color, val surfaceStrong: Color,
    val glass: Color, val glassDoc: Color, val sheet: Color, val line: Color, val lineSoft: Color,
    val text: Color, val textDim: Color,
    val accent: Color, val accentText: Color, val accentSoft: Color,
    val danger: Color, val dangerSoft: Color, val glow: List<Color>,
    /** The rim of the editing bar: this is not reading. */
    val accentLine: Color,
    /** The ground and the keys of our own keypad. */
    val keyboard: Color, val key: Color, val keyDim: Color,
    /** The dot of «Сохранено». */
    val saved: Color,
) {
    val onAccent = Color(0xFF2B1900)
    val star = Color(0xFFFFB85C)
}

/** The accent on dark, and its darker twin for text on light. */
enum class Accent(val color: Color, val onLight: Color, val title: Int) {
    AMBER(Color(0xFFFFB85C), Color(0xFF854700), R.string.accent_amber),
    SAND(Color(0xFFE9D0A2), Color(0xFF6B5320), R.string.accent_sand),
    CORAL(Color(0xFFFFA18C), Color(0xFF9A3520), R.string.accent_coral),
    MINT(Color(0xFF84D8B4), Color(0xFF0F6243), R.string.accent_mint),
    LILAC(Color(0xFFC8B4FF), Color(0xFF5B3FAE), R.string.accent_lilac),
}

private fun white(alpha: Float) = Color.White.copy(alpha = alpha)

private fun dark(accent: Accent) = Colors(
    light = false, bg = Color(0xFF0A0B0C), docBg = Color(0xFF101113), surface = white(.055f), surfaceStrong = white(.1f),
    glass = Color(0x9E181A1D), glassDoc = Color(0xF2141618), sheet = Color(0xFF17191C), line = white(.12f), lineSoft = white(.07f),
    text = Color(0xFFF3F5F7), textDim = Color(0xFFB3B9C0),
    accent = accent.color, accentText = accent.color, accentSoft = accent.color.copy(alpha = .16f),
    danger = Color(0xFFFF9A92), dangerSoft = Color(0x24FF786E), glow = listOf(white(.17f), white(.085f), white(.12f)),
    accentLine = accent.color.copy(alpha = .42f), keyboard = Color(0xFF1B1D20), key = Color(0xFF34383D), keyDim = Color(0xFF262A2E),
    saved = Color(0xFF8FD3A5),
)

private fun light(accent: Accent) = Colors(
    light = true, bg = Color(0xFFE6E9EC), docBg = Color(0xFFD9DCE0), surface = white(.62f), surfaceStrong = white(.9f),
    glass = Color(0xB3FAFBFC), glassDoc = Color(0xF2F8F9FA), sheet = Color(0xFFF1F3F5), line = Color(0x2110161C), lineSoft = Color(0x1410161C),
    text = Color(0xFF14181C), textDim = Color(0xFF48515A),
    accent = accent.color, accentText = accent.onLight, accentSoft = accent.onLight.copy(alpha = .16f),
    danger = Color(0xFFA3261D), dangerSoft = Color(0x1ABE281E), glow = listOf(Color.White, white(.85f), white(.9f)),
    accentLine = accent.onLight.copy(alpha = .38f), keyboard = Color(0xFFD9DDE1), key = Color.White, keyDim = Color(0xFFC3C9CF),
    saved = Color(0xFF1D6A3B),
)

private val LocalColors = staticCompositionLocalOf { dark(Accent.AMBER) }

val Folio: Colors @Composable get() = LocalColors.current

private val Onest = FontFamily(
    listOf(400, 500, 600, 700).map {
        Font(R.font.onest, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
    },
)

object Type {
    val title = TextStyle(fontFamily = Onest, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.02).em)
    val large = TextStyle(fontFamily = Onest, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.01).em)
    val medium = TextStyle(fontFamily = Onest, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontFamily = Onest, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium)
    val small = TextStyle(fontFamily = Onest, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium)
    val name = TextStyle(fontFamily = Onest, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold)
}

object Motion {
    val Decel = CubicBezierEasing(.05f, .7f, .1f, 1f)
    val Standard = CubicBezierEasing(.2f, 0f, 0f, 1f)
    val Accel = CubicBezierEasing(.3f, 0f, .8f, .15f)

    // Editing, in milliseconds.
    /** Viewer to editing and back. */
    const val ENTER = 300
    const val LEAVE = 200
    /** A panel in the keyboard's place. */
    const val PANEL = 300
    /** A thumbnail is held, lifted, and the others make room. */
    const val HOLD = 260
    const val LIFT = 160
    const val SPREAD = 200
    /** «Отменить» comes and stays. */
    const val TOAST = 250
    const val TOAST_STAYS = 6000
}

@Composable
fun FolioTheme(look: Look, accent: Accent, content: @Composable () -> Unit) {
    val isLight = when (look) {
        Look.DARK -> false
        Look.LIGHT -> true
        Look.SYSTEM -> !isSystemInDarkTheme()
    }
    val colors = if (isLight) light(accent) else dark(accent)
    val window = LocalActivity.current?.window
    SideEffect {
        if (window != null) {
            WindowCompat.getInsetsController(window, window.decorView).run {
                isAppearanceLightStatusBars = isLight
                isAppearanceLightNavigationBars = isLight
            }
        }
    }
    val base = if (isLight) lightColorScheme() else darkColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = colors.accentText, onPrimary = colors.onAccent, background = colors.bg, onBackground = colors.text,
            surface = colors.sheet, onSurface = colors.text, onSurfaceVariant = colors.textDim, error = colors.danger,
            surfaceContainer = colors.sheet, surfaceContainerHigh = colors.sheet, surfaceContainerLow = colors.sheet,
        ),
        typography = Typography(bodyLarge = Type.body, bodyMedium = Type.body, labelLarge = Type.body, headlineSmall = Type.large),
    ) {
        CompositionLocalProvider(LocalColors provides colors, LocalTextStyle provides Type.body.copy(color = colors.text), content = content)
    }
}

/** The ground with three soft lights. */
@Composable
fun Backdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = Folio
    Box(
        modifier.fillMaxSize().background(colors.bg).drawBehind {
            fun light(color: Color, x: Float, y: Float, radius: Float) =
                drawRect(Brush.radialGradient(listOf(color, Color.Transparent), Offset(size.width * x, size.height * y), radius))
            light(colors.glow[0], .96f, -.02f, 260.dp.toPx())
            light(colors.glow[1], -.12f, .44f, 270.dp.toPx())
            light(colors.glow[2], .88f, 1f, 260.dp.toPx())
        },
        content = content,
    )
}
