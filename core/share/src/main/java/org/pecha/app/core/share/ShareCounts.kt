package org.pecha.app.core.share

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Share counts learned this session, shared by every place an item shows.
 * Kept apart from the items: screens hold their own copies of a post, and
 * writing one of those back would undo a newer count. Ported from Flutter
 * `ShareCountsNotifier` (`share_counts_provider.dart`).
 *
 * - A share shows at once (+1 on the known count) and is undone if the
 *   request fails; counts from the server never go down.
 * - Shares of one item go out one at a time, so a reply never includes a
 *   share still counted as pending.
 * - A read that started before a share is ignored.
 *
 * Not thread-safe: call it from [scope]'s single thread (the main thread
 * in the app).
 */
class ShareCounts(private val service: ShareCountService, private val scope: CoroutineScope) {
    data class Key(val surface: ShareSurface, val contentId: String)

    private val _counts = MutableStateFlow<Map<Key, Int>>(emptyMap())

    /** The count to show per item, once one is known. */
    val counts: StateFlow<Map<Key, Int>> = _counts.asStateFlow()

    /** Highest count known from the server, per item. */
    private val confirmed = mutableMapOf<Key, Int>()

    /** Shares not yet answered, sent or waiting their turn. */
    private val pending = mutableMapOf<Key, Int>()

    /** Highest count fetched while a share was pending; confirmed once none is. */
    private val held = mutableMapOf<Key, Int>()

    /** Bumped on every share, so a read that started earlier is ignored. */
    private val shareSeq = mutableMapOf<Key, Int>()

    /** The latest share per item; the next waits for it. */
    private val lastShare = mutableMapOf<Key, Job>()

    /** The read in flight per item, and the share it started after. */
    private val loading = mutableMapOf<Key, Pair<Int?, Job>>()

    /** Reads the count; a failure keeps the current one. Joins a read in flight unless a share began since. */
    fun load(surface: ShareSurface, contentId: String): Job {
        if (contentId.isEmpty()) return done()
        val key = Key(surface, contentId)
        val seq = shareSeq[key]
        loading[key]?.let { (startedAfter, job) -> if (startedAfter == seq && job.isActive) return job }
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val count = service.fetchCount(surface, contentId)
                if (count != null && seq == shareSeq[key] && key !in pending) {
                    confirm(key, count)
                    publish(key)
                }
            } finally {
                if (loading[key]?.second === job) loading.remove(key)
            }
        }
        loading[key] = seq to job
        job.start()
        return job
    }

    /**
     * Records a share that went out. Shown at once when the count is known,
     * from [base] (the item's own count) or earlier; undone if the request
     * fails.
     */
    fun recordShare(surface: ShareSurface, contentId: String, base: Int? = null, format: String? = null, channel: String? = null): Job {
        if (contentId.isEmpty()) return done()
        val key = Key(surface, contentId)
        // While a share is pending, a fresh base may already include it.
        val isFirst = key !in pending
        if (base != null && (isFirst || key !in confirmed)) confirm(key, base)
        shareSeq[key] = (shareSeq[key] ?: 0) + 1
        pending[key] = (pending[key] ?: 0) + 1
        publish(key)

        val after = lastShare[key]
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                after?.join()
                send(key, format, channel)
            } finally {
                if (lastShare[key] === job) lastShare.remove(key)
            }
        }
        lastShare[key] = job
        job.start()
        return job
    }

    private suspend fun send(key: Key, format: String?, channel: String?) {
        val count = service.trackShare(key.surface, key.contentId, format, channel)
        if (!scope.isActive) return
        val left = pending.getValue(key) - 1
        if (left == 0) pending.remove(key) else pending[key] = left
        if (count != null) confirm(key, count)
        if (left == 0) held.remove(key)?.let { confirm(key, it) }
        publish(key)
        // Unknown, or a timeout the server may still have counted. Not
        // waited for, so a slow read does not hold up the next share.
        if (count == null) load(key.surface, key.contentId)
    }

    /** Takes in counts that came with fetched items. One with a share pending is held until it settles. */
    fun observe(surface: ShareSurface, counts: Iterable<Pair<String, Int>>) {
        val changed = mutableMapOf<Key, Int>()
        for ((contentId, count) in counts) {
            val key = Key(surface, contentId)
            if (contentId.isEmpty() || count <= 0) continue
            if (key in pending) {
                held[key] = maxOf(held[key] ?: 0, count)
                continue
            }
            confirm(key, count)
            val known = confirmed.getValue(key)
            if (_counts.value[key] != known) changed[key] = known
        }
        if (changed.isNotEmpty()) _counts.value += changed
    }

    /** The count to draw for an item, or null when it is 0 or unknown. [base] is the count the item came with. Flutter `watchShareCount`. */
    fun countFor(surface: ShareSurface, contentId: String, base: Int = 0): Int? =
        shownCount(_counts.value[Key(surface, contentId)], base)

    private fun confirm(key: Key, count: Int) {
        confirmed[key] = maxOf(confirmed[key] ?: 0, count)
    }

    private fun publish(key: Key) {
        val known = confirmed[key] ?: return
        val shown = known + (pending[key] ?: 0)
        if (_counts.value[key] != shown) _counts.value += (key to shown)
    }

    private fun done(): Job = CompletableDeferred(Unit)

    companion object {
        /** The larger of [known] and [base], or null when that is 0. */
        fun shownCount(known: Int?, base: Int): Int? = maxOf(base, known ?: 0).takeIf { it > 0 }
    }
}
