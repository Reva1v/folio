package app.folio.edit.sheet

import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.folio.R
import app.folio.edit.ContextAction
import app.folio.edit.ContextMenuBar
import app.folio.edit.EditHost
import app.folio.edit.EditMenuItem
import app.folio.edit.office.OfficeCanvas
import app.folio.edit.office.OfficeCanvasState
import app.folio.edit.office.OfficeClipboard
import app.folio.edit.office.OfficeEditor
import app.folio.edit.office.OfficeGestures
import app.folio.edit.overSelection
import app.folio.exact.edit.OfficeEvent
import app.folio.exact.edit.OfficeException
import app.folio.exact.edit.OfficeKey
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import app.folio.ui.Folio
import app.folio.ui.Icons
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Excel editor: the engine's picture of the sheet with our own heads, selection and input over it. Cells are never
 * typed in inside the engine, the formula bar hands it finished values.
 */
internal class SheetEditor(host: EditHost) : OfficeEditor(host) {
    val ui = GridUi()

    /** For words and the clipboard. */
    val context get() = host.context

    private var opened by mutableStateOf<Sheet?>(null)
    val sheet: Sheet get() = checkNotNull(opened)

    /** Null until the table of function names is read. */
    var bar by mutableStateOf<FormulaBar?>(null)
        private set

    lateinit var layer: GridLayer
        private set

    var heads = HeadSizes(0f, 0f)
        private set

    private var formats: NumberFormats? = null

    override fun onOpened(canvas: OfficeCanvasState) {
        canvas.drawsCell = false
        formats = NumberFormats(canvas.session)
        val sheet = Sheet(canvas)
        opened = sheet
        canvas.relevel = sheet::relevel
        layer = GridLayer(host.context, Density(host.context), sheet, ui)
        sheet.onSelected = { bar?.onCell(it) }
        sheet.reload()
        val file = work
        canvas.scope.launch {
            if (file != null) sheet.fileFrozen = withContext(Dispatchers.IO) { FrozenPanes.read(file) }
        }
        canvas.scope.launch {
            val formulas = loadFormulas(host.context)
            val cells = SessionCells(canvas.session, canvas.scope) { Log.w("FolioEdit", "the cell was not written", it) }
            val made = FormulaBar(formulas, Counted(cells))
            made.onEnded = ::ended
            // Only while the grid shows the sheet of that cell.
            made.onElsewhere = { if (canvas.part == made.part) sheet.adopt(it) }
            made.onArray = { state.say(host.context.getString(R.string.sheet_array_formula)) }
            made.onPart(canvas.part)
            made.onFormula(canvas.formula)
            bar = made
            sheet.repeat()
            made.onShown(canvas.shown)
        }
    }

    /** What [SessionCells] does past the canvas counts as a change. */
    private inner class Counted(private val cells: SessionCells) : SheetCells by cells {
        override fun enter(part: Int, address: String, content: String) =
            writeCell(part) { cells.enter(part, address, content) }

        override fun clear(part: Int, address: String) = writeCell(part) { cells.clear(part, address) }
    }

