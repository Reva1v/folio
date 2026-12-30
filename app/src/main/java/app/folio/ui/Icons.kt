package app.folio.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** [heavy] is drawn thicker: the dots of a list. */
private fun icon(path: String, filled: Boolean = false, heavy: String? = null): ImageVector =
    ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .apply {
            stroke(path, 1.7f, filled)
            if (heavy != null) stroke(heavy, 3f)
        }.build()

private fun ImageVector.Builder.stroke(path: String, width: Float, filled: Boolean = false) = addPath(
    PathParser().parsePathString(path).toNodes(),
    fill = if (filled) SolidColor(Color.White) else null,
    stroke = SolidColor(Color.White), strokeLineWidth = width,
    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
)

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

    // Editing (docs/design/editing).
    val Undo = icon("M8.5 5L4 9.5l4.5 4.5M4.5 9.5H14a5 5 0 0 1 0 10H9")
    val Redo = icon("M15.5 5L20 9.5 15.5 14M19.5 9.5H10a5 5 0 0 0 0 10h5")
    val Plus = icon("M12 5v14M5 12h14")
    val Minus = icon("M5.5 12h13")
    val Save = icon("M5 5h11l3 3v11H5zM8.5 5v4.5h6V5M8.5 19v-5h7v5")
    val Duplicate = icon("M10.5 8h7a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1 -2.5 2.5h-7a2.5 2.5 0 0 1 -2.5 -2.5v-7a2.5 2.5 0 0 1 2.5 -2.5z M16 8V6a2 2 0 0 0 -2 -2H6a2 2 0 0 0 -2 2v8a2 2 0 0 0 2 2h2")
    val Eye = icon("M3 12s3.2 -6 9 -6 9 6 9 6 -3.2 6 -9 6 -9 -6 -9 -6z M9.5 12a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0 -5 0z")
    val Hidden = icon("M4 4l16 16M9.5 6.5A9 9 0 0 1 12 6c5.8 0 9 6 9 6a15 15 0 0 1 -2.7 3.3M6 8.3A15 15 0 0 0 3 12s3.2 6 9 6a9 9 0 0 0 3.5 -0.7")
    val Image = icon("M6.5 5h11a2.5 2.5 0 0 1 2.5 2.5v9a2.5 2.5 0 0 1 -2.5 2.5h-11a2.5 2.5 0 0 1 -2.5 -2.5v-9a2.5 2.5 0 0 1 2.5 -2.5z M7.5 10a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0 -3 0z M5 17l5 -4 3 2.5 3 -3 4 4")
    val Document = icon("M6 3.5h8l4.5 4.5v12.5H6zM14 3.5V8h4.5M9 12h6M9 15.5h6")
    val Table = icon("M6 5h12a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2h-12a2 2 0 0 1 -2 -2v-10a2 2 0 0 1 2 -2z M4 10h16M4 14.5h16M10.5 5v14")
    val Shapes = icon("M5.5 10h7a1.5 1.5 0 0 1 1.5 1.5v7a1.5 1.5 0 0 1 -1.5 1.5h-7a1.5 1.5 0 0 1 -1.5 -1.5v-7a1.5 1.5 0 0 1 1.5 -1.5z M10 9a5 5 0 1 0 10 0a5 5 0 1 0 -10 0z")
    val Markdown = icon("M5.5 6h13a2.5 2.5 0 0 1 2.5 2.5v7a2.5 2.5 0 0 1 -2.5 2.5h-13a2.5 2.5 0 0 1 -2.5 -2.5v-7a2.5 2.5 0 0 1 2.5 -2.5z M6.5 14.5v-5l2.3 2.8 2.2 -2.8v5M16.5 9.5v5M14.5 12.7l2 2 2 -2")
    val Link = icon("M10 14a4 4 0 0 0 5.7 0l3 -3A4 4 0 0 0 13 5.3l-1 1M14 10a4 4 0 0 0 -5.7 0l-3 3A4 4 0 0 0 11 18.7l1 -1")
    val Underline = icon("M7 4.5V11a5 5 0 0 0 10 0V4.5M5.5 20h13")
    val Strike = icon("M4 12h16M16.5 7.5c-1 -4 -9 -3.5 -9 0.5 0 1.5 1 2.5 2.5 3M7.5 16c0.7 4.5 9.5 4 9.5 -0.5 0 -0.6 -0.1 -1 -0.3 -1.5")
    val Fill = icon("M11 3.5l7.5 7.5 -6.5 6.5a1.5 1.5 0 0 1 -2 0l-5.5 -5.5a1.5 1.5 0 0 1 0 -2zM5 11h13M20 14c1.2 1.8 1.5 2.5 1.5 3.2a1.5 1.5 0 0 1 -3 0c0 -0.7 0.3 -1.4 1.5 -3.2z")
    val AlignLeft = icon("M4 6h16M4 10h10M4 14h16M4 18h10")
    val AlignCenter = icon("M4 6h16M7 10h10M4 14h16M7 18h10")
    val AlignRight = icon("M4 6h16M10 10h10M4 14h16M10 18h10")
    val AlignJustify = icon("M4 6h16M4 10h16M4 14h16M4 18h16")
    val BulletList = icon("M10 6.5h10M10 12h10M10 17.5h10", heavy = "M5 6.5v0.01M5 12v0.01M5 17.5v0.01")
    val NumberList = icon("M11 6.5h9M11 12h9M11 17.5h9M4.5 5l1.5 -1v5M4.5 14.5c0.4 -1.2 2.7 -1 2.5 0.5 -0.1 1 -2.5 2.2 -2.5 3.5H7")
    val PageBreak = icon("M6 9V4h12v5M6 15v5h12v-5M3.5 12h2M8 12h2.5M13.5 12H16M18.5 12h2")
    val Keyboard = icon("M5.2 6h13.6a2.2 2.2 0 0 1 2.2 2.2v7.6a2.2 2.2 0 0 1 -2.2 2.2h-13.6a2.2 2.2 0 0 1 -2.2 -2.2v-7.6a2.2 2.2 0 0 1 2.2 -2.2z M7 10v0.01M10.3 10v0.01M13.7 10v0.01M17 10v0.01M8.5 14h7")
    val KeyboardHide = icon("M5.5 4h13a2 2 0 0 1 2 2v6.5a2 2 0 0 1 -2 2h-13a2 2 0 0 1 -2 -2v-6.5a2 2 0 0 1 2 -2z M7 7.5v0.01M10.3 7.5v0.01M13.7 7.5v0.01M17 7.5v0.01M9 11h6M9.5 18l2.5 2.5 2.5 -2.5")
    val Shift = icon("M12 4.5L4.5 12.5h4V19h7v-6.5h4z")
    val Globe = icon("M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0z M4 12h16M12 4c5 5 5 11 0 16M12 4c-5 5 -5 11 0 16")
    val Backspace = icon("M8.5 5.5h10a2 2 0 0 1 2 2v9a2 2 0 0 1 -2 2h-10L3 12zM11 9.5l5 5M16 9.5l-5 5")
    val Enter = icon("M19 6v6.5H5.5M9.5 8.5l-4 4 4 4")
    val Sigma = icon("M17.5 8V5H6.5l6 7 -6 7h11v-3")
    val RowAdd = icon("M5.5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1 -1.5 1.5h-13a1.5 1.5 0 0 1 -1.5 -1.5v-3a1.5 1.5 0 0 1 1.5 -1.5z M12 14v6M9 17h6")
    val ColumnAdd = icon("M6 4h3a1.5 1.5 0 0 1 1.5 1.5v13a1.5 1.5 0 0 1 -1.5 1.5h-3a1.5 1.5 0 0 1 -1.5 -1.5v-13a1.5 1.5 0 0 1 1.5 -1.5z M14 12h6M17 9v6")
    val RowDelete = icon("M5.5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1 -1.5 1.5h-13a1.5 1.5 0 0 1 -1.5 -1.5v-3a1.5 1.5 0 0 1 1.5 -1.5z M9.5 14.5l5 5M14.5 14.5l-5 5")
    val ColumnDelete = icon("M6 4h3a1.5 1.5 0 0 1 1.5 1.5v13a1.5 1.5 0 0 1 -1.5 1.5h-3a1.5 1.5 0 0 1 -1.5 -1.5v-13a1.5 1.5 0 0 1 1.5 -1.5z M14.5 9.5l5 5M19.5 9.5l-5 5")
    val Merge = icon("M4.5 8V5h15v3M4.5 16v3h15v-3M3.5 12h6M7.5 10l2 2 -2 2M20.5 12h-6M16.5 10l-2 2 2 2")
    val Borders = icon("M5.5 4.5h13a1 1 0 0 1 1 1v13a1 1 0 0 1 -1 1h-13a1 1 0 0 1 -1 -1v-13a1 1 0 0 1 1 -1z M12 4.5v1.5M12 8.5v1.5M12 12.5v1.5M12 16.5v1.5M4.5 12h1.5M8.5 12h1.5M12.5 12h1.5M16.5 12h1.5")
    val Filter = icon("M4 6h16M7 12h10M10 18h4")
    val FillDown = icon("M6.5 3.5h11a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1 -1.5 1.5h-11a1.5 1.5 0 0 1 -1.5 -1.5v-3a1.5 1.5 0 0 1 1.5 -1.5z M12 13v7M8.5 16.5L12 20l3.5 -3.5")
    val Marker = icon("M9 14.5l-1 -3L15.5 4l4.5 4.5 -7.5 7.5 -3 -1zM8.5 14.5L6 17l2 2h1.5l2 -3M4 21h16")
    val Pen = icon("M4 18c2 -6 5 -10 6.5 -8.5S7 17 9 17s4 -7 6 -6 -1 4 1 4 2.5 -1 4 -2")
    val Eraser = icon("M9 19.5l-4.5 -4.5a1.5 1.5 0 0 1 0 -2.1L13 4.4a1.5 1.5 0 0 1 2.1 0l4.5 4.5a1.5 1.5 0 0 1 0 2.1L11 19.5zM8.5 9l6.5 6.5M8 19.5h12")
    val TextBox = icon("M5 7.5V5h14v2.5M12 5v14M9 19h6")
    val Note = icon("M5.5 4.5h13a1.5 1.5 0 0 1 1.5 1.5v9a1.5 1.5 0 0 1 -1.5 1.5H13l-4 3.5v-3.5H5.5A1.5 1.5 0 0 1 4 15V6a1.5 1.5 0 0 1 1.5 -1.5zM8 8.5h8M8 12h5")
    val Signature = icon("M4 20h16M5 15.5c3 -1 6 -10 8.5 -11 2 -0.6 1.5 3 -1 6.5 -1.5 2.2 -3 4.5 -1.5 4.5s2 -2.5 3.5 -2.5 0.5 2 2 2 1.5 -1 2.5 -1.5")
    val Rotate = icon("M19 5v5h-5M19 10a7.5 7.5 0 1 0 0.5 4")
    val PagesApart = icon("M6 3.5h7l4 4V12M6 3.5V20h5M13 3.5v4h4M14 17.5h7M18 14.5l3 3 -3 3")
    val LayerUp = icon("M12 4l8 4.5 -8 4.5 -8 -4.5zM4 13l8 4.5 8 -4.5M12 21v-1")
    val LayerDown = icon("M12 11l8 4.5 -8 4.5 -8 -4.5zM4 11l8 -4.5 8 4.5")
}
