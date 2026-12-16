package org.pecha.app.core.error

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/**
 * Turns an HTTP error response into an [AppException]. Ported from Flutter
 * `ErrorInterceptor._handleBadResponse`.
 *
 * Two envelopes are in play. Some endpoints answer with `code` and `message`
 * at the top level; anything raised as a FastAPI `HTTPException` answers with
 * `detail`, which is a string, an object with the same pair, or (for
 * validation errors) a list of `{msg}`. A third shape puts the code itself in
 * `detail` (`{"detail": "EVENT_ENDED"}`).
 */
object ErrorResponses {
    /** A machine code such as `EVENT_ENDED`, as opposed to a readable sentence. */
    private val bareCode = Regex("^[A-Z][A-Z0-9]*(_[A-Z0-9]+)+$")

    private val json = Json { ignoreUnknownKeys = true }

    /** [sentWithBearer]: whether the request carried a token (see [AuthorizationException.sentWithBearer]). */
    fun toException(status: Int, body: String?, retryAfter: String? = null, sentWithBearer: Boolean = true): AppException {
        val obj = parse(body)
        val detail = obj?.get("detail")
        val detailObj = detail as? JsonObject
        val detailString = (detail as? JsonPrimitive)?.takeIf { it.isString }?.content

        val serverMessage = obj.string("message") ?: detailObj.string("message") ?: detailString
        val message = serverMessage ?: "Server error"
        val code = obj.string("code")
            ?: detailObj.string("code")
            ?: detailObj.string("error")
            ?: detailString?.takeIf { bareCode.matches(it) }

        return when (status) {
            400, 409 -> ValidationException(message, code, status)
            401 -> AuthenticationException("Unauthorized")
            403 -> AuthorizationException("Forbidden", code, detailObj, sentWithBearer)
            // Keeps the server's reason: "message not found" and "not a
            // member of this room" are the same status but not the same bug.
            404 -> NotFoundException(serverMessage ?: "Resource not found")
            429 -> RateLimitException("Too many requests", retryAfter?.trim()?.toLongOrNull())
            500, 502, 503, 504 -> ServerException(serverErrorMessage(obj, status), status)
            else -> ServerException("HTTP $status: $message", status)
        }
    }

    private fun serverErrorMessage(obj: JsonObject?, status: Int): String {
        obj.string("message")?.takeIf { it.isNotEmpty() }?.let { return it }
        when (val detail = obj?.get("detail")) {
            is JsonPrimitive -> if (detail.isString && detail.content.isNotEmpty()) return detail.content
            is JsonArray -> (detail.firstOrNull() as? JsonObject).string("msg")?.let { return it }
            else -> Unit
        }
        return "Server error ($status)"
    }

    private fun parse(body: String?): JsonObject? =
        body?.takeIf { it.isNotBlank() }?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    private fun JsonObject?.string(key: String): String? {
        val value: JsonElement = this?.get(key) ?: return null
        return (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    }
}
