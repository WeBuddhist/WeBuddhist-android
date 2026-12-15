package org.pecha.app.core.l10n

import java.text.DateFormat
import java.text.DateFormatSymbols
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Dates, times and numbers in the app language. Flutter:
 * `intl_format_locale.dart`.
 *
 * Checked on a phone (Android 15, 2026-12-15): Android has data for all 13
 * languages, unlike Dart's intl, which has none for Tibetan. Its Tibetan
 * dates mix scripts ("2026 ལོའི་ཟླ་༡༢ཚེས་11": Tibetan month, Latin day), so
 * Tibetan keeps Flutter's English fallback; screens that want Tibetan digits
 * convert with [toTibetanDigits], as in Flutter. The other languages use
 * Android's own formats (Marathi, Nepali and Burmese in their own digits,
 * as intl does).
 */
object WbFormat {
    /** The locale to format [language] in: English for Tibetan, the language itself otherwise. */
    fun formatLocale(language: String): Locale =
        if (language == "bo") Locale.ENGLISH else AppLanguages.locale(language)

    fun number(value: Number, language: String): String = NumberFormat.getInstance(formatLocale(language)).format(value)

    /** "Dec 11, 2026" in the app language. */
    fun date(date: Date, language: String, style: Int = DateFormat.MEDIUM): String =
        DateFormat.getDateInstance(style, formatLocale(language)).format(date)

    /** Hour and minute in the language's clock. Use instead of a fixed pattern. */
    fun time(date: Date, language: String): String {
        val locale = formatLocale(language)
        return SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, clockSkeleton(locale)), locale).format(date)
    }

    /**
     * `jm` (the language's own 12/24-hour clock), or `Hm` where its am/pm
     * markers are a single letter, which reads as a typo ("6:00 p"). Flutter's
     * `clockTimeFormat` rule; intl's Marathi hit it, Android's does not.
     */
    fun clockSkeleton(locale: Locale): String = clockSkeleton(DateFormatSymbols.getInstance(locale).amPmStrings)

    internal fun clockSkeleton(amPm: Array<String>): String = if (amPm.any { it.length < 2 }) "Hm" else "jm"
}