    /**
     * [send] sends one write to the sheet [part] before it returns. A protected sheet takes nothing into a locked cell
     * and says so in a dialog that nobody sees: what was not taken is told.
     */
    private fun writeCell(part: Int, send: () -> Unit) {
        val open = canvas
        if (open == null || open.parts.getOrNull(part)?.locked != true) {
            send()
            edited()
            return
        }
        open.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (makesStep(send)) edited() else refused(part)
        }
    }

    /** Nothing was changed on [part]: said when the reason is its protection. */
    private fun refused(part: Int) {
        if (canvas?.parts?.getOrNull(part)?.locked == true) state.say(host.context.getString(R.string.sheet_protected))
    }

    /**
     * [action] on the sheet [part], whole (see [whole]). What it returns is said with «Отменить» when the workbook did
     * change; an empty string for a change that needs no words, null when nothing was to be changed.
     */
    fun carryOut(part: Int, action: suspend (OfficeCanvasState) -> String?) {
        val open = canvas ?: return
        open.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var said: String? = null
            val steps = whole {
                // Never on another sheet than the one the finger was on.
                if (open.part != part) open.showPart(part)
                said = action(open)
            }
            val words = said ?: return@launch
            if (steps == 0) refused(part) else if (words.isNotEmpty()) state.say(words, undo = true)
        }
    }

    /** A format of the panel, for what is selected. */
    fun format(command: Uno) {
        val open = canvas ?: return
        val part = open.part
        open.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (open.parts.getOrNull(part)?.locked != true) {
                open.run(command)
            } else {
                var sent: Job? = null
                if (!makesStep { sent = launch(start = CoroutineStart.UNDISPATCHED) { open.run(command) } }) refused(part)
                sent?.join()
            }
            // Wrapped and larger text makes rows higher.
            sheet.reload()
        }
    }

    /** «Деньги»: the money of the phone's country, which the engine's own command does not know. */
    fun money() {
        val open = canvas ?: return
        val formats = formats ?: return
        val money = Money.of(host.context) ?: return format(Uno("NumberFormatCurrency"))
        commit()
        open.commitCell()
        // The search for the format pastes, which a protected sheet must never see (see NumberFormats).
        if (open.parts.getOrNull(open.part)?.locked == true) return refused(open.part)
        open.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var taken = false
            val steps = whole {
                val scratch = sheet.corner() ?: return@whole
                taken = try {
                    formats.apply(money, sheet.selection.address, scratch.address)
                } catch (e: OfficeException) {
                    Log.w("FolioEdit", "no money format", e)
                    false
                }
            }
            if (steps > 0) edited()
            if (!taken) state.say(host.context.getString(R.string.sheet_format_failed))
            sheet.reload()
        }
    }

    override fun stepped() {
        bar?.refresh()
    }

    override fun onEvent(event: OfficeEvent) {
        sheet.on(event)
        val bar = bar ?: return
        when (event) {
            is OfficeEvent.Formula -> bar.onFormula(event.text)
            is OfficeEvent.Shown -> bar.onShown(event.text)
            is OfficeEvent.Parts -> bar.onPart(event.current)
            else -> Unit
        }
    }

    override fun onPartChanged(index: Int) {
        // It asked about cells of the sheet that was on the screen.
        ui.merge = null
        ui.context = false
        ui.fill = false
        ui.fillTo = null
        ui.menu = null
        sheet.turned()
        bar?.onPart(index)
        bar?.refresh()
    }

    /** Input is over: back to the sheet of the formula, where Excel would be. */
    private fun ended(part: Int, cell: String) {
        val open = canvas ?: return
        if (open.part == part) {
            sheet.repeat()
            return
        }
        // Before whatever action ended the input, not into it.
        open.scope.launch {
            queued {
                open.showPart(part)
                if (cell.isNotEmpty()) sheet.goto(cell)
            }
        }
    }

    override fun commit() {
        bar?.accept()
    }

    // Selecting and input

    fun startTyping(text: String? = null, typed: Boolean = false) {
        ui.context = false
        ui.fill = false
        ui.format = false
        // Input is the next change: «Отменить» of an earlier one must not stand over it.
        if (state.message?.undo == true) state.message = null
        bar?.start(text, typed)
    }

    /** A touch of [block] while a formula is typed: true when its address went into the formula. */
    fun pick(block: Block): Boolean {
        val open = canvas ?: return false
        val bar = bar ?: return false
        return bar.tapCell(block.address, open.parts.getOrNull(open.part)?.name)
    }

    fun selectColumn(column: Int) {
        bar?.accept()
        ui.context = false
        ui.fill = false
        sheet.select(Block(column, 0, column, Cells.LAST_ROW))
        ui.menu = SheetMenu.COLUMN
    }

    fun selectRow(row: Int) {
        bar?.accept()
        ui.context = false
        ui.fill = false
        sheet.select(Block(0, row, Cells.LAST_COLUMN, row))
        ui.menu = SheetMenu.ROW
    }

    fun resizeColumn(column: Int, twips: Float) {
        val open = canvas ?: return
        val hundredths = (twips * 2540f / 1440f).roundToInt().coerceIn(1, 0xFFFF)
        carryOut(open.part) { canvas ->
            val args = mapOf(
                "ColumnWidth" to UnoArg("unsigned short", hundredths.toString()),
                "Column" to UnoArg.number(column + 1L),
            )
            canvas.run(Uno("ColumnWidth", args))
            sheet.reload()
            ""
        }
    }

    fun fill(source: Block, to: Block) {
        val open = canvas ?: return
        ui.fill = false
        carryOut(open.part) { canvas ->
            sheet.goto(source.address)
            canvas.run(Uno("AutoFill", mapOf("EndCell" to UnoArg.text(Cells.name(to.right, to.bottom)))))
            sheet.select(to)
            val added = (to.right - to.left + 1L) * (to.bottom - to.top + 1) -
                (source.right - source.left + 1L) * (source.bottom - source.top + 1)
            host.context.getString(R.string.sheet_filled, added)
        }
    }

    // The shell

    override fun back(): Boolean = when {
        ui.merge != null -> {
            ui.merge = null
            true
        }
        ui.menu != null -> {
            ui.menu = null
            ui.renaming = false
            true
        }
        ui.context -> {
            ui.context = false
            true
        }
        ui.format -> {
            ui.format = false
            true
        }
        ui.fill -> {
            ui.fill = false
            true
        }
        bar?.back() == true -> true
        else -> super.back()
    }

    override fun menu(): List<EditMenuItem> = listOf(
        EditMenuItem(Icons.Filter, R.string.sheet_sort_menu) {
            bar?.accept()
            ui.context = false
            ui.menu = SheetMenu.SORT
        },
    )

    override fun gestures(canvas: OfficeCanvasState): OfficeGestures = SheetTouch(this)

    override fun DrawScope.drawOver(canvas: OfficeCanvasState) {
        with(layer) { draw(canvas, bar, heads) }
    }

    @Composable
    override fun Surface(
        canvas: OfficeCanvasState, room: PaddingValues, night: Boolean, touches: OfficeGestures, modifier: Modifier,
    ) {
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val sheet = sheet
        // By the rows the sheet has in use, so that the head does not widen while it scrolls.
        sheet.measured
        val used = sheet.geometry?.rows?.indexOfSize(canvas.size.height.toLong()) ?: 0
        heads = layer.sizes(used + 1)
        layer.night = night
        layer.ground = Folio.docBg
        layer.fillIcon = rememberVectorPainter(Icons.FillDown)
        val padded = with(density) {
            PaddingValues(
                start = room.calculateStartPadding(direction) + heads.row.toDp(),
                top = room.calculateTopPadding() + heads.column.toDp(),
                end = room.calculateEndPadding(direction) + if (ui.sidePanel) SIDE_WIDTH + 8.dp else 0.dp,
                bottom = room.calculateBottomPadding(),
            )
        }
        // Wider row heads must not cover the first column of a sheet that stands at its start.
        val headsWere = remember(canvas) { floatArrayOf(0f) }
        LaunchedEffect(canvas, heads.row) {
            val grown = heads.row - headsWere[0]
            if (headsWere[0] > 0 && grown > 0 && canvas.offset.x <= -(canvas.roomLeft - grown) + 1f) {
                canvas.drag(Offset(grown, 0f))
            }
            headsWere[0] = heads.row
        }
        // The cell that is typed in or formatted stays on the screen when the keyboard or a panel comes over it.
        val bar = bar
        LaunchedEffect(canvas, bar?.editing, ui.format, padded.calculateBottomPadding(), ui.sidePanel) {
            // A finger may have scrolled elsewhere: only input and formatting bring the cell back.
            if (bar == null || !bar.editing && !ui.format) return@LaunchedEffect
            val area = sheet.area(sheet.cursor) ?: return@LaunchedEffect
            val frozen = sheet.frozen()
            with(density) {
                val column = sheet.cursor.left
                val row = sheet.cursor.top
                canvas.reveal(
                    area,
                    PaddingValues(
                        start = padded.calculateStartPadding(direction) + if (column < sheet.keptColumns()) 0.dp else frozen.x.toDp(),
                        top = padded.calculateTopPadding() + if (row < sheet.keptRows()) 0.dp else frozen.y.toDp(),
                        end = padded.calculateEndPadding(direction),
                        bottom = padded.calculateBottomPadding(),
                    ),
                )
            }
        }
        // Frozen rows and columns are painted wherever the screen is.
        LaunchedEffect(canvas) {
            snapshotFlow {
                sheet.measured
                canvas.zoom
                val grid = sheet.measure()
                val columns = sheet.keptColumns()
                val rows = sheet.keptRows()
                val wide = if (grid == null || columns == 0) 0 else grid.columns.begin(columns).toInt()
                val high = if (grid == null || rows == 0) 0 else grid.rows.begin(rows).toInt()
                wide to high
            }.collectLatest { (wide, high) ->
                canvas.view.keptWidth = wide
                canvas.view.keptHeight = high
                canvas.tiles.update(canvas.view)
            }
        }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { this@SheetEditor.bar?.accept() }
        Box(
            Modifier.fillMaxSize().onPreviewKeyEvent { hardwareKey(canvas, it) }.pointerInput(ui) {
                awaitPointerEventScope {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: continue
                        if (change.changedToDownIgnoreConsumed()) ui.down = change.position
                    }
                }
            },
        ) {
            OfficeCanvas(canvas, padded, night, touches, modifier) { drawOver(canvas) }
            SelectionMenu(canvas)
        }
    }

    /** A real keyboard: a letter on a selected cell replaces it, as in Excel. */
    private fun hardwareKey(canvas: OfficeCanvasState, event: KeyEvent): Boolean {
        val bar = bar ?: return false
        // Taken and dropped, under the veil that says the workbook is busy.
        if (state.busy > 0) return true
        if (bar.editing || event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isMetaPressed) return false
        val arrow = when (event.key) {
            Key.DirectionUp -> OfficeKey.UP
            Key.DirectionDown -> OfficeKey.DOWN
            Key.DirectionLeft -> OfficeKey.LEFT
            Key.DirectionRight -> OfficeKey.RIGHT
            else -> null
        }
        if (arrow != null) {
            canvas.key(arrow)
            return true
        }
        if (event.key == Key.Delete || event.key == Key.Backspace) {
            bar.clear()
            return true
        }
        if (event.key == Key.Enter || event.key == Key.NumPadEnter || event.key == Key.F2) {
            startTyping()
            return true
        }
        val code = event.utf16CodePoint
        if (code == 0 || Character.isISOControl(code)) return false
        startTyping(String(Character.toChars(code)), typed = true)
        return true
    }

    /** «Вырезать · Копировать · Вставить · Заполнить · Ещё» over the selection. */
    @Composable
    private fun SelectionMenu(canvas: OfficeCanvasState) {
        if (!ui.context || ui.format || ui.menu != null || bar?.editing == true) return
        if (canvas.held || canvas.speed != 0f || canvas.target != null) return
        val context = host.context
        val clipboard = remember(canvas) { OfficeClipboard(context, canvas) }
        val selected = sheet.selection
        val grid = sheet.measure() ?: return
        canvas.offset
        val area = Rect(
            sheet.screenX(selected.left), sheet.screenY(selected.top),
            sheet.screenX(selected.right) + ((grid.columns.end(selected.right) - grid.columns.begin(selected.right)) * canvas.zoom).toFloat(),
            sheet.screenY(selected.bottom) + ((grid.rows.end(selected.bottom) - grid.rows.begin(selected.bottom)) * canvas.zoom).toFloat(),
        )
        fun run(action: suspend () -> Unit) {
            ui.context = false
            canvas.scope.launch { action() }
        }
        // Pasting may take several steps, and on a protected sheet none.
        fun change(action: suspend () -> Unit) {
            ui.context = false
            carryOut(canvas.part) {
                action()
                ""
            }
        }
        val copied = stringResource(R.string.sheet_copied)
        val actions = listOf(
            ContextAction(stringResource(R.string.office_cut)) { change { clipboard.cut() } },
            ContextAction(stringResource(R.string.office_copy)) { run { if (clipboard.copy()) state.say(copied) } },
            ContextAction(stringResource(R.string.office_paste)) { change { clipboard.paste() } },
            ContextAction(stringResource(R.string.sheet_tool_fill)) {
                ui.context = false
                ui.fill = true
            },
            ContextAction(stringResource(R.string.sheet_more)) {
                ui.context = false
                ui.menu = SheetMenu.CELLS
            },
        )
        ContextMenuBar(actions, Modifier.overSelection(area, canvas.roomTop))
    }

    @Composable
    override fun Tools() {
        if (canvas == null) return
        SheetTools(this)
    }
}
