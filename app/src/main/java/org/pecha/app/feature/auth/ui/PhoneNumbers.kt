package org.pecha.app.feature.auth.ui

/**
 * The E.164 number for a typed [input] and a country [dialCode] (digits, no
 * plus). A number typed with its own `+` is taken as complete. Null when the
 * result cannot be a phone number. Flutter `composeE164`.
 */
fun composeE164(dialCode: String, input: String): String? {
    val trimmed = input.trim()
    val digits = if (trimmed.startsWith("+")) {
        trimmed.filter(Char::isAsciiDigit)
    } else {
        // National numbers are often written with a leading trunk zero.
        val national = trimmed.filter(Char::isAsciiDigit).trimStart('0')
        if (national.isEmpty()) return null
        dialCode.filter(Char::isAsciiDigit) + national
    }
    // E.164: up to 15 digits, and no country has numbers shorter than 8 with its code.
    if (digits.length < 8 || digits.length > 15 || digits.startsWith("0")) return null
    return "+$digits"
}

private fun Char.isAsciiDigit() = this in '0'..'9'

/** What the number field accepts, as Flutter's input formatters: digits, `+`, spaces, `-`, brackets; 20 characters. */
fun filterPhoneInput(text: String): String = text.filter { it.isAsciiDigit() || it in "+ -()" }.take(20)

/** The code field: digits only, [length] at most. */
fun filterCodeInput(text: String, length: Int = PHONE_CODE_LENGTH): String = text.filter(Char::isAsciiDigit).take(length)

const val PHONE_CODE_LENGTH = 6

/** Seconds before a code can be asked for again. */
const val PHONE_RESEND_WAIT_SECONDS = 30
