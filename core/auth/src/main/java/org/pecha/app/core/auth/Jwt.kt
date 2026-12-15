package org.pecha.app.core.auth

import kotlin.io.encoding.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Reads JWT claims without checking the signature: only compared, never trusted. */
object Jwt {
    /** Renew a token with less than this long to live (Flutter `_kMinTokenTtlSeconds`). */
    const val MIN_TTL_SECONDS = 120L

    private val decoder = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)

    private fun claims(jwt: String): JsonObject? = runCatching {
        val parts = jwt.split('.')
        if (parts.size != 3) return null
        Json.parseToJsonElement(decoder.decode(parts[1]).decodeToString()).jsonObject
    }.getOrNull()

    /** Expired, or within [bufferSeconds] of expiry. True when it cannot be read. */
    fun isExpired(jwt: String, nowMillis: Long = System.currentTimeMillis(), bufferSeconds: Long = MIN_TTL_SECONDS): Boolean {
        val exp = claims(jwt)?.get("exp")?.jsonPrimitive?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }
            ?: return true
        return nowMillis / 1000 > exp - bufferSeconds
    }

    /** The `exp` claim in epoch seconds, or null. */
    fun expiresAt(jwt: String): Long? =
        claims(jwt)?.get("exp")?.jsonPrimitive?.let { it.longOrNull ?: it.contentOrNull?.toDoubleOrNull()?.toLong() }

    /** The `sub` claim (the backend user id), or null. */
    fun subject(jwt: String): String? =
        runCatching { claims(jwt)?.get("sub")?.jsonPrimitive?.takeIf { it.isString }?.contentOrNull }.getOrNull()?.ifEmpty { null }
}
