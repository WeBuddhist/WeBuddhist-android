package org.pecha.app.core.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * v2 says "space" where v1 says "group" in JSON keys, word by word
 * (`_`-separated): `group_id` is `space_id`, `groups` is `spaces`,
 * `is_group_enrolled` is `is_space_enrolled`. Only keys change, never values.
 *
 * Turns a v2 response back into v1 names, so a v2 read can keep the models
 * its v1 read used. Only for responses whose models never read a key with
 * "space" in it. New code should prefer v2 models with v2 names. Ported from
 * Flutter `lib/core/network/v2_keys.dart`.
 */
fun v1KeysFromV2(element: JsonElement): JsonElement = when (element) {
    is JsonObject -> JsonObject(element.entries.associate { (k, v) -> v1Key(k) to v1KeysFromV2(v) })
    is JsonArray -> JsonArray(element.map(::v1KeysFromV2))
    else -> element
}

private val toV1 = mapOf("space" to "group", "spaces" to "groups")

private fun v1Key(key: String): String =
    if ("space" !in key) key else key.split('_').joinToString("_") { toV1[it] ?: it }
