package org.pecha.app.core.json

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeParseException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import org.pecha.app.core.model.ResponsiveImage

/*
 * Defensive reads for API JSON, as Flutter's `json['x'] as T? ?? fallback`:
 * a missing field, a null or a value of another type reads as null, so a
 * model falls back to its empty value instead of failing the whole response.
 */

/** A string field; numbers and booleans are not strings. */
fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A string field, trimmed, or null when missing or blank. */
fun JsonObject.nonBlank(key: String): String? = string(key)?.trim()?.ifEmpty { null }

/** A whole number (`num.toInt()` in Dart: 2.7 reads as 2). */
fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.toInt()

fun JsonObject.double(key: String): Double? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull

/** A JSON boolean; `"true"` and 1 are not. */
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull

/** A boolean the backend may send as `true`, `1` or `"true"` (Flutter `parseNullableBool`). Null when it says nothing. */
fun JsonObject.looseBool(key: String): Boolean? {
    val value = this[key] as? JsonPrimitive ?: return null
    if (value is JsonNull) return null
    if (!value.isString) return value.booleanOrNull ?: value.doubleOrNull?.let { it != 0.0 }
    return when (value.content.lowercase()) {
        "true" -> true
        "false" -> false
        else -> null
    }
}

fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject

/** The objects of an array field; other items are skipped. Empty when missing. */
fun JsonObject.objects(key: String): List<JsonObject> = (this[key] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

/** An array of strings; numbers become their text (Dart `t.toString()`), nulls are skipped. */
fun JsonObject.strings(key: String): List<String> =
    (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeUnless { p -> p is JsonNull }?.content }

/** A date-time field: see [parseApiInstant]. */
fun JsonObject.instant(key: String): Instant? = string(key)?.let(::parseApiInstant)

/** `{thumbnail, medium, original}` (Flutter `ResponsiveImage.fromJson`), or null when the field is not an object. */
fun JsonObject.image(key: String): ResponsiveImage? = obj(key)?.let {
    ResponsiveImage(thumbnail = it.string("thumbnail"), medium = it.string("medium"), original = it.string("original"))
}

/**
 * An API date, as Dart's `DateTime.tryParse` reads it: with an offset or
 * `Z` it is that instant; without one it is device local time, and a bare
 * date is local midnight. Null when blank or unreadable.
 */
fun parseApiInstant(value: String, zone: ZoneId = ZoneId.systemDefault()): Instant? {
    val text = value.trim().ifEmpty { return null }
    return try {
        OffsetDateTime.parse(text).toInstant()
    } catch (_: DateTimeParseException) {
        try {
            LocalDateTime.parse(text).atZone(zone).toInstant()
        } catch (_: DateTimeParseException) {
            try {
                LocalDate.parse(text).atStartOfDay(zone).toInstant()
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }
}

/**
 * A field that is one object or a list of them, one per language (the
 * backend's `metadata`): the object, else the item in [language], then
 * English, then the first. Null when there is none.
 */
fun JsonObject.localized(key: String, language: String?): JsonObject? = when (val value: JsonElement? = this[key]) {
    is JsonObject -> value
    is JsonArray -> {
        val items = value.filterIsInstance<JsonObject>()
        listOf(language, "en").firstNotNullOfOrNull { code ->
            code?.takeIf { it.isNotEmpty() }?.let { c -> items.firstOrNull { it.string("language").orEmpty().equals(c, ignoreCase = true) } }
        } ?: items.firstOrNull()
    }
    else -> null
}
