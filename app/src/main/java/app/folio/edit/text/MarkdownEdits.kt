package app.folio.edit.text

import android.text.Editable
import android.text.Selection
import android.text.TextUtils

/** What the row of symbols and the Enter key do to Markdown. */

internal val LINE_MARK = Regex("^(#{1,6} |[-*] \\[[ xX]] |[-*] |> |\\d+\\. )")

internal fun CharSequence.lineStart(at: Int) = if (at <= 0) 0 else TextUtils.lastIndexOf(this, '\n', at - 1) + 1

internal fun CharSequence.lineEnd(at: Int) = TextUtils.indexOf(this, '\n', at).let { if (it < 0) length else it }

private val Editable.from get() = minOf(Selection.getSelectionStart(this), Selection.getSelectionEnd(this)).coerceAtLeast(0)
private val Editable.to get() = maxOf(Selection.getSelectionStart(this), Selection.getSelectionEnd(this)).coerceAtLeast(0)

/** Puts [left] and [right] around the selection, or takes them away when they are already there. */
internal fun Editable.wrap(left: String, right: String) {
    val from = from
    val to = to
    if (from >= left.length && to + right.length <= length &&
        substring(from - left.length, from) == left && substring(to, to + right.length) == right
    ) {
        delete(to, to + right.length)
        delete(from - left.length, from)
        Selection.setSelection(this, from - left.length, to - left.length)
    } else {
        insert(to, right)
        insert(from, left)
        Selection.setSelection(this, from + left.length, to + left.length)
    }
}

/**
 * Starts every selected line with [mark]; lines that all start with it lose it. «# » steps to «## » first.
 */
internal fun Editable.markLines(mark: String) {
    var from = from
    var to = to
    val starts = mutableListOf(lineStart(from))
    var next = lineEnd(starts[0])
    // A selection that ends at the start of a line does not include that line
    while (next < length && next < to - 1) {
        starts.add(next + 1)
        next = lineEnd(next + 1)
    }
    val marks = starts.map { LINE_MARK.find(substring(it, lineEnd(it)))?.value.orEmpty() }
    val put = when {
        marks.any { it != mark } -> mark
        mark == "# " -> "## "
        else -> ""
    }
    // From the last line, so that the places of the earlier ones stand
    for (i in starts.indices.reversed()) {
        val start = starts[i]
        val end = start + marks[i].length
        fun moved(at: Int) = if (at < start) at else maxOf(start + put.length, at + put.length - marks[i].length)
        replace(start, end, put)
        from = moved(from)
        to = moved(to)
    }
    Selection.setSelection(this, from.coerceIn(0, length), to.coerceIn(0, length))
}

/** Enter in a list item or a quote starts the next one; Enter in an empty one ends the list. */
internal fun Editable.continueList(newLine: Int) {
    val start = lineStart(newLine)
    val line = substring(start, newLine)
    val mark = LINE_MARK.find(line)?.value ?: return
    if (mark.startsWith('#')) return
    if (line.length == mark.length && (newLine + 1 == length || this[newLine + 1] == '\n')) {
        // Only the mark was on the line: it goes, and so does the new line
        delete(start, newLine + 1)
        Selection.setSelection(this, start)
        return
    }
    val number = mark.removeSuffix(". ").toIntOrNull()
    val again = if (number != null) "${number + 1}. " else mark.replace("[x]", "[ ]").replace("[X]", "[ ]")
    insert(newLine + 1, again)
    Selection.setSelection(this, newLine + 1 + again.length)
}
