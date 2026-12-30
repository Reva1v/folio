@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package app.folio.edit.sheet

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.folio.R
import app.folio.edit.ActionSheet
import app.folio.edit.SheetAction
import app.folio.ui.FieldBox
import app.folio.ui.Folio
import app.folio.ui.Icons
import app.folio.ui.Tone
import app.folio.ui.Type

/** The lists of actions that come from the bottom, and the question before a merge that loses values. */
@Composable
internal fun SheetMenus(editor: SheetEditor) {
    val ui = editor.ui
    ui.merge?.let { block ->
        ActionSheet(
            stringResource(R.string.sheet_merged_title),
            listOf(
                SheetAction(stringResource(R.string.sheet_merge), Tone.MAIN) { editor.merge(block) },
                SheetAction(stringResource(R.string.sheet_cancel_action)) { ui.merge = null },
            ),
            onDismiss = { ui.merge = null },
            text = stringResource(R.string.sheet_merged_text),
            icon = Icons.Merge,
        )
    }
    val menu = ui.menu ?: return
    val close = {
        ui.menu = null
        ui.renaming = false
    }
    ModalBottomSheet(
        close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), containerColor = Folio.sheet, scrimColor = Color(0x8F040506),
        dragHandle = { Box(Modifier.padding(vertical = 10.dp).size(36.dp, 4.dp).clip(CircleShape).background(Folio.textDim)) },
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 24.dp)) {
            when (menu) {
                SheetMenu.ROW -> Rows(editor)
                SheetMenu.COLUMN -> Columns(editor)
                SheetMenu.INSERT -> Insert(editor)
                SheetMenu.SORT -> Sort(editor)
                SheetMenu.CELLS -> CellActions(editor)
                SheetMenu.TAB -> TabActions(editor)
            }
        }
    }
}

@Composable
private fun Title(text: String) =
    Text(text, Modifier.padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 8.dp), Folio.text, style = Type.large)

@Composable
private fun Item(icon: ImageVector, title: String, danger: Boolean = false, onClick: () -> Unit) {
    val ink = if (danger) Folio.danger else Folio.text
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(15.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), ink)
        Text(title, Modifier.weight(1f), ink, style = Type.body)
    }
}

private fun named(block: Block, rows: Boolean): String = if (rows) {
    if (block.top == block.bottom) "${block.top + 1}" else "${block.top + 1}–${block.bottom + 1}"
} else {
    if (block.left == block.right) Cells.column(block.left) else Cells.column(block.left) + "–" + Cells.column(block.right)
}

@Composable
private fun Rows(editor: SheetEditor) {
    Title(stringResource(R.string.sheet_row, named(editor.sheet.selection, rows = true)))
    Item(Icons.RowAdd, stringResource(R.string.sheet_row_above)) { editor.insertRows(after = false) }
    Item(Icons.RowAdd, stringResource(R.string.sheet_row_below)) { editor.insertRows(after = true) }
    Item(Icons.Hidden, stringResource(R.string.sheet_hide)) { editor.hideRows() }
    Item(Icons.Trash, stringResource(R.string.sheet_row_delete), danger = true) { editor.deleteRows() }
}

@Composable
private fun Columns(editor: SheetEditor) {
    Title(stringResource(R.string.sheet_column, named(editor.sheet.selection, rows = false)))
    Item(Icons.ColumnAdd, stringResource(R.string.sheet_column_left)) { editor.insertColumns(after = false) }
    Item(Icons.ColumnAdd, stringResource(R.string.sheet_column_right)) { editor.insertColumns(after = true) }
    Item(Icons.Sort, stringResource(R.string.sheet_sort_up)) { editor.sort(ascending = true) }
    Item(Icons.Sort, stringResource(R.string.sheet_sort_down)) { editor.sort(ascending = false) }
    Item(Icons.Hidden, stringResource(R.string.sheet_hide)) { editor.hideColumns() }
    Item(Icons.Trash, stringResource(R.string.sheet_column_delete), danger = true) { editor.deleteColumns() }
}

@Composable
private fun Insert(editor: SheetEditor) {
    val block = editor.sheet.selection
    Title(stringResource(R.string.sheet_insert_delete))
    Item(Icons.RowAdd, stringResource(R.string.sheet_insert_row_above)) { editor.insertRows(after = false) }
    Item(Icons.RowAdd, stringResource(R.string.sheet_insert_row_below)) { editor.insertRows(after = true) }
    Item(Icons.ColumnAdd, stringResource(R.string.sheet_insert_column_left)) { editor.insertColumns(after = false) }
    Item(Icons.ColumnAdd, stringResource(R.string.sheet_insert_column_right)) { editor.insertColumns(after = true) }
    Item(Icons.RowDelete, stringResource(R.string.sheet_delete_row, named(block, rows = true)), danger = true) { editor.deleteRows() }
    Item(Icons.ColumnDelete, stringResource(R.string.sheet_delete_column, named(block, rows = false)), danger = true) {
        editor.deleteColumns()
    }
    Item(Icons.Eye, stringResource(R.string.sheet_show_all)) { editor.showAll() }
}

