package app.folio.exact.preview

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

/** Writes a number the way the cell's format code asks, for the common codes. */
internal object CellFormat {

    /** The codes of the formats that files name by number only. */
    fun builtIn(id: Int): String = when (id) {
        1 -> "0"
        2 -> "0.00"
        3, 5, 6, 37, 38, 41, 42 -> "#,##0"
        4, 7, 8, 39, 40, 43, 44 -> "#,##0.00"
        9 -> "0%"
        10 -> "0.00%"
        11, 48 -> "0.00E+00"
        14 -> SHORT_DATE
        15 -> "d-mmm-yy"
        16 -> "d-mmm"
        17 -> "mmm-yy"
        18 -> "h:mm AM/PM"
        19 -> "h:mm:ss AM/PM"
        20 -> "h:mm"
        21, 46 -> "h:mm:ss"
        22 -> "$SHORT_DATE h:mm"
        45, 47 -> "mm:ss"
        49 -> "@"
        else -> "General"
    }

    /** The date as the phone's language writes it. */
    private const val SHORT_DATE = "short-date"

    /** A number without a format, rounded to [digits] digits that carry meaning. */
    fun general(value: Double, locale: Locale, digits: Int = 10): String {
        if (value == 0.0) return "0"
        val rounded = BigDecimal(value).round(MathContext(digits, RoundingMode.HALF_UP)).stripTrailingZeros()
        val size = abs(value)
        val text = if (size >= 1e11 || size < 1e-9) rounded.toString() else rounded.toPlainString()
        return text.replace('.', DecimalFormatSymbols.getInstance(locale).decimalSeparator)
    }

    /** Null when the code is «General» or one this does not know: the caller then writes the number plainly. */
    fun format(value: Double, code: String, locale: Locale, date1904: Boolean): String? {
        if (code.equals("General", ignoreCase = true) || code == "@" || code.isEmpty()) return null
        if (SHORT_DATE in code) {
            val date = date(value, date1904) ?: return null
            val pattern = if (locale.language in DOTTED) "dd.MM.yyyy" else "M/d/yyyy"
            val day = DateTimeFormatter.ofPattern(pattern, locale).format(date)
            return if (code == SHORT_DATE) day else day + " " + DateTimeFormatter.ofPattern("H:mm").format(date)
        }
        val sections = sections(code)
        val index = when {
            value < 0 && sections.size > 1 -> 1
            value == 0.0 && sections.size > 2 -> 2
            else -> 0
        }
        val section = sections[index]
        if (section.equals("General", ignoreCase = true)) return null
        if (isDate(section)) return date(value, date1904)?.let { writeDate(it, value, section, locale) }
        // A section of its own says itself how a negative number looks.
        return writeNumber(if (index == 1) -value else value, section, locale)
    }

    private val DOTTED = setOf("ru", "uk", "be", "kk", "de", "pl", "cs")

    private fun sections(code: String): List<String> {
        val parts = ArrayList<String>()
        var start = 0
        var quoted = false
        var i = 0
        while (i < code.length) {
            when (code[i]) {
                '"' -> quoted = !quoted
                '\\' -> i++
                ';' -> if (!quoted) {
                    parts += code.substring(start, i)
                    start = i + 1
                }
            }
            i++
        }
        parts += code.substring(minOf(start, code.length))
        return parts
    }

    private val LITERAL = Regex("\"[^\"]*\"|\\\\.|_.|\\*.")
    private val BRACKETS = Regex("\\[[^\\]]*]")

    private fun isDate(section: String): Boolean {
        val bare = section.replace(LITERAL, "")
        if (Regex("\\[(h+|m+|s+)]", RegexOption.IGNORE_CASE).containsMatchIn(bare)) return true
        return bare.replace(BRACKETS, "").any { it.lowercaseChar() in "ymdhs" }
    }

    private fun date(value: Double, date1904: Boolean): LocalDateTime? {
        if (value < 0 || value > 2_958_465) return null
        val start = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
        return start.plusSeconds((value * 86_400).roundToLong())
    }

    private val DATE_TOKEN = Regex(
        "\"[^\"]*\"|\\\\.|_.|\\*.|\\[h+]|\\[m+]|\\[s+]|\\[[^\\]]*]|AM/PM|A/P|y+|m+|d+|h+|s+(\\.0+)?|.",
        RegexOption.IGNORE_CASE,
    )

