package org.pecha.app.core.l10n

import java.text.DateFormat
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * The locale to format dates and numbers in for the app language [tag].
 *
 * Flutter's `intl` has no date or number data for Tibetan, so the Flutter
 * app falls back to English for `bo` (`intlFormatLocale`). Android's ICU may
 * have some; until that is checked on a phone, Tibetan falls back to English
 * here too, so both apps show the same dates. Every other app locale is kept.
 */
fun formatLocale(tag: String): Locale {
    val locale = Locale.forLanguageTag(tag.replace('_', '-'))
    return if (locale.language == "bo" || locale.language == "tib") Locale.ENGLISH else locale
}

/**
 * Hour and minute in [locale]'s clock. Where the locale's day periods are a
 * single letter (Marathi's `a` / `p` read as a typo in "6:00 p"), it uses the
 * 24-hour clock instead. Flutter: `clockTimeFormat`.
 */
fun clockTimeFormat(locale: Locale): DateFormat {
    val letterDayPeriod = DateFormatSymbols.getInstance(locale).amPmStrings.any { it.length < 2 }
    return if (letterDayPeriod) {
        SimpleDateFormat("HH:mm", locale)
    } else {
        DateFormat.getTimeInstance(DateFormat.SHORT, locale)
    }
}
