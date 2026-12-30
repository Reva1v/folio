package app.folio.edit.sheet

/**
 * Formulas as the user types them (Russian names) and as the engine takes them (English names). Both sides use the same
 * punctuation: the engine is loaded with ru-RU, so arguments are split by «;» and a comma is the decimal one. Only
 * names of functions and error values change; strings, sheet names, brackets of table references and everything else
 * stay exactly as they were.
 *
 * Plain Kotlin, no Android: the table of names comes in as text.
 */

/** A function of `assets/edit/functions-ru.tsv`. [args] is «число1; число2; …», [about] says what it does. */
class SheetFunction(val english: String, val russian: String, val args: String, val about: String)

/** A reference in a formula: where it stands in the text and which cells it means, counting from 1. */
class FormulaRef(val start: Int, val end: Int, val text: String, val sheet: String?, val columns: IntRange, val rows: IntRange)

/** The function the cursor stands in, and the number of its argument there, from 0. */
class FormulaHint(val function: SheetFunction, val argument: Int)

/** A new content of the formula bar and the place of the cursor in it. */
class Typed(val text: String, val cursor: Int)

/** An error value of a cell, to be explained in words. */
enum class FormulaError {
    DIVISION, NAME, REFERENCE, VALUE, NOT_AVAILABLE, NUMBER, NULL, CIRCULAR, NO_CONVERGENCE, BRACKETS, CHARACTER, ARGUMENT,
    OPERATOR, UNFINISHED, OTHER;

    companion object {
        private val names = mapOf(
            "#DIV/0!" to DIVISION, "#ДЕЛ/0!" to DIVISION,
            "#NAME?" to NAME, "#ИМЯ?" to NAME, "#NAME!" to NAME, "#ИМЯ!" to NAME,
            "#REF!" to REFERENCE, "#ССЫЛ!" to REFERENCE, "#ССЫЛКА!" to REFERENCE,
            "#VALUE!" to VALUE, "#ЗНАЧ!" to VALUE,
            "#N/A" to NOT_AVAILABLE, "#Н/Д" to NOT_AVAILABLE,
            "#NUM!" to NUMBER, "#ЧИСЛО!" to NUMBER,
            "#NULL!" to NULL, "#ПУСТО!" to NULL,
        )

        /** LibreOffice's numbered errors, «Err:502». */
        private val numbers = mapOf(
            501 to CHARACTER, 502 to ARGUMENT, 503 to NUMBER, 504 to ARGUMENT, 508 to BRACKETS, 509 to OPERATOR,
            510 to UNFINISHED, 511 to UNFINISHED, 519 to VALUE, 522 to CIRCULAR, 523 to NO_CONVERGENCE, 524 to REFERENCE,
            525 to NAME, 532 to DIVISION,
        )
        private val numbered = Regex("(?:Err|Ошибка):(\\d{3})")

        /** [shown] is what the cell displays. Null: it is not an error. */
        fun of(shown: String): FormulaError? {
            val text = shown.trim()
            names[text.uppercase()]?.let { return it }
            val number = numbered.matchEntire(text)?.groupValues?.get(1)?.toInt() ?: return null
            return numbers[number] ?: OTHER
        }
    }
}

class Formulas(private val functions: List<SheetFunction>, errors: List<Pair<String, String>>) {
    private val byEnglish = functions.associateBy { key(it.english) }
    private val byRussian = functions.associateBy { key(it.russian) }
    private val errorsToUser = errors.toMap()
    private val errorsToEngine = errors.associate { (english, russian) -> russian to english } +
        // Excel's spellings, which LibreOffice's translation does not use
        mapOf("#ССЫЛКА!" to "#REF!", "#ПУСТО!" to "#NULL!")
    private val errorNames = (errorsToUser.keys + errorsToEngine.keys).sortedByDescending { it.length }
    private val common = listOf("SUM", "AVERAGE", "IF", "MAX", "MIN", "COUNT", "ROUND").mapNotNull { byEnglish[it] }

    fun isFormula(text: CharSequence): Boolean = text.startsWith("=") || text.startsWith("{=")

    /** The engine's text of a cell as the user sees it. */
    fun toUser(text: String): String = translate(text, toEngine = false)

    /** The user's text as the engine takes it. */
    fun toEngine(text: String): String = translate(text, toEngine = true)

    /** What goes into the cell on «Принять»: a formula gets its missing quote and brackets and the engine's names. */
    fun finish(text: String): String {
        if (!isFormula(text)) return text
        val open = scan(text).lastOrNull()?.takeIf { it.kind == Kind.STRING && !it.closed }
        var done = if (open != null) "$text\"" else text.trimEnd()
        val tokens = scan(done)
        val missing = tokens.count { it.isMark(done, '(') } - tokens.count { it.isMark(done, ')') }
        if (missing > 0) done += ")".repeat(missing)
        return toEngine(done)
    }