    private fun writeDate(date: LocalDateTime, value: Double, section: String, locale: Locale): String {
        val tokens = DATE_TOKEN.findAll(section).map { it.value }.toList()
        val twelve = tokens.any { it.equals("AM/PM", true) || it.equals("A/P", true) }
        fun letter(i: Int) = tokens.getOrNull(i)?.trimStart('[')?.firstOrNull()?.lowercaseChar()
        fun neighbour(from: Int, step: Int): Char? {
            var i = from + step
            while (i in tokens.indices) {
                val c = letter(i)
                if (c != null && c in "ymdhs") return c
                i += step
            }
            return null
        }
        fun two(n: Long, width: Int) = n.toString().padStart(width, '0')
        fun name(pattern: String) = DateTimeFormatter.ofPattern(pattern, locale).format(date)

        val out = StringBuilder()
        tokens.forEachIndexed { i, token ->
            val length = token.length
            when {
                token.startsWith('"') -> out.append(token.trim('"'))
                token.startsWith('\\') -> out.append(token.drop(1))
                token.startsWith('_') -> out.append(' ')
                token.startsWith('*') -> Unit
                // In a format code the slash stands for the date separator of the language.
                token == "/" -> out.append(if (locale.language in DOTTED) '.' else '/')
                token.startsWith('[') -> when (letter(i)) {
                    'h' -> out.append(floor(value * 24).toLong())
                    'm' -> out.append(floor(value * 1440).toLong())
                    's' -> out.append((value * 86_400).roundToLong())
                }
                token.equals("AM/PM", true) -> out.append(if (date.hour < 12) "AM" else "PM")
                token.equals("A/P", true) -> out.append(if (date.hour < 12) "A" else "P")
                else -> when (token[0].lowercaseChar()) {
                    'y' -> out.append(if (length > 2) date.year.toString() else two((date.year % 100).toLong(), 2))
                    // Months, or minutes when they stand by hours or seconds.
                    'm' -> if (neighbour(i, -1) == 'h' || neighbour(i, 1) == 's') out.append(two(date.minute.toLong(), length))
                    else out.append(
                        when (length) {
                            1, 2 -> two(date.monthValue.toLong(), length)
                            3 -> name("LLL")
                            else -> name("LLLL")
                        },
                    )
                    'd' -> out.append(
                        when (length) {
                            1, 2 -> two(date.dayOfMonth.toLong(), length)
                            3 -> name("EEE")
                            else -> name("EEEE")
                        },
                    )
                    'h' -> out.append(two((if (twelve) (date.hour + 11) % 12 + 1 else date.hour).toLong(), length))
                    's' -> out.append(two(date.second.toLong(), token.substringBefore('.').length))
                    else -> out.append(token)
                }
            }
        }
        return out.toString()
    }

    private val NUMBER_TOKEN = Regex("\"[^\"]*\"|\\\\.|_.|\\*.|\\[[^\\]]*]|[Ee][+-]0+|[0#?][0#?.,]*|.")

    private fun writeNumber(value: Double, section: String, locale: Locale): String? {
        val before = StringBuilder()
        val after = StringBuilder()
        var digits: String? = null
        var exponent = false
        var percent = 0
        for (match in NUMBER_TOKEN.findAll(section)) {
            val token = match.value
            val out = if (digits == null) before else after
            when {
                token.startsWith('"') -> out.append(token.trim('"'))
                token.startsWith('\\') -> out.append(token.drop(1))
                token.startsWith('_') -> out.append(' ')
                token.startsWith('*') -> Unit
                // [$₽-419] is a currency sign, [Red] and [>100] are not text.
                token.startsWith("[$") -> out.append(token.drop(2).dropLast(1).substringBefore('-'))
                token.startsWith('[') -> Unit
                token.length > 2 && (token[0] == 'E' || token[0] == 'e') -> exponent = true
                token[0] == '0' || token[0] == '#' || token[0] == '?' -> {
                    // A second group of digits is a fraction such as «# ?/?»: not one of the common codes.
                    if (digits != null) return null
                    digits = token
                }
                token == "%" -> {
                    percent++
                    out.append('%')
                }
                else -> out.append(token)
            }
        }
        val pattern = digits ?: return (before.toString() + after).ifBlank { null }
        var scaled = value
        repeat(percent) { scaled *= 100 }
        val scale = pattern.takeLastWhile { it == ',' }.length
        repeat(scale) { scaled /= 1000 }
        val body = pattern.dropLast(scale)
        val whole = body.substringBefore('.')
        val decimals = body.substringAfter('.', "")
        val java = buildString {
            if (',' in whole) append("#,##")
            append("0".repeat(whole.count { it == '0' }.coerceIn(0, 20)).ifEmpty { "#" })
            if (decimals.isNotEmpty()) {
                append('.')
                append("0".repeat(decimals.count { it == '0' }.coerceAtMost(15)))
                append("#".repeat(decimals.count { it == '#' || it == '?' }.coerceAtMost(15)))
            }
            if (exponent) append("E00")
        }
        val written = DecimalFormat(java, DecimalFormatSymbols.getInstance(locale))
            .apply { roundingMode = RoundingMode.HALF_UP }
            .format(scaled)
        return before.toString() + written + after
    }
}
