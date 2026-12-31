package app.folio.exact.preview

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** The first lines of a table in a text file. Only its head is read, however big it is. */
internal object CsvReader {
    private const val HEAD = 64 * 1024
    private const val ROWS = 40
    private const val COLUMNS = 30
    private val NUMBER = Regex("[-+]?(\\d{1,3}([  ]\\d{3})+|\\d+)([.,]\\d+)?\\s?%?")

    fun read(file: File): Grid? {
        val head = ByteArray(HEAD)
        val length = file.inputStream().use { input ->
            var read = 0
            while (read < HEAD) {
                val step = input.read(head, read, HEAD - read)
                if (step < 0) break
                read += step
            }
            read
        }
        val text = decode(head.copyOf(length)) ?: return null
        val rows = rows(text, separator(text))
            // Lines of nothing at the top say nothing.
            .dropWhile { row -> row.all(String::isBlank) }
            .take(ROWS)
            .toList()
        if (rows.isEmpty()) return null
        val columns = rows.maxOf { it.size }
        val widths = FloatArray(columns) { column ->
            val longest = rows.maxOf { it.getOrNull(column)?.length ?: 0 }
            (longest * 7f + 12).coerceIn(48f, 240f)
        }
        val cells = rows.flatMapIndexed { row, values ->
            values.mapIndexedNotNull { column, value ->
                if (value.isEmpty()) return@mapIndexedNotNull null
                val look = if (NUMBER.matches(value.trim())) Look(across = Across.RIGHT) else Look()
                Cell(row, column, value, null, false, look)
            }
        }
        val heights = FloatArray(rows.size) { 20f }
        return Grid(widths, heights, 64f, 20f, cells, emptyList(), rightToLeft = false)
    }

    /** UTF-8 or UTF-16 by the mark or by being valid; otherwise the code page of a Russian Windows. */
    private fun decode(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        fun at(i: Int) = bytes.getOrNull(i)?.toInt()?.and(0xFF)
        if (at(0) == 0xFF && at(1) == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        if (bytes.any { it == 0.toByte() }) return null
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
        // The head may end in the middle of a letter.
        for (cut in 0..3) {
            if (cut > bytes.size) break
            try {
                return decoder.decode(ByteBuffer.wrap(bytes, 0, bytes.size - cut)).toString()
            } catch (_: CharacterCodingException) {
                if (bytes.size < HEAD) break
            }
        }
        return String(bytes, Charset.forName("windows-1251"))
    }

    private fun separator(text: String): Char {
        val counts = linkedMapOf(';' to 0, '\t' to 0, ',' to 0, '|' to 0)
        var quoted = false
        var lines = 0
        for (c in text) {
            if (c == '"') quoted = !quoted
            if (quoted) continue
            if (c == '\n' && ++lines == 5) break
            counts.computeIfPresent(c) { _, n -> n + 1 }
        }
        return counts.entries.maxBy { it.value }.key
    }

    private fun rows(text: String, separator: Char): Sequence<List<String>> = sequence {
        var row = ArrayList<String>()
        val value = StringBuilder()
        var quoted = false
        var i = 0
        fun end() {
            if (row.size < COLUMNS) row.add(value.toString())
            value.setLength(0)
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> {
                    value.append('"')
                    i++
                }
                c == '"' && (quoted || value.isEmpty()) -> quoted = !quoted
                !quoted && c == separator -> end()
                !quoted && (c == '\n' || c == '\r') -> {
                    end()
                    yield(row)
                    row = ArrayList()
                    if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                }
                value.length < 500 -> value.append(c)
            }
            i++
        }
        if (value.isNotEmpty() || row.isNotEmpty()) {
            end()
            yield(row)
        }
    }
}
