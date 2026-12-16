package org.pecha.app.core.timer

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.ValidationFailure
import org.pecha.app.core.error.outcome
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/** The page of timers every timer screen reads. */
const val TIMERS_PAGE_LIMIT = 100

/** [ValidationFailure.code] when another of the user's timers has the same setup. */
const val TIMER_DUPLICATE_SETUP = "timer_duplicate_setup"

/**
 * Preset and user timers, stored first, and the queue of finished sessions
 * the server has not recorded. Ported from Flutter `TimersRepository`
 * (WeBuddhist-app d3a07e671).
 *
 * After a create, edit or delete the server has committed, so nothing after
 * it may report a failure (a retry would make a second timer or target a
 * gone one): the stored list is patched, then fetched again, both best
 * effort. A finished session is queued in Room first and sent; one that
 * fails stays queued and is sent before the next.
 */
class TimersRepository(
    private val remote: TimersRemote,
    private val store: ScreenCacheStore,
    private val pendingStops: PendingTimerStopDao,
    private val currentUserId: () -> String?,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    /** One flush at a time, so a stop is never sent twice. */
    private val flushing = Mutex()

    private fun userId(): String? = currentUserId()?.ifEmpty { null }

    private fun notSignedIn() = Outcome.Error(AuthenticationFailure("Not authenticated"))

    private fun key(userId: String, skip: Int, limit: Int) =
        ScreenCacheKey.user("preset_timers", userId, "all", params = listOf(skip.toString(), limit.toString()))

    /** A stored page of timers; null signed out (the timer screen needs an account). */
    fun presetTimers(skip: Int = 0, limit: Int = TIMERS_PAGE_LIMIT): CachedResource<List<PresetTimer>>? {
        val userId = userId() ?: return null
        return CachedResource(
            store = store,
            key = key(userId, skip, limit),
            fetchJson = { remote.timersJson(skip, limit) },
            fromJson = ::timersOf,
            failureMessage = "Failed to get preset timers",
        )
    }

    fun watchPresetTimers(skip: Int = 0, limit: Int = TIMERS_PAGE_LIMIT): Flow<Outcome<List<PresetTimer>>> =
        presetTimers(skip, limit)?.watch() ?: flowOf(notSignedIn())

    suspend fun refreshPresetTimers(skip: Int = 0, limit: Int = TIMERS_PAGE_LIMIT): Outcome<List<PresetTimer>> =
        presetTimers(skip, limit)?.refresh() ?: notSignedIn()

    suspend fun createUserTimer(name: String, description: String, durationMs: Int, ambientSoundId: String?): Outcome<PresetTimer> {
        val userId = userId() ?: return notSignedIn()
        duplicateSetup(userId, PresetTimer("", name, durationMs, type = PRESET_TIMER_TYPE_USER_CREATED, description = description, ambientSoundId = ambientSoundId))
            ?.let { return Outcome.Error(it) }
        val created = when (val sent = outcome("Failed to create timer") { remote.createUserTimer(name, description, durationMs, ambientSoundId) }) {
            is Outcome.Error -> return sent
            is Outcome.Success -> sent.value
        }
        patchFirstPage(userId) { upsert(it, created) }
        return Outcome.Success(PresetTimer.fromJson(created))
    }

    suspend fun updateUserTimer(timerId: String, name: String, description: String, durationMs: Int, ambientSoundId: String?): Outcome<PresetTimer> {
        val userId = userId() ?: return notSignedIn()
        duplicateSetup(userId, PresetTimer(timerId, name, durationMs, type = PRESET_TIMER_TYPE_USER_CREATED, description = description, ambientSoundId = ambientSoundId))
            ?.let { return Outcome.Error(it) }
        val updated = when (val sent = outcome("Failed to update timer") { remote.updateUserTimer(timerId, name, description, durationMs, ambientSoundId) }) {
            is Outcome.Error -> return sent
            is Outcome.Success -> sent.value
        }
        patchFirstPage(userId) { upsert(it, updated) }
        return Outcome.Success(PresetTimer.fromJson(updated))
    }

    suspend fun deleteUserTimer(timerId: String): Outcome<Unit> {
        val userId = userId() ?: return notSignedIn()
        val deleted = outcome("Failed to delete timer") { remote.deleteUserTimer(timerId) }
        if (deleted is Outcome.Error) return deleted
        // Flutter drops it from every stored page; only the first page is ever read.
        patchFirstPage(userId) { rows -> rows.filterNot { it.string("id") == timerId } }
        return Outcome.Success(Unit)
    }

    /**
     * Records a finished session: queued first, then sent with any older
     * ones. A failure to send is not the caller's: the session stays queued
     * and success is returned, as in Flutter.
     */
    suspend fun stopUserTimer(timerId: String, durationMs: Int): Outcome<Unit> {
        val userId = userId() ?: return notSignedIn()
        return outcome("Failed to stop timer") {
            pendingStops.insert(PendingTimerStopRow(userId = userId, timerId = timerId, durationMs = durationMs, createdAtMs = nowMs()))
            flushPendingTimerStops()
        }
    }

    /**
     * Sends the account's queued sessions, oldest first. One the server
     * answers 404 for is dropped, as no retry can succeed; any other failure
     * stops here, to try again at the next flush.
     */
    suspend fun flushPendingTimerStops() {
        val userId = userId() ?: return
        flushing.withLock {
            for (stop in pendingStops.forUser(userId)) {
                try {
                    remote.stopUserTimer(stop.timerId, stop.durationMs)
                    pendingStops.delete(stop.id)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: NotFoundException) {
                    pendingStops.delete(stop.id)
                } catch (e: Exception) {
                    Log.w(TAG, "Timer stop not sent; retrying later: ${e.javaClass.simpleName}")
                    return
                }
            }
        }
    }

    /** Fetched each time the picker opens: the links expire. */
    suspend fun ambientSounds(): Outcome<List<AmbientSound>> = outcome("Failed to load ambient sounds") { remote.ambientSounds() }

    /**
     * Blocks saving a timer with the same setup as another of the user's
     * timers in the stored first page. An edit that keeps the timer's own
     * setup is never blocked, so timers duplicated before the rule can still
     * be renamed or saved. With nothing stored the save goes through.
     */
    private suspend fun duplicateSetup(userId: String, timer: PresetTimer): ValidationFailure? {
        val stored = store.read(key(userId, 0, TIMERS_PAGE_LIMIT)) ?: return null
        val userTimers = runCatching { timersOf(Json.parseToJsonElement(stored)) }.getOrNull().orEmpty().filter { it.isUserCreated }
        if (userTimers.any { it.id == timer.id && it.sameSetup(timer) }) return null
        if (userTimers.none { it.id != timer.id && it.sameSetup(timer) }) return null
        return ValidationFailure("A timer with this duration, sound, and title already exists.", code = TIMER_DUPLICATE_SETUP)
    }

    /** Edits the stored first page's rows (nothing when none is stored), then fetches it again. Neither may fail the write. */
    private suspend fun patchFirstPage(userId: String, change: (List<JsonObject>) -> List<JsonObject>) {
        store.update(key(userId, 0, TIMERS_PAGE_LIMIT)) { raw ->
            runCatching {
                val page = Json.parseToJsonElement(raw).jsonObject
                JsonObject(page + ("timers" to JsonArray(change(page.objects("timers"))))).toString()
            }.getOrNull()
        }
        refreshPresetTimers()
    }

    private companion object {
        const val TAG = "TimersRepository"

        fun timersOf(json: JsonElement): List<PresetTimer> = json.jsonObject.objects("timers").map(PresetTimer::fromJson)

        /** Replaces the row with the same id in place, so an edited card keeps its place; else adds it at the end. */
        fun upsert(rows: List<JsonObject>, row: JsonObject): List<JsonObject> {
            val id = row.string("id")
            val index = rows.indexOfFirst { it.string("id") == id }
            return if (index == -1) rows + row else rows.toMutableList().apply { set(index, row) }
        }
    }
}
