package app.folio.edit.text

import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.ui.text.TextRange

/** What the row of symbols and the Enter key do to Markdown. */

internal val LINE_MARK = Regex("^(#{1,6} |[-*] \\[[ xX]] |[-*] |> |\\d+\\. )")

/** Puts [left] and [right] around the selection, or takes them away when they are already there. */
internal fun TextFieldBuffer.wrap(left: String, right: String) {
    val from = selection.min
    val to = selection.max
    val text = asCharSequence()
    if (from >= left.length && to + right.length <= length &&
        text.substring(from - left.length, from) == left && text.substring(to, to + right.length) == right
    ) {
        replace(to, to + right.length, "")
        replace(from - left.length, from, "")
        selection = TextRange(from - left.length, to - left.length)
    } else {
        replace(to, to, right)
        replace(from, from, left)
        selection = TextRange(from + left.length, to + left.length)
    }
}

/**
 * Starts every selected line with [mark]; lines that all start with it lose it. «# » steps to «## » first.
 */
internal fun TextFieldBuffer.markLines(mark: String) {
    val text = asCharSequence().toString()
    val starts = mutableListOf(text.lastIndexOf('\n', selection.min - 1).let { if (selection.min == 0) 0 else it + 1 })
    var next = text.indexOf('\n', starts[0])
    // A selection that ends at the start of a line does not include that line
    while (next in 0 until selection.max - 1) {
        starts.add(next + 1)
        next = text.indexOf('\n', next + 1)
    }
    val marks = starts.map { start ->
        LINE_MARK.find(text.substring(start, text.indexOf('\n', start).let { if (it < 0) text.length else it }))?.value.orEmpty()
    }
    val put = when {
        marks.any { it != mark } -> mark
        mark == "# " -> "## "
        else -> ""
    }
    var from = selection.min
    var to = selection.max
    // From the last line, so that the places of the earlier ones stand
    for (i in starts.indices.reversed()) {
        val start = starts[i]
        val end = start + marks[i].length
        fun moved(at: Int) = if (at < start) at else maxOf(start + put.length, at + put.length - marks[i].length)
        replace(start, end, put)
        from = moved(from)
        to = moved(to)
    }
    selection = TextRange(from, to)
}

/** Enter in a list item or a quote starts the next one; Enter in an empty one ends the list. */
internal fun TextFieldBuffer.continueList(newLine: Int) {
    val text = asCharSequence().toString()
    val start = if (newLine == 0) 0 else text.lastIndexOf('\n', newLine - 1) + 1
    val line = text.substring(start, newLine)
    val mark = LINE_MARK.find(line)?.value ?: return
    if (mark.startsWith('#')) return
    if (line.length == mark.length && (newLine + 1 == text.length || text[newLine + 1] == '\n')) {
        // Only the mark was on the line: it goes, and so does the new line
        replace(start, newLine + 1, "")
        selection = TextRange(start)
        return
    }
    val number = mark.removeSuffix(". ").toIntOrNull()
    val again = if (number != null) "${number + 1}. " else mark.replace("[x]", "[ ]").replace("[X]", "[ ]")
    replace(newLine + 1, newLine + 1, again)
    selection = TextRange(newLine + 1 + again.length)
}
