package org.pecha.app.core.deeplink

import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * A link as the deep-link code reads it: Dart `Uri`'s scheme, host, decoded
 * path segments and query parameters. Plain JVM, so the routing is tested
 * without Android (`android.net.Uri` is a stub in unit tests).
 */
class Link private constructor(
    /** The link as it came. */
    val raw: String,
    /** Lower-cased. */
    val scheme: String,
    /** Lower-cased; for `webuddhist://events/1` it is `events`. */
    val host: String,
    /** Decoded, as Dart's `pathSegments`: `/open/series/1` → `open`, `series`, `1`. */
    val pathSegments: List<String>,
    val path: String,
    /** Decoded; the last of a repeated key wins, as in Dart's `queryParameters`. */
    val query: Map<String, String>,
) {
    /** [key]'s value, trimmed, or null when missing or blank. */
    fun param(key: String): String? = query[key]?.trim()?.takeIf { it.isNotEmpty() }

    override fun equals(other: Any?) = other is Link && other.raw == raw

    override fun hashCode() = raw.hashCode()

    override fun toString() = raw

    companion object {
        /** [value] as a link, or null when it is not one. */
        fun parse(value: String?): Link? {
            if (value.isNullOrBlank()) return null
            val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            // URI leaves the host null when it is not a valid host name (`my_page`); the authority keeps it.
            val host = (uri.host ?: uri.rawAuthority?.substringAfterLast('@')?.substringBefore(':'))?.lowercase().orEmpty()
            val rawPath = uri.rawPath.orEmpty()
            val segments = rawPath.removePrefix("/").takeIf { it.isNotEmpty() }?.split('/')?.map(::decodePath).orEmpty()
            return Link(value.trim(), scheme, host, segments, decodePath(rawPath), parseQuery(uri.rawQuery))
        }

        private fun parseQuery(raw: String?): Map<String, String> {
            if (raw.isNullOrEmpty()) return emptyMap()
            val out = linkedMapOf<String, String>()
            raw.split('&').filter { it.isNotEmpty() }.forEach { pair ->
                val key = decodeQuery(pair.substringBefore('='))
                out[key] = decodeQuery(if ('=' in pair) pair.substringAfter('=') else "")
            }
            return out
        }

        private fun decodeQuery(s: String) = runCatching { URLDecoder.decode(s, StandardCharsets.UTF_8.name()) }.getOrDefault(s)

        // '+' is a plus in a path, not a space.
        private fun decodePath(s: String) = decodeQuery(s.replace("+", "%2B"))
    }
}

/** Dart's `Uri.encodeComponent`: everything but `A-Z a-z 0-9 - _ . ! ~ * ' ( )` is percent-encoded. */
fun encodeComponent(value: String): String = buildString {
    value.toByteArray(StandardCharsets.UTF_8).forEach { b ->
        val c = b.toInt() and 0xff
        if (c < 0x80 && (c.toChar().isLetterOrDigit() || c.toChar() in "-_.!~*'()")) append(c.toChar())
        else append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 0xf])
    }
}
