package app.folio.edit.sheet

import android.content.Context
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import app.folio.exact.edit.OfficeCellContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where the formula bar meets the open workbook, [SessionCells] over the engine. [part] is the sheet, from 0, and
 * [address] a cell («B2»). The calls take effect in their order, and before whatever is asked of the workbook after them.
 */
interface SheetCells {
    /** Puts [content], in the engine's syntax, into the cell as one step of undo. An empty one clears it. */
    fun enter(part: Int, address: String, content: String)

    /** The keypad's «Ввод» goes on to the cell under [address]. Comes after [enter]. */
    fun moveDown(part: Int, address: String)

    /** Clears the contents of a cell or a range («B2:B9»). */
    fun clear(part: Int, address: String)

    /** [answer] gets the current cell as it is after all that was asked before; null when the workbook is silent. */
    fun read(answer: (OfficeCellContent?) -> Unit)
}

/** The state of the formula bar and of the input in it. Used from the main thread. */
@Stable
class FormulaBar(val formulas: Formulas, private val cells: SheetCells) {
    /** The selected cell or range, «B2», «B2:B9». Empty: nothing to show. */
    var address by mutableStateOf("")
        private set

    /** «Сумма 12 · Среднее 4» of a selected range, lines split by the caller. */
    var summary by mutableStateOf<String?>(null)

    /** The input, in the user's syntax. */
    val input = TextFieldState()

    var editing by mutableStateOf(false)
        private set

    /** The sheet on screen, from 0. The grid sets it with [onPart] when it turns the sheet itself. */
    var part by mutableIntStateOf(0)
        private set

    /** Our keypad; else the system keyboard. */
    var numberPad by mutableStateOf(true)

    private var content by mutableStateOf("")
    private var shown by mutableStateOf<String?>(null)

    /** The cell the input goes to, its sheet, and what was in the field when it began. */
    private var target by mutableStateOf("")
    private var targetPart by mutableIntStateOf(0)
    private var original by mutableStateOf("")

    /** The address the last tap put into the formula, and where. */
    private var picked: Pair<Int, String>? = null

    /**
     * [content] is the cell's only while [confirmed] has caught up with [doubts]: every move to another cell and every
     * change makes it doubtful, until the workbook has said what the cell holds.
     */
    private var doubts = 0
    private var confirmed = 0
    private var asking = false

    /**
     * Input into [cell] that waits for that answer, with what is to stand in the field; [typed] came from the keys. It
     * begins only if that answer is about the same cell.
     */
    private class Waiting(val cell: String, val text: String?, val typed: Boolean)

    private var waiting: Waiting? = null

    /** The workbook's cursor is on [address] while the bar shows another cell: the grid should follow it. */
    var onElsewhere: (address: String) -> Unit = {}

    /** Input into an array formula was asked for: it would be turned into text. */
    var onArray: () -> Unit = {}

    // What the engine says, taken also while the user types: it does not say the same formula twice

    fun onCell(address: String) {
        if (address == this.address) return
        this.address = address
        shown = null
        refresh()
    }

    /** The input line of the cursor cell, a range's too. */
    fun onFormula(text: String) {
        content = text
        refresh()
    }

    /** What the cell holds may not be what the bar shows any more. */
    fun refresh() {
        doubts++
        ask()
    }

    private fun ask() {
        // While the user types, the field is what counts: asked again when the input ends.
        if (asking || editing || address.isEmpty()) return
        asking = true
        val at = doubts
        cells.read { cell ->
            asking = false
            if (at != doubts) ask() else if (cell != null) told(cell, at)
        }
    }

    private fun told(cell: OfficeCellContent, at: Int) {
        // Another sheet is on its way.
        if (cell.part != part) return
        // Empty: the workbook has named no cell yet, and there is nothing to wait for.
        if (cell.address.isNotEmpty()) {
            // By the first cell: a merged cell is named as its range by the engine and as one cell by the bar.
            if (cell.address.substringBefore(':') != address.substringBefore(':')) {
                onElsewhere(cell.address)
                return
            }
            content = cell.formula
        }
        confirmed = at
        waiting?.let {
            waiting = null
            if (it.cell == address.substringBefore(':')) start(it.text, it.typed)
        }
    }

    /** What the cursor cell displays: an error is recognized by it. */
    fun onShown(text: String) {
        shown = text
    }

    fun onPart(part: Int) {
        if (part == this.part) return
        this.part = part
        shown = null
        waiting = null
        refresh()
    }

    /** The sheet of the formula being typed: its references without a sheet's name are on it. */
    val formulaPart: Int get() = if (editing) targetPart else part

    private val range get() = ':' in address

    /** The cell whose address stands at the left. */
    val label get() = if (editing) target else address

    /** What stands in the bar while nothing is typed. */
    val display: String
        get() = when {
            range -> ""
            formulas.isFormula(content) -> formulas.toUser(content)
            else -> shown ?: content
        }

