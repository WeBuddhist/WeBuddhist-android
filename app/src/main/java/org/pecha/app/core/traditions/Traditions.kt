package org.pecha.app.core.traditions

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * The traditions a user can follow (`pali`, `chinese`, `tibetan`). Ported
 * from Flutter `features/onboarding/data/models/tradition_models.dart` and
 * `domain/tradition_tag_ids.dart` (WeBuddhist-app d3a07e671).
 */

/** A tradition from the public catalogue, `GET /traditions`. */
data class Tradition(
    val code: String,
    val name: String,
    val regions: List<String> = emptyList(),
    /** Library tag that marks this tradition's texts; null until the CMS sets it, and then it cannot filter the library. */
    val libraryTagId: String? = null,
)

/** One tradition the user follows, `GET /users/me/traditions`; [id] is what `DELETE` takes. */
data class UserTradition(val id: String, val code: String, val name: String)

/** One option of the onboarding tradition step, `GET /users/me/traditions/onboarding`. */
data class TraditionPath(val code: String, val title: String, val description: String)

/** The order the onboarding step lists [TraditionPath]s in. */
val TRADITION_PATH_ORDER = listOf("pali", "chinese", "tibetan")

/** Thrown when a response body does not have the shape the endpoint promises. */
class TraditionsFormatException(message: String) : Exception(message)

/**
 * The library tags that narrow the chant list to [selectedCodes].
 *
 * Empty means "do not filter": nothing selected, every tagged tradition
 * selected ("show me everything"), or no tradition in [catalog] has a tag
 * yet. Traditions without a tag cannot filter and are ignored. Order follows
 * the catalogue, so the result is stable for cache keys.
 */
fun resolveTraditionTagIds(catalog: List<Tradition>, selectedCodes: Set<String>): List<String> {
    val tagged = catalog.mapNotNull { t -> t.libraryTagId?.let { t.code to it } }
    if (tagged.isEmpty()) return emptyList()
    val selected = tagged.filter { (code, _) -> code in selectedCodes }.map { it.second }
    return if (selected.isEmpty() || selected.size == tagged.size) emptyList() else selected
}

// Parsing is defensive like Flutter's: a missing name or region list reads as
// empty, a blank tag as none. An item without the fields that identify it is
// skipped; a body without its list throws.

/** `{traditions: [{code, name, regions, library_tag_id}]}`. */
fun parseTraditionCatalog(body: JsonObject): List<Tradition> =
    body.list("traditions").mapNotNull { item ->
        val json = item as? JsonObject ?: return@mapNotNull null
        val code = json.string("code")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        Tradition(
            code = code,
            name = json.string("name").orEmpty(),
            regions = (json["regions"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content },
            libraryTagId = json.string("library_tag_id")?.takeIf { it.isNotEmpty() },
        )
    }

/** `{traditions: [{id, tradition_code, tradition_name}]}`. */
fun parseUserTraditions(body: JsonObject): List<UserTradition> =
    body.list("traditions").mapNotNull { item ->
        val json = item as? JsonObject ?: return@mapNotNull null
        val id = json.string("id")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val code = json.string("tradition_code")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        UserTradition(id = id, code = code, name = json.string("tradition_name").orEmpty())
    }

/** `{paths: {pali: {title, description}, …}}`, in [TRADITION_PATH_ORDER]; codes the body leaves out are skipped. */
fun parseTraditionPaths(body: JsonObject): List<TraditionPath> {
    val paths = body["paths"] as? JsonObject ?: throw TraditionsFormatException("Invalid tradition paths response")
    return TRADITION_PATH_ORDER.mapNotNull { code ->
        val json = paths[code] as? JsonObject ?: return@mapNotNull null
        TraditionPath(code, json.string("title").orEmpty(), json.string("description").orEmpty())
    }
}

private fun JsonObject.list(key: String): JsonArray =
    this[key] as? JsonArray ?: throw TraditionsFormatException("Invalid traditions response: no '$key' list")

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
