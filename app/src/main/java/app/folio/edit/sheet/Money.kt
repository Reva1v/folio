package app.folio.edit.sheet

import android.content.Context
import android.icu.text.DecimalFormat
import android.icu.text.NumberFormat
import android.icu.util.Currency
import android.icu.util.TimeZone
import android.icu.util.ULocale
import android.telephony.TelephonyManager
import app.folio.exact.edit.OfficeSession
import app.folio.exact.edit.Uno
import app.folio.exact.edit.UnoArg
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.Locale

/** A number format for the money of the country the phone is in, which its language does not tell. */
internal class Money(
    /** «[$₴-422]»: how the sign stands in [code], and in the code the engine gives back. */
    val tag: String,
    /** The format as the engine takes it in Russian: «# ##0,00 [$₴-422];[RED]-# ##0,00 [$₴-422]». */
    val code: String,
) {
    companion object {
        /** Null when no country of the phone has a known currency. */
        fun of(context: Context): Money? {
            val phone = context.getSystemService(TelephonyManager::class.java)
            // The SIM first; a phone without one still knows its network, or at least its time zone.
            val countries = sequenceOf(
                { phone?.simCountryIso },
                { phone?.networkCountryIso },
                { runCatching { TimeZone.getRegion(TimeZone.getDefault().id) }.getOrNull() },
                { Locale.getDefault().country },
            )
            for (asked in countries) {
                val country = asked()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 } ?: continue
                val currency = runCatching { Currency.getInstance(ULocale("und", country)) }.getOrNull() ?: continue
                if (currency.currencyCode != "XXX") return of(country, currency)
            }
            return null
        }

        private fun of(country: String, currency: Currency): Money {
            val locale = ULocale(ULocale.addLikelySubtags(ULocale("und", country)).language, country)
            val name = currency.currencyCode
            // The hryvnia as Excel writes it: the engine's own Ukrainian format still spells «грн.».
            val tag = if (name == "UAH") "[\$₴-422]" else {
                val sign = currency.getName(locale, Currency.NARROW_SYMBOL_NAME, null)
                // These would end the tag or start the country.
                "[\$${if (sign.any { it == '-' || it == ']' }) name else sign}]"
            }
            val pattern = (NumberFormat.getCurrencyInstance(locale) as? DecimalFormat)?.toPattern().orEmpty()
            val mark = pattern.indexOf('¤')
            val before = mark >= 0 && mark < pattern.indexOfFirst { it == '#' || it == '0' }
            val digits = currency.defaultFractionDigits
            val number = if (digits > 0) "# ##0," + "0".repeat(digits) else "# ##0"
            val positive = when {
                !before -> "$number $tag"
                pattern.getOrNull(mark + 1)?.let { Character.isSpaceChar(it) } == true -> "$tag $number"
                else -> tag + number
            }
            return Money(tag, "$positive;[RED]-$positive")
        }
    }
}

/**
 * The engine takes a format only by the number it has in the open workbook, and learns a new format only from what is
 * pasted. So the code is pasted into a cell past all data, its number is found by trying, and the cell is put back.
 * The number stays with the workbook for as long as it is open.
 *
 * Never paste into the user's cell instead: a cell that refuses it (a locked one, a part of an array formula) makes the
 * engine open a dialog inside the paste, where nothing can close it, and the engine stops for good.
 */
internal class NumberFormats(private val session: OfficeSession) {
    private val known = HashMap<String, Long>()

    /**
     * Gives the selected cells, [selection] as an address, the format of [money]. [scratch] is an empty cell that may
     * be written to; not on a protected sheet (see above). False when the engine did not take the format.
     */
    suspend fun apply(money: Money, selection: String, scratch: String): Boolean {
        known[money.code]?.let { return session.run(value(it)) }
        goto(scratch)
        val key = try {
            learn(money)
        } finally {
            withContext(NonCancellable) { goto(selection) }
        }
        if (key == null) return false
        known[money.code] = key
        // General first: the two are one action for the user, and it is one even when the cells had the format
        // already, which forgets what the search left to redo.
        session.run(value(GENERAL))
        return session.run(value(key))
    }

    /** The number of the format, found on the current cell, which is as it was afterwards. */
    private suspend fun learn(money: Money): Long? {
        val before = steps() ?: return null
        session.paste(HTML, page(money.code))
        if (steps().let { it == null || it == before }) return null
        var made = 1
        var key: Long? = null
        try {
            val wanted = look() ?: return null
            if (money.tag !in wanted.second) return null
            // Off the format, so that trying its number is a change like any other.
            session.run(value(GENERAL))
            made++
            key = search(wanted)
        } finally {
            withContext(NonCancellable) {
                repeat(made) { if (steps() != before) session.run(Uno("Undo")) }
            }
        }
        // Two changes that undo each other forget what would otherwise be offered to redo.
        if (key == null) repeat(2) { session.run(Uno("Bold")) }
        return key
    }

    /**
     * Gives the current cell one number after another until it looks as [wanted]. Each is taken back at once: the engine
     * forgets the oldest steps after a few hundred, and the cell could not be put back.
     */
    private suspend fun search(wanted: Pair<String, String>): Long? {
        val start = steps()
        // Formats a workbook did not have are numbered from 10 000 times the place of their language, which here is
        // Ukrainian: it is seldom in a file, so the number is near the first one of these.
        for (offset in OFFSETS) for (language in 1..LANGUAGES) {
            val key = language * 10_000L + offset
            session.run(value(key))
            val found = shown() == wanted.first && look()?.second == wanted.second
            if (steps() != start) session.run(Uno("Undo"))
            if (found) return key
        }
        return null
    }

    private suspend fun goto(address: String) = session.run(Uno("GoToCell", mapOf("ToPoint" to UnoArg.text(address))))

    private suspend fun steps(): String? = session.ask(".uno:Undo")

    private suspend fun shown(): String? = session.selected()?.decodeToString()

    /** What the current cell shows and the code of its format. */
    private suspend fun look(): Pair<String, String>? {
        val text = shown() ?: return null
        val page = session.selected(HTML)?.decodeToString() ?: return null
        return text to (FORMAT.find(page)?.groupValues?.get(1) ?: return null)
    }

    private fun value(key: Long) = Uno("NumberFormatValue", mapOf("NumberFormatValue" to UnoArg.number(key)))

    /** A cell that shows 7 in the format [code]; 1033 and 1058 are the numbers of English and Ukrainian. */
    private fun page(code: String): ByteArray =
        ("<html><head><meta http-equiv=\"content-type\" content=\"text/html; charset=utf-8\"></head><body><table><tr>" +
            "<td sdval=\"7\" sdnum=\"1033;1058;$code\">7</td></tr></table></body></html>").toByteArray()

    private companion object {
        const val HTML = "text/html"
        const val GENERAL = 0L

        /** 114 in a workbook with no Ukrainian format of its own, one more for each that it has. */
        val OFFSETS = (114..150) + (101..113)
        const val LANGUAGES = 12
        val FORMAT = Regex("sdnum=\"([^\"]*)\"")
    }
}