    private fun translate(text: String, toEngine: Boolean): String {
        if (!isFormula(text)) return text
        val tokens = scan(text)
        return buildString {
            tokens.forEachIndexed { i, token ->
                val part = text.substring(token.start, token.end)
                append(
                    when (token.kind) {
                        Kind.WORD -> word(text, tokens, i, part, toEngine)
                        Kind.ERROR -> (if (toEngine) errorsToEngine else errorsToUser)[part.uppercase()] ?: part
                        // The signs of a printed formula, should one be pasted
                        Kind.MARK -> if (!toEngine) part else when (part) {
                            "÷" -> "/"
                            "×" -> "*"
                            "−" -> "-"
                            else -> part
                        }
                        else -> part
                    },
                )
            }
        }
    }

    private fun word(text: String, tokens: List<Token>, i: Int, part: String, toEngine: Boolean): String {
        val from = if (toEngine) byRussian else byEnglish
        fun other(function: SheetFunction) = if (toEngine) function.english else function.russian
        val next = tokens.next(i)
        if (next != null && next.isMark(text, '(')) return from[key(part)]?.let(::other) ?: part
        // A sheet may be called «Истина»
        if (next != null && next.isMark(text, '!')) return part
        // TRUE and FALSE may stand without brackets; other names without them are ranges the user has named
        val function = from[key(part)] ?: return part
        return if (function.english == "TRUE" || function.english == "FALSE") other(function) else part
    }

    /** The references of a formula in the order they stand, for colouring. */
    fun ranges(text: CharSequence): List<FormulaRef> {
        if (!isFormula(text)) return emptyList()
        val source = text.toString()
        val tokens = scan(source)
        val found = mutableListOf<FormulaRef>()
        var i = 0
        while (i < tokens.size) {
            val first = endpoint(source, tokens, i)
            if (first == null) {
                i++
                continue
            }
            var last: Endpoint = first
            val colon = tokens.getOrNull(first.next)
            if (colon != null && colon.isMark(source, ':')) {
                val second = endpoint(source, tokens, first.next + 1)
                // Both ends cells, both whole columns or both whole rows
                if (second != null && (second.column == null) == (first.column == null) && (second.row == null) == (first.row == null)) {
                    last = second
                }
            }
            // A column or a row alone is a word or a number
            if (last !== first || (first.column != null && first.row != null)) {
                val start = tokens[i].start
                val end = tokens[last.next - 1].end
                found += FormulaRef(
                    start, end, source.substring(start, end), first.sheet,
                    span(first.column, last.column, MAX_COLUMN), span(first.row, last.row, MAX_ROW),
                )
            }
            i = last.next
        }
        return found
    }

    private fun span(a: Int?, b: Int?, whole: Int): IntRange = if (a == null || b == null) 1..whole else minOf(a, b)..maxOf(a, b)

    /** One end of a reference starting at token [i]: «B2», «$Лист1.B2», «'Лист 1'!B2», «B», «2». */
    private fun endpoint(text: String, tokens: List<Token>, i: Int): Endpoint? {
        val token = tokens.getOrNull(i) ?: return null
        var at = i
        var sheet: String? = null
        val separator = tokens.getOrNull(i + 1)
        if ((token.kind == Kind.WORD || token.kind == Kind.SHEET) && separator != null && separator.isMark(text, '!')) {
            sheet = unquoted(text.substring(token.start, token.end))
            at = i + 2
        } else if (token.kind == Kind.SHEET) {
            sheet = unquoted(text.substring(token.start, token.end))
            at = i + 1
            if (tokens.getOrNull(at)?.let { text[it.start] } != '.') return null
        }
        val cell = tokens.getOrNull(at) ?: return null
        if (cell.kind != Kind.WORD && cell.kind != Kind.NUMBER) return null
        if (tokens.next(at)?.isMark(text, '(') == true) return null
        var part = text.substring(cell.start, cell.end)
        val dot = part.lastIndexOf('.')
        if (dot >= 0) {
            if (dot > 0) sheet = part.substring(0, dot).removePrefix("$")
            part = part.substring(dot + 1)
        }
        val match = CELL.matchEntire(part) ?: return null
        val letters = match.groupValues[1]
        val digits = match.groupValues[2]
        if (letters.isEmpty() && digits.isEmpty()) return null
        val column = if (letters.isEmpty()) null else letters.uppercase().fold(0) { n, c -> n * 26 + (c - 'A' + 1) }
        val row = if (digits.isEmpty()) null else digits.toInt()
        if (column != null && column > MAX_COLUMN || row != null && row !in 1..MAX_ROW) return null
        return Endpoint(sheet, column, row, at + 1)
    }

