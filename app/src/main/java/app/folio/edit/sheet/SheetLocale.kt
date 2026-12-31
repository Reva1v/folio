package app.folio.edit.sheet

import android.content.Context
import android.icu.text.DateFormat
import android.icu.text.DecimalFormatSymbols
import android.icu.text.SimpleDateFormat
import android.icu.util.ULocale
import android.telephony.TelephonyManager
import java.util.Locale

/**
 * The locale a spreadsheet is opened with, or null for that of the app. The engine takes the money of «Деньги» from it,
 * and the language of the app does not tell the country: in Ukraine it has to be «uk-UA», not the rouble. Only a locale
 * that writes numbers and dates as the app does will do, because the app reads what the engine shows.
 */
internal fun sheetLocale(context: Context): String? {
    val phone = context.getSystemService(TelephonyManager::class.java)
    val country = listOf(phone?.simCountryIso, phone?.networkCountryIso, Locale.getDefault().country)
        .firstOrNull { !it.isNullOrBlank() }?.uppercase(Locale.ROOT) ?: return null
    val locale = ULocale.addLikelySubtags(ULocale("und_$country"))
    val symbols = DecimalFormatSymbols.getInstance(locale)
    val date = (DateFormat.getDateInstance(DateFormat.SHORT, locale) as? SimpleDateFormat)?.toPattern().orEmpty()
    val alike = symbols.decimalSeparator == ',' && symbols.groupingSeparator.let { it.isWhitespace() || it == '\u00A0' || it == '\u202F' } &&
        date.startsWith("d") && '.' in date
    return if (alike) "${locale.language}-$country" else null
}
