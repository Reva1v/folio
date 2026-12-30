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
            stroke = SolidColor(Color.White), strokeLineWidth = 1.7f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        ).build()

/** The symbols of the design. */
object Icons {
    val Back = icon("M19.500 12H5M11 5.500L4.500 12l6.500 6.500")
    val Check = icon("M5 12.500l4.500 4.500L19 7.500")
    val Close = icon("M6 6l12 12M18 6L6 18")
    val Download = icon("M12 4v11M7.500 10.500L12 15l4.500-4.500M5 19.500h14")
    val Down = icon("M6 9.500l6 6 6-6")
    val Edit = icon("M4.500 19.500l.8-3.800L16 5l3 3L8.300 18.700zM13.500 7.500l3 3")
    val File = icon("M6 3.500h8l4.500 4.500v12.500H6zM14 3.500V8h4.500")
    val Folder = icon("M3.500 7.500a2 2 0 0 1 2-2h3.700l2.300 2.500h7a2 2 0 0 1 2 2v7.500a2 2 0 0 1 -2 2h-13a2 2 0 0 1 -2-2z")
    val Settings = icon("M4 7h9M17 7h3M4 17h3M11 17h9 M12.8,7a2.2,2.2 0 1,0 4.4,0a2.2,2.2 0 1,0 -4.4,0z M6.8,17a2.2,2.2 0 1,0 4.4,0a2.2,2.2 0 1,0 -4.4,0z")
    val Grid = icon("M6,4.5h3a1.5,1.5 0 0,1 1.5,1.5v3a1.5,1.5 0 0,1 -1.5,1.5h-3a1.5,1.5 0 0,1 -1.5,-1.5v-3a1.5,1.5 0 0,1 1.5,-1.5z M15,4.5h3a1.5,1.5 0 0,1 1.5,1.5v3a1.5,1.5 0 0,1 -1.5,1.5h-3a1.5,1.5 0 0,1 -1.5,-1.5v-3a1.5,1.5 0 0,1 1.5,-1.5z M6,13.5h3a1.5,1.5 0 0,1 1.5,1.5v3a1.5,1.5 0 0,1 -1.5,1.5h-3a1.5,1.5 0 0,1 -1.5,-1.5v-3a1.5,1.5 0 0,1 1.5,-1.5z M15,13.5h3a1.5,1.5 0 0,1 1.5,1.5v3a1.5,1.5 0 0,1 -1.5,1.5h-3a1.5,1.5 0 0,1 -1.5,-1.5v-3a1.5,1.5 0 0,1 1.5,-1.5z")
    val Library = icon("M6,4h3a2,2 0 0,1 2,2v5a2,2 0 0,1 -2,2h-3a2,2 0 0,1 -2,-2v-5a2,2 0 0,1 2,-2z M5.5,16h4a1.5,1.5 0 0,1 1.5,1.5v1a1.5,1.5 0 0,1 -1.5,1.5h-4a1.5,1.5 0 0,1 -1.5,-1.5v-1a1.5,1.5 0 0,1 1.5,-1.5z M15.5,4h3a1.5,1.5 0 0,1 1.5,1.5v1a1.5,1.5 0 0,1 -1.5,1.5h-3a1.5,1.5 0 0,1 -1.5,-1.5v-1a1.5,1.5 0 0,1 1.5,-1.5z M16,11h2a2,2 0 0,1 2,2v5a2,2 0 0,1 -2,2h-2a2,2 0 0,1 -2,-2v-5a2,2 0 0,1 2,-2z")
    val List = icon("M9 6.500h11M9 12h11M9 17.500h11M4.500 6.500v.01M4.500 12v.01M4.500 17.500v.01")
    val Lock = icon("M7.5,10.5h9a2.5,2.5 0 0,1 2.5,2.5v4.5a2.5,2.5 0 0,1 -2.5,2.5h-9a2.5,2.5 0 0,1 -2.5,-2.5v-4.5a2.5,2.5 0 0,1 2.5,-2.5z M8 10.500V8a4 4 0 0 1 8 0v2.500M12 14.500v1.500")
    val Moon = icon("M19.500 14.500A8 8 0 019.500 4.500a8 8 0 1 0 10 10z")
    val More = icon("M12 5.500v.01M12 12v.01M12 18.500v.01")
    val Pages = icon("M5,6h2a1.5,1.5 0 0,1 1.5,1.5v9a1.5,1.5 0 0,1 -1.5,1.5h-2a1.5,1.5 0 0,1 -1.5,-1.5v-9a1.5,1.5 0 0,1 1.5,-1.5z M12.5,4h5.5a2,2 0 0,1 2,2v12a2,2 0 0,1 -2,2h-5.5a2,2 0 0,1 -2,-2v-12a2,2 0 0,1 2,-2z")
    val Telegram = icon("M20 4.500L3.500 11l6 2.500L12 19.500zM20 4.500l-10.500 9")
    val Play = icon("M8 5.500v13l10.500-6.500z")
    val Print = icon("M7 8.500V4h10v4.500M7 17H5.500a2 2 0 0 1 -2-2v-4.500a2 2 0 0 1 2-2h13a2 2 0 0 1 2 2V15a2 2 0 0 1 -2 2H17 M8,13.5h8a1,1 0 0,1 1,1v4.5a1,1 0 0,1 -1,1h-8a1,1 0 0,1 -1,-1v-4.5a1,1 0 0,1 1,-1z")
    val Right = icon("M9.500 6l6 6-6 6")
    val Left = icon("M14.500 6l-6 6 6 6")
    val Search = icon("M4.5,11a6.5,6.5 0 1,0 13,0a6.5,6.5 0 1,0 -13,0z M16 16l4 4")
    val Share = icon("M12 15V4M8 7.500L12 3.500l4 4M5 12v5.500a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V12")
    val Sort = icon("M7.500 5v14M4 15.500L7.500 19l3.500-3.500M16.500 19V5M13 8.500L16.500 5 20 8.500")
    val Star = icon("M12 3.6l2.6 5.3 5.8.8-4.2 4.1 1 5.8-5.2-2.8-5.2 2.8 1-5.8L3.600 9.700l5.800-.8z")
    val Contents = icon("M4.500 6h15M8 12h11.500M8 18h11.500")
    val Trash = icon("M4.500 7h15M9.500 7V4.500h5V7M6.500 7l.8 12a1.500 1.500 0 0 0 1.500 1.500h6.400a1.500 1.500 0 0 0 1.500-1.500l.8-12M10 11v5.500M14 11v5.500")
    val Up = icon("M6 14.500l6-6 6 6")
    val Broken = icon("M6 3.500h8l4 4v5M6 3.500v17h5M14 3.500v4h4M17 15v3.500M17 21v.01")
    val Zip = icon("M6 3.500h8l4.500 4.500v12.500H6zM10 3.500v2M12 6.500v2M10 9.500v2M12 12.500v1.500M10 15h3v3h-3z")
    val Clock = icon("M4,12a8,8 0 1,0 16,0a8,8 0 1,0 -16,0z M12 7.500V12l3 2")
    val External = icon("M13.500 4.500h6v6M19 5l-8 8M10 5.500H6.500a2 2 0 0 0 -2 2v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V14")
    val StarOn = icon("M12 3.6l2.6 5.3 5.8.8-4.2 4.1 1 5.8-5.2-2.8-5.2 2.8 1-5.8L3.600 9.700l5.800-.8z", filled = true)
}
