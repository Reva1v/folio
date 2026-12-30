package app.folio.edit.sheet

import android.content.Context
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.delete
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where the formula bar meets the open workbook. The sheet session (G3, G4 over `OfficeSession` of package C) puts
 * itself behind this and reports the other way through [FormulaBar.show], [FormulaBar.tapCell] and [FormulaBar.accept].
 */
interface SheetCells {
    /**
     * Puts [content], in the engine's syntax, into the cell [address] («B2») as one step of undo: `GoToCell` and
     * `EnterString`. An empty one clears the cell.
     */
    fun enter(address: String, content: String)

    /** The keypad's «Ввод» goes on to the cell under [address]. Comes after [enter]. */
    fun moveDown(address: String)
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

    /** Our keypad; else the system keyboard. */
    var numberPad by mutableStateOf(true)

    private var content by mutableStateOf("")
    private var shown by mutableStateOf<String?>(null)

    /** The cell the input goes to, and what was in the field when it began. */
    private var target by mutableStateOf("")
    private var original by mutableStateOf("")

    /** The address the last tap put into the formula, and where. */
    private var picked: Pair<Int, String>? = null

    /**
     * The selection of the sheet changed, or its cell was computed anew. [content] is the input line of the cursor cell
     * in the engine's syntax (`LOK_CALLBACK_CELL_FORMULA`), [shown] what the cell displays, if known: an error is
     * recognized by it. While the user types nothing here changes: call [tapCell], and if it is refused [accept], before
     * moving.
     */
    fun show(address: String, content: String = "", shown: String? = null) {
        if (editing) return
        this.address = address
        this.content = content
        this.shown = shown
    }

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
     * «Сумма» button for one.
     */
    fun start(text: String? = null) {
        if (address.isEmpty()) return
        if (!editing) {
            target = address.substringBefore(':')
            original = formulas.toUser(content)
        }
        val now = text?.let(formulas::toUser) ?: original
        put(Typed(now, now.length))
        picked = null
        numberPad = now.firstOrNull()?.isLetter() != true
        editing = true
    }

    fun cancel() {
        editing = false
        picked = null
    }

    /** Ends input. The cell is written only if the text changed. */
    fun accept(down: Boolean = false) {
        if (!editing) return
        val text = input.text.toString()
        val cell = target
        editing = false
        picked = null
        if (text != original) {
            val done = formulas.finish(text)
            content = done
            shown = null
            cells.enter(cell, done)
        }
        if (down) cells.moveDown(cell)
    }

    /** Back: drops the input. False: there is none. */
    fun back(): Boolean = editing.also { if (it) cancel() }

    /**
     * A cell or a range («B2», «Лист2.A1:B3») was touched in the sheet, or the drag over it went on. True: its address
     * is in the formula now. False: the sheet should [accept] and select it.
     */
    fun tapCell(reference: String): Boolean {
        if (!editing) return false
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
