package org.pecha.app.core.cache

import android.util.Log
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Last-known-good JSON per screen key, on disk; no expiry. A disk error
 * reads as a miss, so the screen falls back to the network. Ported from
 * Flutter `ScreenCacheStore`.
 */
class ScreenCacheStore(
    private val dao: ScreenCacheDao,
    /** Where a shared fetch runs: it finishes and is stored even if the screen that asked has gone. */
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lastStamp = AtomicLong()

    @Volatile private var stampSeeded = false
    private val inFlight = HashMap<String, Deferred<Result<String>>>()
    private val fresh = MutableSharedFlow<Pair<String, String>>(extraBufferCapacity = 64)

    /** Every write takes it, so [update]'s read and write cannot have another save between them. */
    private val writes = Mutex()

    suspend fun read(key: String): String? = disk("read $key") {
        dao.json(key)?.also { dao.touch(key, stamp()) }
    }

    /**
     * Writes only when the payload differs, so watchers see real changes.
     * True when it wrote; false when nothing changed or the disk failed.
     */
    suspend fun save(key: String, json: String): Boolean = disk("save $key") { writes.withLock { write(key, json) } } ?: false

    /**
     * Replaces the stored JSON for [key] with [transform] of it, with no
     * other write in between. Nothing happens when there is no entry or
     * [transform] returns null. True when it wrote; false on a disk error.
     */
    suspend fun update(key: String, transform: (String) -> String?): Boolean = disk("update $key") {
        writes.withLock {
            val updated = dao.json(key)?.let(transform)
            updated != null && write(key, updated)
        }
    } ?: false

    private suspend fun write(key: String, json: String): Boolean {
        if (dao.json(key) == json) return false
        val group = groupOf(key)
        dao.upsert(ScreenCacheRow(key, group, json, stamp()))
        if (group != null) {
            val limit = GROUP_LIMITS[group.substringAfterLast(':')] ?: DEFAULT_GROUP_LIMIT
            disk("evict $group") {
                val stale = dao.keysNewestFirst(group).drop(limit)
                if (stale.isNotEmpty()) dao.delete(stale)
            }
        }
        return true
    }

    suspend fun remove(key: String) {
        disk("remove $key") { dao.delete(listOf(key)) }
    }

    /** The stored JSON now and after every change (null when there is none). */
    fun observe(key: String): Flow<String?> = dao.observeJson(key)

    /** Every payload [revalidate] fetched for [key], stored or not. */
    fun fresh(key: String): Flow<String> = fresh.filter { it.first == key }.map { it.second }

    /** Fetches, stores and returns the JSON; concurrent callers share one fetch. */
    suspend fun revalidate(key: String, fetchJson: suspend () -> String): String {
        val fetch = synchronized(inFlight) {
            inFlight[key] ?: scope.async(start = CoroutineStart.LAZY) {
                runCatching {
                    val json = fetchJson()
                    // A full disk must not turn a good response into a load error: save catches it.
                    save(key, json)
                    fresh.emit(key to json)
                    json
                }
            }.also { deferred ->
                inFlight[key] = deferred
                deferred.invokeOnCompletion { synchronized(inFlight) { if (inFlight[key] === deferred) inFlight.remove(key) } }
            }
        }
        fetch.start()
        return fetch.await().getOrThrow()
    }

    /**
     * Strictly increasing, so two writes in the same millisecond keep their
     * order; starts past the newest stored stamp, so a clock set back does
     * not make new rows look older than old ones.
     */
    private suspend fun stamp(): Long {
        if (!stampSeeded) {
            val newest = disk("read the newest stamp") { dao.newestUsedAt() } ?: 0L
            lastStamp.updateAndGet { maxOf(it, newest) }
            stampSeeded = true
        }
        return lastStamp.updateAndGet { maxOf(it + 1, now()) }
    }

    private suspend fun <T> disk(what: String, block: suspend () -> T): T? = try {
        block()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Screen cache could not $what: $e")
        null
    }

    companion object {
        private const val TAG = "ScreenCache"

        const val SCHEMA_VERSION = 1
        const val VERSION_PREFIX = "v$SCHEMA_VERSION:"

        /** Entries kept per key group (one language and user of one screen). */
        const val DEFAULT_GROUP_LIMIT = 200
        val GROUP_LIMITS = mapOf(
            "text_details" to 50,
            // Accumulation cards store a detail each to show their total, in the
            // group the accumulation pages use. Room for both.
            "group_accumulator" to 600,
        )

        /** `v1:p:<lang>:<screen>` or `v1:u:<user>:<lang>:<screen>`; null for other keys. */
        fun groupOf(key: String): String? {
            val parts = key.split(':')
            if (parts.size < 4) return null
            val length = if (parts[1] == "u") 5 else 4
            if (parts.size < length) return null
            return parts.take(length).joinToString(":")
        }
    }
}

/** `v1:p:<lang>:<screen>[:v<n>][:<params>]` or `v1:u:<user>:<lang>:<screen>...`. Ported from Flutter `ScreenCacheKey`. */
object ScreenCacheKey {
    const val ANONYMOUS = "anon"

    fun public(screen: String, language: String, version: Int = 1, params: List<String> = emptyList()) =
        join(listOf("p", language, screen), version, params)

    /** Kept per account; no user id (a guest) is [ANONYMOUS]. */
    fun user(screen: String, userId: String?, language: String, version: Int = 1, params: List<String> = emptyList()) =
        join(listOf("u", userId?.ifEmpty { null } ?: ANONYMOUS, language, screen), version, params)

    private fun join(parts: List<String>, version: Int, params: List<String>): String = buildList {
        add(ScreenCacheStore.VERSION_PREFIX + parts.joinToString(":"))
        if (version > 1) add("v$version")
        addAll(params)
    }.joinToString(":")
}
