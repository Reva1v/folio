package app.folio.edit.slides

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.folio.R
import app.folio.edit.ActionSheet
import app.folio.edit.Palette
import app.folio.edit.Stepper
import app.folio.edit.ToolBar
import app.folio.edit.ToolButton
import app.folio.edit.ToolDock
import app.folio.edit.office.ObjectTarget
import app.folio.edit.office.OfficeCanvasState
import app.folio.exact.edit.OfficeKey
import app.folio.ui.Folio
import app.folio.ui.IconButton
import app.folio.ui.Icons
import app.folio.ui.Type
import app.folio.ui.glass

/** The tool bar with the strip of slides under it, or «Вид объекта» in the keyboard's place. */
@Composable
internal fun SlideDock(editor: SlidesEditor, canvas: OfficeCanvasState) {
    val landscape = landscape()
    val up = WindowInsets.ime.getBottom(LocalDensity.current) > 0 || editor.panel
    val noting = editor.notes?.focused == true
    // Nothing is left to look at.
    LaunchedEffect(editor.panel, canvas.target, canvas.cursor) {
        if (editor.panel && canvas.target == null && canvas.cursor == null) editor.closePanel()
    }
    val panel: (@Composable ColumnScope.() -> Unit)? = if (editor.panel) ({ LookPanel(editor, canvas) }) else null
    ToolDock(panel = panel) {
        if (landscape) return@ToolDock
        val tools = tools(editor, canvas, landscape)
        ToolBar { tools.forEach { Tool(it) } }
        // Under the tools, not over the keyboard: there is no room for it there.
        if (!up && !noting) {
            Box(Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp))) {
                SlideStrip(editor, canvas, editor.night, upright = false, Modifier.fillMaxWidth())
            }
        }
    }
    Sheets(editor, canvas)
}

/** In landscape the slides stand at the left and the tools at the right of the slide. */
@Composable
internal fun BoxScope.SlideColumns(
    editor: SlidesEditor, canvas: OfficeCanvasState, night: Boolean, up: Boolean, top: Dp, room: PaddingValues,
) {
    val direction = LocalLayoutDirection.current
    val shape = RoundedCornerShape(22.dp)
    if (!up) {
        SlideStrip(
            editor, canvas, night, upright = true,
            Modifier.align(Alignment.TopStart)
                .padding(start = room.calculateStartPadding(direction) + 8.dp, top = top, bottom = 8.dp)
                .width(120.dp).glass(shape),
        )
    }
    val tools = tools(editor, canvas, true)
    val across = if (up && tools.size > 2) 3 else 1
    Column(
        Modifier.align(Alignment.TopEnd)
            .padding(end = room.calculateEndPadding(direction) + 8.dp, top = top, bottom = room.calculateBottomPadding())
            .width(if (across == 3) 158.dp else 58.dp).glass(shape).verticalScroll(rememberScrollState()).padding(4.dp),
    ) {
        tools.chunked(across).forEach { row ->
            Row { row.forEach { Tool(it, Modifier.width(50.dp)) } }
        }
    }
}

private class SlideTool(
    val label: Int, val icon: ImageVector? = null, val glyph: String? = null, val caption: Boolean = false,
    val on: Boolean = false, val danger: Boolean = false, val glyphStyle: TextStyle = TextStyle.Default,
    val run: () -> Unit,
)

@Composable
private fun Tool(tool: SlideTool, modifier: Modifier = Modifier) = ToolButton(
    stringResource(tool.label), modifier, tool.icon, tool.glyph, tool.caption, tool.on, danger = tool.danger,
    glyphStyle = tool.glyphStyle, onClick = tool.run,
)

