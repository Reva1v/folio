package app.folio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private fun icon(path: String, filled: Boolean = false): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(
            PathParser().parsePathString(path).toNodes(),
            fill = if (filled) SolidColor(Color.White) else null,
            stroke = SolidColor(Color.White), strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()

object Icons {
    private const val STAR = "M12,3.5 L14.6,8.9 L20.5,9.7 L16.2,13.8 L17.3,19.7 L12,16.9 L6.7,19.7 L7.8,13.8 L3.5,9.7 L9.4,8.9 Z"
    val Files = icon("M6,3 H14 L19,8 V21 H6 Z M14,3 V8 H19 M9.5,12.5 H15.5 M9.5,16.5 H13.5")
    val Folder = icon("M3,6 H9.5 L11.5,8.5 H21 V19 H3 Z")
    val Star = icon(STAR)
    val StarOn = icon(STAR, filled = true)
    val Settings = icon("M4,7 H13 M17,7 H20 M15,5 V9 M4,17 H7 M11,17 H20 M9,15 V19")
    val Search = icon("M11,4 A7,7 0 1 1 10.99,4 Z M16.2,16.2 L20.5,20.5")
    val List = icon("M8,6 H20 M8,12 H20 M8,18 H20 M4,6 H4.01 M4,12 H4.01 M4,18 H4.01")
    val Grid = icon("M4,4 H10 V10 H4 Z M14,4 H20 V10 H14 Z M4,14 H10 V20 H4 Z M14,14 H20 V20 H14 Z")
    val Sort = icon("M7,5 V19 M4,16 L7,19 L10,16 M13,6 H20 M13,12 H18 M13,18 H16")
    val Close = icon("M6,6 L18,18 M18,6 L6,18")
    val Back = icon("M19,12 H5 M11,6 L5,12 L11,18")
    val Up = icon("M6,15 L12,9 L18,15")
    val Down = icon("M6,9 L12,15 L18,9")
    val More = icon("M12,5.5 V5.51 M12,12 V12.01 M12,18.5 V18.51")
    val Moon = icon("M20,14.5 A8.5,8.5 0 1 1 9.5,4 A7,7 0 0 0 20,14.5 Z")
    val Share = icon("M12,15 V4 M8,7.5 L12,3.5 L16,7.5 M5,12 V20 H19 V12")
    val Trash = icon("M4,7 H20 M9,7 V4 H15 V7 M6,7 L7,20 H17 L18,7 M10,11 V16 M14,11 V16")
}