    private fun unquoted(sheet: String): String {
        val name = sheet.removePrefix("$")
        return if (name.startsWith('\'')) name.removeSurrounding("'").replace("''", "'") else name
    }

    /** The function around the cursor and the argument there, for the line over the bar. */
    fun hint(text: String, cursor: Int): FormulaHint? {
        if (!isFormula(text)) return null
        class Frame(val function: SheetFunction?, var argument: Int)
        val tokens = scan(text)
        val open = mutableListOf<Frame>()
        for ((i, token) in tokens.withIndex()) {
            if (token.start >= cursor) break
            if (token.kind != Kind.MARK) continue
            when (text[token.start]) {
                '(' -> {
                    val name = tokens.previous(i)?.takeIf { it.kind == Kind.WORD }?.let { key(text.substring(it.start, it.end)) }
                    open += Frame(name?.let { byRussian[it] ?: byEnglish[it] }, 0)
                }
                // The separators inside an array are not the function's
                '{' -> open += Frame(null, 0)
                ')', '}' -> open.removeLastOrNull()
                ';' -> open.lastOrNull()?.let { it.argument++ }
            }
        }
        val frame = open.lastOrNull { it.function != null } ?: return null
        return FormulaHint(frame.function!!, frame.argument)
    }

    /** The name being typed just before the cursor, as its start and its letters. */
    private fun typedName(text: String, cursor: Int): Pair<Int, String>? {
        if (!isFormula(text)) return null
        val tokens = scan(text)
        val i = tokens.indexOfFirst { it.start < cursor && cursor <= it.end }
        val token = tokens.getOrNull(i)?.takeIf { it.kind == Kind.WORD } ?: return null
        val part = text.substring(token.start, cursor)
        // «A1» is a cell and «Лист1.» a sheet, not the beginning of a function
        if (!part.first().isLetter() || !part.all { it.isLetter() || it == '.' || it == '_' } || part.endsWith('.')) return null
        if (tokens.previous(i)?.isMark(text, '!') == true) return null
        return token.start to part
    }

    /** Functions to offer over the keyboard: those that begin with what is typed, else the usual ones. */
    fun suggest(text: String, cursor: Int, limit: Int = 12): List<SheetFunction> {
        val typed = typedName(text, cursor) ?: return common
        val start = key(typed.second)
        fun fits(function: SheetFunction) = key(function.russian).startsWith(start) || key(function.english).startsWith(start)
        val usual = common.filter(::fits)
        return (usual + functions.filter { fits(it) && it !in usual }.sortedBy { it.russian }).take(limit)
    }

    /**
     * A tap on a suggestion: the typed beginning turns into «СУММ(». A [text] that is not a formula is replaced, the
     * caller offers this only where that loses nothing.
     */
    fun insert(text: String, cursor: Int, function: SheetFunction): Typed {
        val name = function.russian
        if (!isFormula(text)) return Typed("=$name(", name.length + 2)
        val at = cursor.coerceIn(1, text.length)
        val start = typedName(text, at)?.first ?: at
        val rest = text.substring(at)
        val call = if (rest.startsWith("(")) name else "$name("
        return Typed(text.substring(0, start) + call + rest, start + name.length + 1)
    }

    /**
     * A cell or a range was chosen in the sheet while a formula is typed. After a sign or a bracket its address is put
     * in, after another address it takes that one's place: [picked] is where the address put in by the last tap starts,
     * or -1. Null: an address cannot stand here, so the tap means «take the formula and go there».
     */
    fun pick(text: String, cursor: Int, address: String, picked: Int = -1): Pair<Typed, Int>? {
        if (!isFormula(text)) return null
        val at = cursor.coerceIn(1, text.length)
        val inside = scan(text).any {
            (it.kind == Kind.STRING || it.kind == Kind.SHEET || it.kind == Kind.BRACKET) &&
                it.start < at && (at < it.end || at == it.end && !it.closed)
        }
        if (inside) return null
        val before = text.substring(0, at)
        val start = when {
            picked in 1 until at -> picked
            before.trimEnd().last() in BEFORE_ADDRESS -> at
            else -> {
                val last = ranges(before).lastOrNull { it.end == at } ?: return null
                last.start + last.text.lastIndexOf(':') + 1
            }
        }
        return Typed(text.substring(0, start) + address + text.substring(at), start + address.length) to start
    }

    private enum class Kind { WORD, NUMBER, STRING, SHEET, BRACKET, ERROR, SPACE, MARK }

