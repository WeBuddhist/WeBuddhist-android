package org.pecha.app.core.mala

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.outcome

/**
 * The mala catalogue, stored first, and the user's counts. Ported from
 * Flutter `MalaRepositoryImpl` and the seed of `MalaCounterNotifier`
 * (WeBuddhist-app d3a07e671).
 *
 * The catalogue is stored per account and language, since each row carries
 * the user's last use and the list follows their saved traditions. A search
 * or a signed-out read is never stored. Counts are written to Room first and
 * sent by [MalaSyncEngine].
 */
class MalaRepository(
    private val remote: MalaRemote,
    private val store: ScreenCacheStore,
    private val counts: MalaCountStore,
    private val currentUserId: () -> String?,
) {
    private fun userId(): String? = currentUserId()?.ifEmpty { null }

    // The catalogue

    /** The stored catalogue; null signed out, which has none. */
    fun catalogue(language: String): CachedResource<PresetsPage>? {
        val userId = userId() ?: return null
        return CachedResource(
            store = store,
            key = ScreenCacheKey.user("mala_catalogue", userId, language),
            fetchJson = { remote.presetsJson(language = language) },
            fromJson = { PresetsPage.fromJson(it.jsonObject) },
            failureMessage = "Failed to load catalogue",
        )
    }

    /** The stored catalogue, then the server's; signed out, the server's only. */
    fun watchCatalogue(language: String): Flow<Outcome<PresetsPage>> =
        catalogue(language)?.watch() ?: kotlinx.coroutines.flow.flow { emit(presets(language)) }

    /** Fetches and stores the catalogue again; for when the mala screen opens. */
    suspend fun refreshCatalogue(language: String): Outcome<PresetsPage> = catalogue(language)?.refresh() ?: presets(language)

    /** From the network, never stored: a search, recitation presets, or every tradition. */
    suspend fun presets(
        language: String,
        search: String? = null,
        includeRecitations: Boolean = false,
        allTraditions: Boolean = false,
    ): Outcome<PresetsPage> = outcome("Failed to load catalogue") {
        PresetsPage.fromJson(remote.presetsJson(language, search, includeRecitations, allTraditions))
    }

    // Space accumulations of a preset

    /** The space accumulations the user joined that count [presetId], stored first. */
    fun joinedAccumulatorGroups(presetId: String, language: String?) = CachedResource(
        store = store,
        key = ScreenCacheKey.user("joined_accumulator_groups", userId(), language ?: "all", params = listOf(presetId)),
        fetchJson = { remote.accumulatorGroupsJson(presetId, joinedOnly = true, language = language) },
        fromJson = { AccumulatorGroup.listOf(it.jsonObject) },
        failureMessage = "Failed to load accumulator groups",
    )

    fun watchJoinedAccumulatorGroups(presetId: String, language: String?) = joinedAccumulatorGroups(presetId, language).watch()

    suspend fun refreshJoinedAccumulatorGroups(presetId: String, language: String?) = joinedAccumulatorGroups(presetId, language).refresh()

    // The user's counts

    /** The user's count on [presetId] from the server: zero when they have no accumulator yet. */
    suspend fun detail(presetId: String): Outcome<MalaCount> = outcome("Failed to load accumulator detail") {
        remote.accumulatorDetail(presetId)?.let(MalaCount::fromDetail) ?: MalaCount(total = 0)
    }

    /**
     * Merges the server's count into the stored one (see
     * [MalaCountRow.withDetail]) and returns the result. Offline or failed,
     * the stored count is returned as it is, so counting can go on; the
     * error is in [SeedResult.failure]. When the result is dirty the caller
     * asks [MalaSyncEngine.flush] to send it.
     */
    suspend fun seed(presetId: String, beadImageUrl: String? = null): Outcome<SeedResult> {
        val userId = userId() ?: return Outcome.Error(AuthenticationFailure("Sign in to count"))
        return try {
            val detail = remote.accumulatorDetail(presetId)?.let(MalaCount::fromDetail) ?: MalaCount(total = 0)
            val row = counts.edit(userId, presetId) { stored ->
                stored.withDetail(detail).let { if (it.beadImageUrl == null && beadImageUrl != null) it.copy(beadImageUrl = beadImageUrl) else it }
            }
            Outcome.Success(SeedResult(row))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val stored = counts.edit(userId, presetId) { if (it.beadImageUrl == null && beadImageUrl != null) it.copy(beadImageUrl = beadImageUrl) else it }
            Outcome.Success(SeedResult(stored, failure = ExceptionMapper.map(e, "Failed to load accumulator detail")))
        }
    }

    /** The stored count on [presetId]; zero signed out. */
    fun observeCount(presetId: String): Flow<MalaCountRow> =
        userId()?.let { counts.observe(it, presetId) } ?: flowOf(MalaCountRow("", presetId))

    /** Adds [beads] to the count, for the engine to send. Null signed out, when nothing is counted. */
    suspend fun count(presetId: String, beads: Int = 1): MalaCountRow? = userId()?.let { counts.add(it, presetId, beads) }

    fun observeGroupCount(groupAccumulatorId: String): Flow<GroupMalaCountRow> =
        userId()?.let { counts.observeGroup(it, groupAccumulatorId) } ?: flowOf(GroupMalaCountRow("", groupAccumulatorId))

    suspend fun countInGroup(groupAccumulatorId: String, beads: Int = 1): GroupMalaCountRow? =
        userId()?.let { counts.addGroup(it, groupAccumulatorId, beads) }

    /** Deletes the account's fully sent counts, for shared phones; unsent ones stay. */
    suspend fun pruneSynced() {
        userId()?.let { counts.pruneSynced(it) }
    }
}

/** A count after the screen opened; [failure] when the server could not be read and the stored count is shown. */
data class SeedResult(val count: MalaCountRow, val failure: org.pecha.app.core.error.Failure? = null)
