package org.pecha.app.core.plans

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.AuthenticationException
import org.pecha.app.core.error.AuthenticationFailure
import org.pecha.app.core.error.AuthorizationException
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.NetworkException
import org.pecha.app.core.error.NotFoundException
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.error.RateLimitException
import org.pecha.app.core.error.ValidationException
import org.pecha.app.core.json.objects

/**
 * Series, stored first, and the user's series enrolments. Ported from
 * Flutter `SeriesRepository` (WeBuddhist-app d3a07e671).
 *
 * A personal enrolment is queued in Room and shown as enrolled at once; one
 * sent offline stays queued and is sent again before the enrolments are next
 * fetched. One the server will never accept (gone, refused, invalid) is
 * dropped and the series shows as not enrolled again. Space enrolments are
 * sent at once and never queued.
 */
class SeriesRepository(
    private val remote: SeriesRemote,
    private val store: ScreenCacheStore,
    private val pending: PendingSeriesEnrollmentDao,
    private val currentUserId: () -> String?,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    /**
     * Series the server answered 404 for, by language and id. A stale
     * enrolment can name a deleted series; without this every screen that
     * resolves enrolled series would ask for it again.
     */
    private val missing: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Every edit of the stored enrolments goes through it, so two cannot interleave. */
    private val enrollmentEdits = Mutex()

    private fun userId(): String? = currentUserId()?.ifEmpty { null }

    // Series

    fun featured(language: String, limit: Int = 10) = CachedResource(
        store = store,
        key = ScreenCacheKey.public("featured_series", language, params = listOf("$limit")),
        fetchJson = { remote.featured(language, limit) },
        fromJson = { json -> json.jsonObject.objects("series").mapNotNull { Series.fromJson(it, language) } },
        failureMessage = "Failed to load featured series",
    )

    fun watchFeatured(language: String, limit: Int = 10): Flow<Outcome<List<Series>>> = featured(language, limit).watch()

    suspend fun refreshFeatured(language: String, limit: Int = 10) = featured(language, limit).refresh()

    /** The server's default page of series, as Flutter's series list reads it. */
    fun seriesList(language: String) = CachedResource(
        store = store,
        key = ScreenCacheKey.public("series_list", language),
        fetchJson = { remote.seriesList(language) },
        fromJson = { json -> json.jsonObject.objects("series").mapNotNull { Series.fromJson(it, language) } },
        failureMessage = "Failed to load series",
    )

    fun watchSeriesList(language: String): Flow<Outcome<List<Series>>> = seriesList(language).watch()

    suspend fun refreshSeriesList(language: String) = seriesList(language).refresh()

    /** A page for search and endless lists: from the network, not stored. */
    suspend fun seriesPage(query: SeriesQuery): Outcome<SeriesPage> = try {
        Outcome.Success(SeriesPage.fromJson(remote.seriesPage(query), query.language, query))
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Outcome.Error(ExceptionMapper.map(e, "Failed to load series"))
    }

    fun series(seriesId: String, language: String): CachedResource<Series> {
        val missingKey = "$language|$seriesId"
        return CachedResource(
            store = store,
            key = ScreenCacheKey.public("series", language, params = listOf(seriesId)),
            fetchJson = {
                if (missingKey in missing) throw NotFoundException("Series with id '$seriesId' not found")
                try {
                    remote.seriesById(seriesId, language)
                } catch (e: NotFoundException) {
                    missing += missingKey
                    throw e
                }
            },
            fromJson = { requireNotNull(Series.fromJson(it.jsonObject, language)) },
            failureMessage = "Failed to load series",
        )
    }

    /**
     * Stored first, then the server's, then later writes. A stored copy
     * whose plans have not loaded yet ([Series.isPlansPayloadPending]) is
     * not shown: the screen waits for the detail, or its failure.
     */
    fun watchSeries(seriesId: String, language: String): Flow<Outcome<Series>> = channelFlow {
        val resource = series(seriesId, language)
        val shown = resource.read()?.takeUnless { it.isPlansPayloadPending }
        var last: Series? = shown
        if (shown != null) send(Outcome.Success(shown))
        when (val fetched = resource.refresh()) {
            is Outcome.Success -> if (fetched.value != last) {
                last = fetched.value
                send(fetched)
            }
            is Outcome.Error -> if (shown == null) send(fetched)
        }
        resource.stored().collect { value ->
            // A later write can be a list response's copy, plans still to load: never shown, as above.
            if (value.isPlansPayloadPending) return@collect
            if (value != last) {
                last = value
                send(Outcome.Success(value))
            }
        }
    }

    suspend fun refreshSeries(seriesId: String, language: String) = series(seriesId, language).refresh()

    // Enrolments

    private fun enrollmentsKey(userId: String) = ScreenCacheKey.user("series_enrollments", userId, "all")

    /** The ids of the series the user is in, queued ones included; null when signed out. Fetching first sends the queue. */
    fun enrollments(): CachedResource<Set<String>>? {
        val userId = userId() ?: return null
        return CachedResource(
            store = store,
            key = enrollmentsKey(userId),
            fetchJson = {
                flushPendingEnrollments()
                idsJson(remote.enrolledSeriesIds() + pending.pending(userId))
            },
            fromJson = ::idsOf,
            failureMessage = "Failed to load user series enrollments",
        )
    }

    fun watchEnrollments(): Flow<Outcome<Set<String>>> = enrollments()?.watch() ?: flowOf(SIGNED_OUT)

    suspend fun refreshEnrollments(): Outcome<Set<String>> = enrollments()?.refresh() ?: SIGNED_OUT

    /**
     * Enrols the user, or with [groupId] the user through that space.
     * Personal: queued and shown at once; offline it stays queued and this
     * answers success. Space: sent at once, failing offline.
     */
    suspend fun enroll(seriesId: String, groupId: String? = null): Outcome<Unit> {
        val userId = userId() ?: return SIGNED_OUT
        val wasEnrolled = storedEnrollments(userId)?.contains(seriesId) ?: false

        if (!groupId.isNullOrEmpty()) {
            try {
                remote.enroll(seriesId, groupId)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                // Nothing was written, so a queued personal enrolment stays as it was.
                return failure(e)
            }
            // The server has it now, so a queued personal one has nothing left to do.
            pending.delete(userId, seriesId)
            editEnrollments(userId) { it.orEmpty() + seriesId }
            return Outcome.Success(Unit)
        }

        val wasPending = seriesId in pending.pending(userId)
        pending.insert(PendingSeriesEnrollmentRow(userId, seriesId, nowMs()))
        editEnrollments(userId) { it.orEmpty() + seriesId }
        return try {
            remote.enroll(seriesId)
            pending.delete(userId, seriesId)
            Outcome.Success(Unit)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            when {
                // Offline: keep it queued and send it again later.
                e is NetworkException -> Outcome.Success(Unit)
                // A temporary error keeps an enrolment that was already waiting.
                wasPending && !isPermanentRejection(e) -> failure(e)
                else -> {
                    discard(userId, seriesId, keepEnrolled = wasEnrolled && !wasPending)
                    failure(e)
                }
            }
        }
    }

    /**
     * Sends the queued enrolments. Offline, signed out or rate limited stops
     * and keeps them all; a series the server will never accept is dropped;
     * a server error keeps that one and goes on to the next. Never throws.
     */
    suspend fun flushPendingEnrollments() {
        val userId = userId() ?: return
        for (seriesId in pending.pending(userId)) {
            try {
                remote.enroll(seriesId)
                pending.delete(userId, seriesId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NetworkException) {
                return
            } catch (e: AuthenticationException) {
                return
            } catch (e: RateLimitException) {
                return
            } catch (e: Exception) {
                if (isPermanentRejection(e)) discard(userId, seriesId)
            }
        }
    }

    /** Takes [seriesId] off the queue and, unless [keepEnrolled], off the shown enrolments. */
    private suspend fun discard(userId: String, seriesId: String, keepEnrolled: Boolean = false) {
        pending.delete(userId, seriesId)
        if (keepEnrolled) return
        editEnrollments(userId) { current -> current?.takeIf { seriesId in it }?.minus(seriesId) }
    }

    private suspend fun storedEnrollments(userId: String): Set<String>? =
        store.read(enrollmentsKey(userId))?.let { raw -> runCatching { idsOf(Json.parseToJsonElement(raw)) }.getOrNull() }

    /** Writes [edit] of the stored ids; null leaves them as they are. */
    private suspend fun editEnrollments(userId: String, edit: (Set<String>?) -> Set<String>?) = enrollmentEdits.withLock {
        val updated = edit(storedEnrollments(userId)) ?: return@withLock
        store.save(enrollmentsKey(userId), idsJson(updated).toString())
    }

    private fun failure(e: Exception) = Outcome.Error(ExceptionMapper.map(e, "Failed to enroll in series"))

    private companion object {
        val SIGNED_OUT = Outcome.Error(AuthenticationFailure("Not authenticated"))

        /** The server will never accept this enrolment, so retrying is pointless. */
        fun isPermanentRejection(e: Exception) = e is NotFoundException || e is ValidationException || e is AuthorizationException

        fun idsJson(ids: Set<String>) = JsonArray(ids.sorted().map(::JsonPrimitive))

        fun idsOf(json: JsonElement): Set<String> =
            (json as JsonArray).mapNotNullTo(LinkedHashSet()) { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
    }
}