    private class Token(val kind: Kind, val start: Int, val end: Int, val closed: Boolean = true) {
        fun isMark(text: String, mark: Char) = kind == Kind.MARK && text[start] == mark
    }

    private class Endpoint(val sheet: String?, val column: Int?, val row: Int?, val next: Int)

    private fun List<Token>.next(i: Int): Token? {
        var at = i + 1
        while (getOrNull(at)?.kind == Kind.SPACE) at++
        return getOrNull(at)
    }

    private fun List<Token>.previous(i: Int): Token? {
        var at = i - 1
        while (getOrNull(at)?.kind == Kind.SPACE) at--
        return getOrNull(at)
    }

    /** Cuts the whole of [text] into tokens, an unfinished formula too. */
    private fun scan(text: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val length = text.length
        var i = 0
        fun add(kind: Kind, end: Int, closed: Boolean = true) {
            tokens += Token(kind, i, end, closed)
            i = end
        }
        fun isWord(c: Char) = c.isLetterOrDigit() || c == '_' || c == '.' || c == '$'
        /** The end of a quoted part that opens at [from]; a doubled quote stands for itself. */
        fun quoted(from: Int, kind: Kind) {
            val quote = text[from]
            var at = from + 1
            while (at < length) {
                if (text[at] != quote) {
                    at++
                } else if (text.getOrNull(at + 1) == quote) {
                    at += 2
                } else {
                    return add(kind, at + 1)
                }
            }
            add(kind, length, closed = false)
        }
        while (i < length) {
            val c = text[i]
            val next = text.getOrNull(i + 1)
            when {
                c == '"' -> quoted(i, Kind.STRING)
                c == '\'' -> quoted(i, Kind.SHEET)
                c == '$' && next == '\'' -> quoted(i + 1, Kind.SHEET)
                c == '[' -> {
                    var at = i
                    var depth = 0
                    while (at < length) {
                        if (text[at] == '[') depth++ else if (text[at] == ']') depth--
                        at++
                        if (depth == 0) break
                    }
                    add(Kind.BRACKET, at, closed = depth == 0)
                }
                c == '#' -> {
                    val error = errorNames.firstOrNull { text.startsWith(it, i, ignoreCase = true) }
                    if (error != null) add(Kind.ERROR, i + error.length) else add(Kind.MARK, i + 1)
                }
                c.isDigit() -> {
                    var at = i
                    while (at < length && text[at].isDigit()) at++
                    if (at + 1 < length && text[at] == ',' && text[at + 1].isDigit()) {
                        at++
                        while (at < length && text[at].isDigit()) at++
                    }
                    val sign = if (text.getOrNull(at + 1).let { it == '+' || it == '-' }) 2 else 1
                    if (text.getOrNull(at).let { it == 'e' || it == 'E' } && text.getOrNull(at + sign)?.isDigit() == true) {
                        at += sign
                        while (at < length && text[at].isDigit()) at++
                    }
                    add(Kind.NUMBER, at)
                }
                c.isLetter() || c == '_' || c == '$' || c == '.' && next != null && (next.isLetter() || next == '$') -> {
                    var at = i + 1
                    while (at < length && isWord(text[at])) at++
                    add(Kind.WORD, at)
                }
                c.isWhitespace() -> {
                    var at = i + 1
                    while (at < length && text[at].isWhitespace()) at++
                    add(Kind.SPACE, at)
                }
                else -> add(Kind.MARK, i + 1)
            }
        }
        return tokens
    }

    companion object {
        const val MAX_COLUMN = 16_384
        const val MAX_ROW = 1_048_576
        private val CELL = Regex("\\$?([A-Za-z]{0,3})\\$?([0-9]{0,7})")
        private const val BEFORE_ADDRESS = "=+-*/^&(;:<>{|~!.÷×−"

        /** Names are matched whatever their case, and «СЧЕТ» is «СЧЁТ». */
        private fun key(name: String) = name.uppercase().replace('Ё', 'Е')

        /** [table] is `assets/edit/functions-ru.tsv`. */
        fun parse(table: String): Formulas {
            val functions = mutableListOf<SheetFunction>()
            val errors = mutableListOf<Pair<String, String>>()
            table.lineSequence().forEach { line ->
                if (line.startsWith("# ")) return@forEach
                val cells = line.split('\t')
                if (cells.size < 4) return@forEach
                if (cells[0].startsWith('#')) {
                    errors += cells[0] to cells[1]
                } else {
                    functions += SheetFunction(cells[0], cells[1], cells[2], cells[3])
                }
            }
            return Formulas(functions, errors)
        }
    }
}