/** What can be done depends on what is chosen: nothing, an object, its text, the notes. */
private fun tools(editor: SlidesEditor, canvas: OfficeCanvasState, narrow: Boolean): List<SlideTool> {
    val words = !narrow
    fun on(command: String) = canvas.state(command) == "true"
    val look = SlideTool(R.string.slides_look, Icons.Fill, on = editor.panel) {
        if (editor.panel) editor.closePanel() else editor.openPanel()
    }
    val target = canvas.target
    return when {
        editor.notes?.focused == true ->
            listOf(SlideTool(R.string.slides_note_done, Icons.Check, caption = words) { editor.endNote() })
        canvas.cursor != null -> buildList {
            add(SlideTool(R.string.slides_bold, glyph = "Ж", on = on(".uno:Bold"), glyphStyle = BOLD) { editor.command("Bold") })
            add(SlideTool(R.string.slides_smaller, glyph = "А−") { editor.command("Shrink") })
            add(SlideTool(R.string.slides_bigger, glyph = "А+") { editor.command("Grow") })
            if (!narrow) {
                add(SlideTool(R.string.slides_left, Icons.AlignLeft, on = on(".uno:LeftPara")) { editor.command("LeftPara") })
                add(SlideTool(R.string.slides_centre, Icons.AlignCenter, on = on(".uno:CenterPara")) { editor.command("CenterPara") })
            }
            add(look)
            add(
                SlideTool(R.string.slides_typing_done, Icons.Check) {
                    // Out of the text: the object stays chosen.
                    canvas.key(OfficeKey.ESCAPE)
                    canvas.hideKeyboard()
                },
            )
        }
        target != null -> buildList {
            if (target.holdsText) add(SlideTool(R.string.slides_text, Icons.Edit, caption = words) { editor.typeInto(null) })
            if (target.type != ObjectTarget.GRAPHIC && target.type != ObjectTarget.OLE) {
                add(SlideTool(look.label, look.icon, caption = words, on = look.on, run = look.run))
            }
            add(SlideTool(R.string.slides_lower, Icons.LayerDown, caption = words) { editor.command("Backward") })
            add(SlideTool(R.string.slides_higher, Icons.LayerUp, caption = words) { editor.command("Forward") })
            add(SlideTool(R.string.slides_copy, Icons.Duplicate, caption = words) { editor.copyObject() })
            add(SlideTool(R.string.slides_delete, Icons.Trash, caption = words, danger = true) { editor.deleteObject() })
        }
        else -> listOf(
            SlideTool(R.string.slides_text, Icons.TextBox, caption = words) { editor.insertText() },
            SlideTool(R.string.slides_picture, Icons.Image, caption = words) { editor.insertPicture() },
            SlideTool(R.string.slides_shape, Icons.Shapes, caption = words) { editor.sheet = SlideSheet.SHAPE },
            SlideTool(R.string.slides_note, Icons.Note, caption = words) { editor.noting = true },
            SlideTool(R.string.slides_slide, Icons.Pages, caption = words) { editor.sheet = SlideSheet.SLIDE },
        )
    }
}

private val BOLD = TextStyle(fontWeight = FontWeight.ExtraBold)

private class Swatch(val colour: Color, val name: Int)

private val TEXT_COLOURS = listOf(
    Swatch(Color(0xFF1D2733), R.string.slides_dark), Swatch(Color.White, R.string.slides_white),
    Swatch(Color(0xFF4A5661), R.string.slides_grey), Swatch(Color(0xFFB85C1C), R.string.slides_orange),
    Swatch(Color(0xFF1E7A46), R.string.slides_green), Swatch(Color(0xFFB3261E), R.string.slides_red),
)
private val FILL_COLOURS = listOf(
    Swatch(Color.Transparent, R.string.slides_no_fill), Swatch(Color.White, R.string.slides_white),
    Swatch(Color(0xFFE08A45), R.string.slides_orange), Swatch(Color(0xFF21363D), R.string.slides_dark),
    Swatch(Color(0xFF8FA3AC), R.string.slides_grey), Swatch(Color(0xFFF4E3CC), R.string.slides_sand),
)

/** The engine says a colour as a number: -1 or all bits for none. */
private fun colourOf(said: String?): Color? {
    val value = said?.toLongOrNull() ?: return null
    return if (value in 0..0xFFFFFF) Color(0xFF000000 or value) else Color.Transparent
}