@Composable
private fun CellActions(editor: SheetEditor) {
    val sheet = editor.sheet
    Title(stringResource(R.string.sheet_cells, sheet.selection.address))
    Item(Icons.Eraser, stringResource(R.string.sheet_clear)) { editor.clearCells() }
    if (!sheet.selection.single) {
        Item(Icons.Merge, stringResource(if (sheet.ranged) R.string.sheet_merge else R.string.sheet_unmerge)) { editor.toggleMerge() }
    }
    Item(Icons.Filter, stringResource(R.string.sheet_sort_menu)) { editor.ui.menu = SheetMenu.SORT }
    Item(Icons.RowAdd, stringResource(R.string.sheet_rows_columns)) { editor.ui.menu = SheetMenu.INSERT }
}

@Composable
private fun Sort(editor: SheetEditor) {
    val sheet = editor.sheet
    val column = Cells.column(sheet.selection.left)
    // The number in the cursor cell is the natural bound; without one, the average of the column.
    val shown = editor.canvas?.shown.orEmpty()
    val bound = numberOf(shown).takeIf { !sheet.ranged && sheet.cursor.top > 0 }
    Title(stringResource(R.string.sheet_sort_title, column))
    Item(Icons.Sort, stringResource(R.string.sheet_sort_up)) { editor.sort(ascending = true) }
    Item(Icons.Sort, stringResource(R.string.sheet_sort_down)) { editor.sort(ascending = false) }
    Item(
        Icons.Filter,
        if (bound != null) stringResource(R.string.sheet_filter_above, shown) else stringResource(R.string.sheet_filter_average),
    ) { editor.filterAbove(bound) }
    Item(Icons.Filter, stringResource(R.string.sheet_filter_filled)) { editor.filterFilled() }
    Item(Icons.Eye, stringResource(R.string.sheet_show_all)) { editor.showAll() }
}

@Composable
private fun TabActions(editor: SheetEditor) {
    val canvas = editor.canvas ?: return
    val name = canvas.parts.getOrNull(canvas.part)?.name ?: return
    Title(stringResource(R.string.sheet_tab_title, name))
    // A screen on its side has no row of tabs: the other sheets are gone to from here.
    val land = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (editor.ui.renaming) {
        val typed = rememberTextFieldState(name)
        val label = stringResource(R.string.sheet_name_field)
        FieldBox(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp)) {
            BasicTextField(
                typed, Modifier.weight(1f).semantics { contentDescription = label },
                textStyle = Type.body.copy(color = Folio.text, fontSize = 16.sp), lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = SolidColor(Folio.accentText), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                onKeyboardAction = { editor.renameSheet(typed.text.toString()) },
            )
        }
        Item(Icons.Check, stringResource(R.string.sheet_save_name)) { editor.renameSheet(typed.text.toString()) }
        return
    }
    if (land) {
        canvas.parts.forEachIndexed { index, part ->
            if (part.visible && index != canvas.part) {
                Item(Icons.Table, stringResource(R.string.sheet_go_to, part.name)) {
                    editor.ui.menu = null
                    editor.turnTo(index)
                }
            }
        }
        Item(Icons.Plus, stringResource(R.string.sheet_add)) {
            editor.ui.menu = null
            editor.addSheet()
        }
    }
    Item(Icons.Edit, stringResource(R.string.sheet_rename)) { editor.ui.renaming = true }
    Item(Icons.Duplicate, stringResource(R.string.sheet_duplicate)) { editor.duplicateSheet() }
    Item(Icons.Left, stringResource(R.string.sheet_move_left)) { editor.moveSheet(-1) }
    Item(Icons.Right, stringResource(R.string.sheet_move_right)) { editor.moveSheet(1) }
    canvas.parts.forEachIndexed { index, part ->
        if (!part.visible) Item(Icons.Eye, stringResource(R.string.sheet_show_hidden, part.name)) { editor.showSheet(index) }
    }
    Item(Icons.Hidden, stringResource(R.string.sheet_hide)) { editor.hideSheet() }
    Item(Icons.Trash, stringResource(R.string.sheet_delete), danger = true) { editor.deleteSheet() }
}
