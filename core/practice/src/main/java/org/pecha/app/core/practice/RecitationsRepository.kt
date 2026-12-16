package org.pecha.app.core.practice

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome

/**
 * The chant catalogue per language, stored copy first; search goes to the
 * network. Ported from Flutter `RecitationsRepository` (WeBuddhist-app
 * d3a07e671). Bound in Hilt with its library remote (C.5).
 */
class RecitationsRepository(
    private val remote: RecitationsRemote,
    private val store: ScreenCacheStore,
) {
    /** Public (the same for everyone), per language and the remote's filters. */
    fun recitations(language: String) = CachedResource(
        store = store,
        key = ScreenCacheKey.public("recitations", language, params = remote.cacheKeyParams),
        fetchJson = {
            JsonArray(remote.fetchRecitationsPage(RecitationsQuery(language = language, noCache = true)).recitations.map { it.toJson() })
        },
        fromJson = { json -> json.jsonArray.filterIsInstance<JsonObject>().mapNotNull(Recitation::fromJson) },
        failureMessage = FAILURE,
    )

    fun watchRecitations(language: String): Flow<Outcome<List<Recitation>>> = recitations(language).watch()

    suspend fun refreshRecitations(language: String): Outcome<List<Recitation>> = recitations(language).refresh()

    /** From the network, not stored: search. */
    suspend fun getRecitations(language: String, searchQuery: String? = null): Outcome<List<Recitation>> = outcome(FAILURE) {
        remote.fetchRecitationsPage(RecitationsQuery(language = language, search = searchQuery)).recitations
    }

    private companion object {
        const val FAILURE = "Unable to load recitations"
    }
}