@Composable
private fun ColumnScope.LookPanel(editor: SlidesEditor, canvas: OfficeCanvasState) {
    fun on(command: String) = canvas.state(command) == "true"
    val type = canvas.target?.type
    val line = type == LINE && canvas.cursor == null
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.slides_look_title), Modifier.weight(1f), Folio.text, style = Type.medium)
        IconButton(Icons.Down, stringResource(R.string.slides_close)) { editor.closePanel() }
    }
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp)) {
        if (!line) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                ToolButton(
                    stringResource(R.string.slides_bold), Modifier.width(48.dp), glyph = "Ж", on = on(".uno:Bold"),
                    glyphStyle = BOLD,
                ) { editor.command("Bold") }
                ToolButton(
                    stringResource(R.string.slides_left), Modifier.width(48.dp), Icons.AlignLeft, on = on(".uno:LeftPara"),
                ) { editor.command("LeftPara") }
                ToolButton(
                    stringResource(R.string.slides_centre), Modifier.width(48.dp), Icons.AlignCenter,
                    on = on(".uno:CenterPara"),
                ) { editor.command("CenterPara") }
                ToolButton(
                    stringResource(R.string.slides_right), Modifier.width(48.dp), Icons.AlignRight,
                    on = on(".uno:RightPara"),
                ) { editor.command("RightPara") }
                Box(Modifier.weight(1f), Alignment.CenterEnd) {
                    // Empty when the sizes differ.
                    val size = canvas.state(".uno:FontHeight")?.toFloatOrNull()?.let { "%.0f".format(it) } ?: "—"
                    Stepper(size, { editor.command("Shrink") }, { editor.command("Grow") })
                }
            }
            Colours(R.string.slides_row_text, TEXT_COLOURS, colourOf(canvas.state(".uno:Color"))) {
                editor.colour("Color", it.toArgb() and 0xFFFFFF)
            }
            Colours(R.string.slides_row_fill, FILL_COLOURS, colourOf(canvas.state(".uno:FillColor"))) {
                editor.colour("FillColor", if (it == Color.Transparent) -1 else it.toArgb() and 0xFFFFFF)
            }
        }
        Colours(R.string.slides_row_line, TEXT_COLOURS, colourOf(canvas.state(".uno:XLineColor"))) {
            editor.colour("XLineColor", it.toArgb() and 0xFFFFFF)
        }
    }
}

@Composable
private fun Colours(title: Int, swatches: List<Swatch>, chosen: Color?, choose: (Color) -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.width(62.dp), Folio.textDim, style = Type.small)
        Palette(swatches.map { it.colour }, chosen, choose, Modifier.weight(1f), swatches.map { stringResource(it.name) })
    }
}

@Composable
private fun Sheets(editor: SlidesEditor, canvas: OfficeCanvasState) {
    val sheet = editor.sheet ?: return
    val index = canvas.part
    fun chosen(run: () -> Unit) {
        editor.sheet = null
        run()
    }
    val title = when (sheet) {
        SlideSheet.SLIDE -> stringResource(R.string.slides_sheet_title, index + 1)
        SlideSheet.LAYOUT -> stringResource(R.string.slides_layout_title)
        SlideSheet.SHAPE -> stringResource(R.string.slides_shape_title)
    }
    ActionSheet(title, emptyList(), { editor.sheet = null }) {
        Column(Modifier.padding(top = 8.dp)) {
            when (sheet) {
                SlideSheet.SLIDE -> {
                    Choice(Icons.Plus, R.string.slides_add) { editor.sheet = SlideSheet.LAYOUT }
                    Choice(Icons.Duplicate, R.string.slides_duplicate) { chosen { editor.duplicateSlide() } }
                    if (index > 0) {
                        Choice(Icons.Left, R.string.slides_earlier) { chosen { editor.moveSlide(index, index - 1) } }
                    }
                    if (index < canvas.parts.size - 1) {
                        Choice(Icons.Right, R.string.slides_later) { chosen { editor.moveSlide(index, index + 1) } }
                    }
                    Choice(Icons.Trash, R.string.slides_remove, danger = true) { chosen { editor.deleteSlide() } }
                }
                SlideSheet.LAYOUT -> LAYOUTS.forEach { (layout, name, icon) ->
                    Choice(icon, name) { chosen { editor.addSlide(layout) } }
                }
                SlideSheet.SHAPE -> SHAPES.forEach { (command, name, icon) ->
                    Choice(icon, name) { chosen { editor.insertShape(command) } }
                }
            }
        }
    }
}

/** LibreOffice's AutoLayout numbers. */
private val LAYOUTS = listOf(
    Triple(1, R.string.slides_layout_content, Icons.Contents),
    Triple(0, R.string.slides_layout_cover, Icons.Document),
    Triple(3, R.string.slides_layout_two, Icons.Grid),
    Triple(19, R.string.slides_layout_title_only, Icons.TextBox),
    Triple(20, R.string.slides_layout_blank, Icons.File),
)
private val SHAPES = listOf(
    Triple("BasicShapes.rectangle", R.string.slides_rectangle, Icons.Borders),
    Triple("BasicShapes.ellipse", R.string.slides_circle, Icons.Shapes),
    Triple("Line?CreateDirectly:bool=true", R.string.slides_line, Icons.Minus),
    Triple("ArrowShapes.right-arrow", R.string.slides_arrow, Icons.Right),
)

@Composable
private fun Choice(icon: ImageVector, title: Int, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) Folio.danger else Folio.text
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp))
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), ink)
        Text(stringResource(title), color = ink, style = Type.body)
    }
}
