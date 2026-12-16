package org.pecha.app.core.cache

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import org.pecha.app.core.error.CacheException
import org.pecha.app.core.error.ExceptionMapper
import org.pecha.app.core.error.Outcome

/**
 * One screen's data, stored copy first: [watch] shows what is on disk at
 * once, fetches in the background and updates only when the data changed.
 * The stored row is the source of truth; the network only writes into it.
 * Ported from Flutter `ScreenCacheSource`.
 */
class CachedResource<T : Any>(
    val store: ScreenCacheStore,
    val key: String,
    /** The response as JSON. Must bypass the HTTP cache (`RequestFlags(noCache = true)`). */
    private val fetchJson: suspend () -> JsonElement,
    /** Throws when the JSON is not what the screen needs. */
    private val fromJson: (JsonElement) -> T,
    private val failureMessage: String,
) {
    /** The stored value, or null; an unreadable row is dropped. */
    suspend fun read(): T? = decode(store.read(key))

    /**
     * The stored value now and after every change, without fetching. Reads
     * the JSON the store emits: [read] marks the row as used, which is a
     * write, so calling it on every change would never settle.
     */
    fun stored(): Flow<T> = store.observe(key).filterNotNull().distinctUntilChanged().mapNotNull { decode(it) }

    /**
     * The stored value, then the fetched one if it changed, then later
     * writes from anywhere. A failed fetch is an [Outcome.Error] only when
     * nothing was stored; otherwise the stored value stays, silently.
     */
    fun watch(): Flow<Outcome<T>> = channelFlow {
        val lock = Mutex()
        var lastRaw: String? = null

        suspend fun deliver(raw: String) = lock.withLock {
            if (raw == lastRaw) return@withLock
            lastRaw = raw
            decode(raw)?.let { send(Outcome.Success(it)) }
        }

        val storedRaw = store.read(key)
        val stored = decode(storedRaw)
        if (stored != null) {
            lastRaw = storedRaw
            send(Outcome.Success(stored))
        }
        // Undispatched so both are listening before the fetch below can land.
        launch(start = CoroutineStart.UNDISPATCHED) { store.observe(key).filterNotNull().collect { deliver(it) } }
        // A fetch the store could not keep still reaches the screen.
        launch(start = CoroutineStart.UNDISPATCHED) { store.fresh(key).collect { deliver(it) } }
        try {
            deliver(store.revalidate(key, ::fetchEncoded))
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "Revalidate failed for $key: $e")
            if (stored == null) send(Outcome.Error(ExceptionMapper.map(e, failureMessage)))
        }
    }

    /** Pull-to-refresh: an open [watch] also gets the change. */
    suspend fun refresh(): Outcome<T> = try {
        val value = decode(store.revalidate(key, ::fetchEncoded))
        if (value == null) Outcome.Error(ExceptionMapper.map(CacheException("Unreadable response"), failureMessage)) else Outcome.Success(value)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Outcome.Error(ExceptionMapper.map(e, failureMessage))
    }

    /** A response the model cannot read is a failed fetch, not a stored entry. */
    private suspend fun fetchEncoded(): String {
        val raw = json.encodeToString(JsonElement.serializer(), fetchJson())
        try {
            fromJson(json.parseToJsonElement(raw))
        } catch (e: Exception) {
            Log.w(TAG, "Unreadable response for $key: $e")
            throw CacheException("Unreadable response")
        }
        return raw
    }

    private suspend fun decode(raw: String?): T? {
        if (raw == null) return null
        return try {
            fromJson(json.parseToJsonElement(raw))
        } catch (e: Exception) {
            Log.w(TAG, "Dropping unreadable cache entry $key: $e")
            store.remove(key)
            null
        }
    }

    private companion object {
        const val TAG = "ScreenCache"
        val json = Json
    }
}
