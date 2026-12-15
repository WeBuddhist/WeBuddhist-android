package org.pecha.app.core.l10n

/**
 * Converts each ASCII digit in [value] to its Tibetan digit (U+0F20–U+0F29).
 * Other characters (`.`, `k`, spaces) are kept. Use it for numbers shown when
 * the app language is `bo`. Flutter: `lib/core/utils/tibetan_numerals.dart`.
 */
fun toTibetanDigits(value: Any): String = buildString {
    for (c in value.toString()) append(if (c in '0'..'9') '༠' + (c - '0') else c)
}

/** The reverse: Tibetan digits back to ASCII, other characters kept. */
fun fromTibetanDigits(value: String): String = buildString {
    for (c in value) append(if (c in '༠'..'༩') '0' + (c - '༠') else c)
}
