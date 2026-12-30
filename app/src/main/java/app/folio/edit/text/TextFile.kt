package app.folio.edit.text

import app.folio.viewer.web.TextEncoding
import app.folio.viewer.web.ZipNames
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale

/**
 * A text file as its lines, each with the bytes it was read from. A line that editing did not touch is written back
 * byte for byte, its own line ending included, so a save changes nothing but the edited lines: also in a file with
 * mixed endings or with bytes its encoding cannot read.
 */
internal class TextFile private constructor(
    val charset: Charset,
    private val mark: ByteArray,
    private val lines: List<Line>,
    /** The encoding was scored, not stated by the file or proved by its bytes. */
    val guessed: Boolean,
) {
    private class Line(val text: String, val bytes: ByteArray, val end: ByteArray)

    /** The text as it is edited: lines joined by «\n». */
    val text: String = lines.joinToString("\n") { it.text }

    /** The ending of lines the file does not have yet. */
    private val usualEnd: ByteArray = lines.asSequence().filter { it.end.isNotEmpty() }
        .groupingBy { String(it.end, charset) }.eachCount()
        .maxByOrNull { it.value }?.key.orEmpty().ifEmpty { "\n" }.toByteArray(charset)

    /** The whole file with [edited] for its text. */
    fun bytes(edited: CharSequence): ByteArray {
        val now = edited.toString().split(BREAK)
        val from = match(now)
        val out = ByteArrayOutputStream()
        out.write(mark)
        for (i in now.indices) {
            val old = from[i]?.let { lines[it] }
            // A paired line that reads differently keeps only the ending of the line it took the place of
            out.write(if (old != null && old.text == now[i]) old.bytes else now[i].toByteArray(charset))
            if (i < now.lastIndex) out.write(old?.end?.takeIf { it.isNotEmpty() } ?: usualEnd)
        }
        return out.toByteArray()
    }

    /** For every line of [now], the line of the file it stands for: the same one, or the one it replaced. */
    private fun match(now: List<String>): Array<Int?> {
        val from = arrayOfNulls<Int>(now.size)
        var head = 0
        while (head < now.size && head < lines.size && now[head] == lines[head].text) { from[head] = head; head++ }
        var tail = 0
        while (tail < now.size - head && tail < lines.size - head && now[now.lastIndex - tail] == lines[lines.lastIndex - tail].text) {
            from[now.lastIndex - tail] = lines.lastIndex - tail
            tail++
        }
        val news = now.size - head - tail
        val olds = lines.size - head - tail
        // Lines that stayed between two edits, as the longest common run in order
        val kept = if (news > 0 && olds > 0 && news.toLong() * olds <= MATCH_LIMIT) common(now, head, news, olds) else emptyList()
        var i = 0
        var j = 0
        for ((keptNew, keptOld) in kept + (news to olds)) {
            // Between two kept lines the changed ones take each other's places in order
            while (i < keptNew && j < keptOld) from[head + i++] = head + j++
            if (keptNew < news) from[head + keptNew] = head + keptOld
            i = keptNew + 1
            j = keptOld + 1
        }
        return from
    }

    /** Longest common subsequence of the middles: pairs of indices within them, in order. */
    private fun common(now: List<String>, head: Int, news: Int, olds: Int): List<Pair<Int, Int>> {
        val width = olds + 1
        val length = IntArray((news + 1) * width)
        for (i in news - 1 downTo 0) for (j in olds - 1 downTo 0) {
            length[i * width + j] =
                if (now[head + i] == lines[head + j].text) length[(i + 1) * width + j + 1] + 1
                else maxOf(length[(i + 1) * width + j], length[i * width + j + 1])
        }
        val pairs = ArrayList<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < news && j < olds) {
            when {
                now[head + i] == lines[head + j].text -> pairs.add(i++ to j++)
                length[(i + 1) * width + j] >= length[i * width + j + 1] -> i++
                else -> j++
            }
        }
        return pairs
    }

    companion object {
        /** Larger files are only read. */
        const val MAX_BYTES = 2 * 1024 * 1024

        private const val MATCH_LIMIT = 4_000_000L
        private val BREAK = Regex("\r\n|\r|\n")
        private val MARKS = listOf(
            byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) to Charsets.UTF_8,
            byteArrayOf(0xFF.toByte(), 0xFE.toByte()) to Charsets.UTF_16LE,
            byteArrayOf(0xFE.toByte(), 0xFF.toByte()) to Charsets.UTF_16BE,
        )

        /** Null: the bytes are not text. */
        fun read(bytes: ByteArray, locale: Locale = Locale.getDefault()): TextFile? {
            val marked = MARKS.firstOrNull { (mark, _) -> bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it] } }
            val mark = marked?.first ?: ByteArray(0)
            var charset = marked?.second ?: Charsets.UTF_8
            var guessed = false
            if (marked == null) {
                if (bytes.any { it == 0.toByte() }) return null
                guess(bytes, locale)?.let { label ->
                    runCatching { Charset.forName(label) }.getOrNull()?.let { charset = it; guessed = true }
                }
            }
            return TextFile(charset, mark, split(bytes, mark.size, charset), guessed)
        }

        /** As the viewer guesses, from the head; a head of plain ASCII tells nothing, then the whole file is scored. */
        private fun guess(bytes: ByteArray, locale: Locale): String? {
            val head = if (bytes.size > TextEncoding.HEAD_BYTES) bytes.copyOf(TextEncoding.HEAD_BYTES) else bytes
            TextEncoding.guess(head, locale)?.let { return it }
            if (head.any { it < 0 } || isUtf8(bytes)) return null
            return ZipNames.textCodePage(bytes, locale)
        }

        private fun isUtf8(bytes: ByteArray) = try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: CharacterCodingException) {
            false
        }

        /** Cuts at CR LF, CR and LF, by units of two bytes in UTF-16. The last line has no ending and may be empty. */
        private fun split(bytes: ByteArray, start: Int, charset: Charset): List<Line> {
            val unit = if (charset == Charsets.UTF_16LE || charset == Charsets.UTF_16BE) 2 else 1
            fun at(i: Int): Int = when {
                i + unit > bytes.size -> -1
                unit == 1 -> bytes[i].toInt()
                charset == Charsets.UTF_16LE -> (bytes[i].toInt() and 0xFF) or (bytes[i + 1].toInt() and 0xFF shl 8)
                else -> (bytes[i + 1].toInt() and 0xFF) or (bytes[i].toInt() and 0xFF shl 8)
            }
            fun line(from: Int, to: Int, after: Int) =
                bytes.copyOfRange(from, to).let { Line(String(it, charset), it, bytes.copyOfRange(to, after)) }

            val lines = ArrayList<Line>()
            var from = start
            var i = start
            while (i + unit <= bytes.size) {
                val c = at(i)
                if (c != '\n'.code && c != '\r'.code) { i += unit; continue }
                val after = i + unit + if (c == '\r'.code && at(i + unit) == '\n'.code) unit else 0
                lines.add(line(from, i, after))
                from = after
                i = after
            }
            lines.add(line(from, bytes.size, bytes.size))
            return lines
        }
    }
}
