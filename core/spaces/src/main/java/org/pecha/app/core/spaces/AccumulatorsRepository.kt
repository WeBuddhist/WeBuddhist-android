package org.pecha.app.core.spaces

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome

/**
 * A space's accumulations: the list, one accumulation's detail, joining,
 * ending it, and its members ranked by today's or total count. Ported from
 * Flutter `GroupAccumulatorRepositoryImpl` (WeBuddhist-app d3a07e671).
 *
 * The first list page, the detail and each ranking's first page are
 * [CachedResource]s kept per user; other pages come from the network.
 */
class AccumulatorsRepository(
    private val remote: AccumulatorsRemote,
    private val store: ScreenCacheStore,
    private val currentUserId: () -> String?,
) {
    fun listFirstPage(groupId: String, language: String) = userResource(
        "group_accumulators",
        language,
        listOf(groupId),
        "Failed to load group accumulators",
        fetch = { remote.list(groupId, skip = 0, limit = FIRST_PAGE_LIMIT, language = language) },
        parse = ::parseGroupAccumulatorsPage,
    )

    fun watchList(groupId: String, language: String) = listFirstPage(groupId, language).watch()

    /** Any page from the network, as Flutter's paged list reads them. */
    suspend fun list(groupId: String, language: String, skip: Int, limit: Int) =
        outcome("Failed to load group accumulators") { parseGroupAccumulatorsPage(remote.list(groupId, skip, limit, language)) }

    fun detail(accumulatorId: String, language: String) = userResource(
        "group_accumulator",
        language,
        listOf(accumulatorId),
        "Failed to load group accumulator",
        fetch = { remote.detail(accumulatorId, language) },
        parse = ::parseGroupAccumulatorDetail,
    )

    fun watchDetail(accumulatorId: String, language: String): Flow<Outcome<GroupAccumulatorDetail>> = detail(accumulatorId, language).watch()

    suspend fun refreshDetail(accumulatorId: String, language: String) = detail(accumulatorId, language).refresh()

    suspend fun join(accumulatorId: String) = outcome("Failed to join group accumulator") { remote.join(accumulatorId) }

    /** Ends the accumulation (an admin action). */
    suspend fun delete(accumulatorId: String) = outcome("Failed to end group accumulator session") { remote.delete(accumulatorId) }

    /** Each ranking has its own stored first page. */
    private fun members(accumulatorId: String, sortBy: GroupAccumulatorMemberSort) = userResource(
        "group_accumulator_members",
        "",
        listOf(accumulatorId, sortBy.name.lowercase()),
        "Failed to load group accumulator members",
        fetch = { remote.members(accumulatorId, skip = 0, limit = FIRST_PAGE_LIMIT, sortBy = sortBy) },
        parse = ::parseGroupAccumulatorMembersPage,
    )

    suspend fun readStoredMembers(accumulatorId: String, sortBy: GroupAccumulatorMemberSort): GroupAccumulatorMembersPage? =
        members(accumulatorId, sortBy).read()

    /** The first page of [FIRST_PAGE_LIMIT] refreshes the stored one; other pages come from the network. */
    suspend fun members(accumulatorId: String, skip: Int, limit: Int, sortBy: GroupAccumulatorMemberSort): Outcome<GroupAccumulatorMembersPage> =
        if (skip == 0 && limit == FIRST_PAGE_LIMIT) {
            members(accumulatorId, sortBy).refresh()
        } else {
            outcome("Failed to load group accumulator members") {
                parseGroupAccumulatorMembersPage(remote.members(accumulatorId, skip, limit, sortBy))
            }
        }

    private fun <T : Any> userResource(
        screen: String,
        language: String,
        params: List<String>,
        failureMessage: String,
        fetch: suspend () -> JsonElement,
        parse: (JsonObject) -> T,
    ) = CachedResource(
        store = store,
        key = ScreenCacheKey.user(screen, currentUserId(), language, params = params),
        fetchJson = fetch,
        fromJson = { parse(it.jsonObject) },
        failureMessage = failureMessage,
    )

    companion object {
        /** The size of every stored first page; ask for later pages from `skip = page size`. */
        const val FIRST_PAGE_LIMIT = 20
    }
}