    val error: FormulaError?
        get() = if (!editing && !range && formulas.isFormula(content)) shown?.let(FormulaError::of) else null

    /** The references of the typed formula, for the grid to colour: the i-th has `EditTokens.ranges[i % 4]`. */
    val ranges: List<FormulaRef> by derivedStateOf { if (editing) formulas.ranges(input.text) else emptyList() }

    /** Suggestions are offered only where taking one loses nothing typed. */
    val offers: Boolean get() = input.text.isBlank() || formulas.isFormula(input.text) || input.text.toString() == original

    /**
     * Begins input into the cell (of a range, into its cursor cell). [text] replaces what is there, «=SUM(B2:B5)» of the
     * «Сумма» button for one; [typed], keys of a real keyboard. Right after a move the input begins when the workbook
     * has said what the cell holds, never with what the cell before held.
     */
    fun start(text: String? = null, typed: Boolean = false) {
        if (address.isEmpty()) return
        if (!editing) {
            if (confirmed != doubts) {
                val cell = address.substringBefore(':')
                val before = waiting?.takeIf { it.typed && it.cell == cell }?.text.orEmpty()
                // Enter or F2 behind a letter that still waits must not throw the letter away.
                if (text != null || before.isEmpty()) {
                    waiting = Waiting(cell, if (typed) before + text.orEmpty() else text, typed)
                }
                ask()
                return
            }
            // Sent back with or without its braces it would be another thing.
            if (content.startsWith("{=")) {
                onArray()
                return
            }
            target = address.substringBefore(':')
            targetPart = part
            original = formulas.toUser(content)
        }
        val now = text?.let(formulas::toUser) ?: original
        put(Typed(now, now.length))
        picked = null
        numberPad = now.firstOrNull()?.isLetter() != true
        editing = true
    }

    /** Told the sheet and the cell of the input when it ends: the grid goes back to them, as Excel does. */
    var onEnded: (sheet: Int, cell: String) -> Unit = { _, _ -> }

    fun cancel() {
        waiting = null
        if (!editing) return
        editing = false
        picked = null
        refresh()
        onEnded(targetPart, target)
    }

    /** Ends input. The cell is written only if the text changed. */
    fun accept(down: Boolean = false) {
        waiting = null
        if (!editing) return
        val text = input.text.toString()
        val cell = target
        val sheet = targetPart
        editing = false
        picked = null
        if (text != original) {
            val done = formulas.finish(text)
            cells.enter(sheet, cell, done)
            // The workbook is back on the formula's sheet and cell
            part = sheet
            address = cell
            content = done
            shown = null
        }
        if (down) {
            cells.moveDown(sheet, cell)
            part = sheet
        }
        // What the workbook took need not be what was typed, and a protected sheet takes nothing.
        refresh()
        onEnded(sheet, if (down) "" else cell)
    }

    /** «Очистить»: the selected cell or all of the range. */
    fun clear() {
        if (address.isEmpty()) return
        cancel()
        cells.clear(part, address)
        content = ""
        shown = null
        refresh()
    }

    /** Back: drops the input. False: there is none. */
    fun back(): Boolean = editing.also { if (it) cancel() }

    /**
     * A cell or a range («B2», «A1:B3») was touched in the grid, or the drag over it went on; [sheet] is the name of the
     * sheet on screen. True: the address is in the formula now. False: the grid should [accept] and select it.
     */
    fun tapCell(cellsTouched: String, sheet: String? = null): Boolean {
        if (!editing) return false
        val other = part != targetPart
        if (other && sheet == null) return false
        val reference = formulas.address(cellsTouched, sheet.takeIf { other })
        val text = input.text.toString()
        val cursor = input.selection.max
        // Still standing where the last tap put it
        val again = picked?.takeIf { (at, what) -> cursor == at + what.length && text.startsWith(what, at) }?.first ?: -1
        val (typed, at) = formulas.pick(text, cursor, reference, again) ?: return false
        put(typed)
        picked = at to reference
        return true
    }

    fun insert(function: SheetFunction) {
        put(formulas.insert(input.text.toString(), input.selection.max, function))
        numberPad = true
    }

    /** A key of the keypad. */
    fun type(sign: String) = input.edit {
        val from = selection.min
        replace(from, selection.max, sign)
        selection = TextRange(from + sign.length)
    }

    fun erase() = input.edit {
        val to = selection.max
        val from = when {
            !selection.collapsed -> selection.min
            to == 0 -> 0
            else -> Character.offsetByCodePoints(asCharSequence(), to, -1)
        }
        delete(from, to)
    }

    private fun put(typed: Typed) = input.edit {
        replace(0, length, typed.text)
        selection = TextRange(typed.cursor)
    }
}

/** Reads the table of function names; once per opened workbook. */
suspend fun loadFormulas(context: Context): Formulas = withContext(Dispatchers.IO) {
    context.assets.open("edit/functions-ru.tsv").bufferedReader().use { Formulas.parse(it.readText()) }
}
