package org.pecha.app.core.migration

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.core.content.edit
import coil3.SingletonImageLoader
import kotlin.coroutines.cancellation.CancellationException
import kotlin.io.encoding.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.error.NonFatals
import org.pecha.app.core.json.double
import org.pecha.app.core.json.int
import org.pecha.app.core.json.nonBlank
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.string
import org.pecha.app.core.mala.GroupMalaCountDao
import org.pecha.app.core.mala.GroupMalaCountRow
import org.pecha.app.core.mala.MalaCountDao
import org.pecha.app.core.mala.MalaCountRow
import org.pecha.app.core.plans.PendingPlanActionDao
import org.pecha.app.core.plans.PendingPlanActionRow
import org.pecha.app.core.plans.PendingPlanActionType
import org.pecha.app.core.plans.PendingSeriesEnrollmentDao
import org.pecha.app.core.plans.PendingSeriesEnrollmentRow
import org.pecha.app.core.timer.PendingTimerStopDao
import org.pecha.app.core.timer.PendingTimerStopRow

/** Where the data move-over keeps its progress. */
interface DataMigrationProgress {
    var done: Boolean
    var attempts: Int

    /** The parts already moved: a retry skips them, since the app may have sent and emptied those queues since. */
    var moved: Set<String>
}

class SharedPrefsDataMigrationProgress(context: Context) : DataMigrationProgress {
    private val prefs: SharedPreferences = context.applicationContext.getSharedPreferences("wb_migration", Context.MODE_PRIVATE)

    override var done: Boolean
        get() = prefs.getBoolean("flutter_data_done", false)
        set(value) { prefs.edit(commit = true) { putBoolean("flutter_data_done", value) } }

    override var attempts: Int
        get() = prefs.getInt("flutter_data_attempts", 0)
        set(value) { prefs.edit(commit = true) { putInt("flutter_data_attempts", value) } }

    override var moved: Set<String>
        get() = prefs.getStringSet("flutter_data_moved", null).orEmpty().toSet()
        set(value) { prefs.edit(commit = true) { putStringSet("flutter_data_moved", value) } }
}

/** Puts a picture the Flutter app kept into the image cache, under the URL it came from. */
fun interface BeadImageCache {
    fun put(url: String, bytes: ByteArray)
}

/**
 * Writes into Coil's disk cache (the app's one loader, `WbImageLoader`).
 * The metadata file is left empty: Coil 3 then serves the entry as it is,
 * without asking the network (`NetworkFetcher`), which is how the strand
 * draws offline. An entry already there is kept.
 */
class CoilBeadImageCache(private val context: Context) : BeadImageCache {
    override fun put(url: String, bytes: ByteArray) {
        val cache = SingletonImageLoader.get(context).diskCache ?: return
        cache.openSnapshot(url)?.use { return }
        val editor = cache.openEditor(url) ?: return
        try {
            cache.fileSystem.write(editor.data) { write(bytes) }
            cache.fileSystem.write(editor.metadata) {}
            editor.commit()
        } catch (e: Exception) {
            editor.abort()
            throw e
        }
    }
}

/**
 * Moves what the Flutter app recorded and had not sent yet into the native
 * stores, on the first launch after the update, before anyone is signed in
 * (it runs inside the session move-over, so no repository reads these
 * tables before it ends):
 *
 * - mala counts (`mala_counts`, `mala_group_counts`), each bead picture
 *   (`beadImageBase64`) into the image cache under its `beadImageUrl`;
 * - queued plan actions (`pending_plan_actions:<user>` in `plans_local_data`);
 * - queued series enrolments (`pending_series_enrollments:<user>` in
 *   `home_local_data`);
 * - queued timer stops (`pending_timer_stops:<user>` in `timers_local_data`).
 *
 * Every Flutter key already names its user by the same local id the native
 * app uses (`AuthService.localUserIdFor`), so every account's rows move,
 * not only the signed-in one's. Server copies (plan lists, the catalogue,
 * timer pages, routines) stay behind: the first launch fetches them again.
 *
 * A box that cannot be read is reported and skipped; the others still
 * move. Each part that moved is recorded, and if one failed, only the
 * parts not yet moved run again on the next launch, at most
 * [MAX_ATTEMPTS] times: by then the app may have sent and emptied what
 * moved, and moving it again would send it twice. Within a part, a count
 * already in Room and a queue that already has rows are left alone (a part
 * cut off before it was recorded), and an enrolment is kept once. The
 * Flutter files are never changed.
 */
class FlutterDataMigration(
    private val boxes: HiveBoxSource,
    private val malaCounts: MalaCountDao,
    private val groupCounts: GroupMalaCountDao,
    private val planActions: PendingPlanActionDao,
    private val seriesEnrollments: PendingSeriesEnrollmentDao,
    private val timerStops: PendingTimerStopDao,
    private val beadImages: BeadImageCache,
    private val progress: DataMigrationProgress,
    private val nonFatals: NonFatals = NonFatals.Log,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()

    @Volatile private var finished = false

    /** Never throws but for cancellation. */
    suspend fun runOnce() {
        if (finished) return
        lock.withLock {
            if (finished) return
            withContext(Dispatchers.IO) { run() }
            finished = true
        }
    }

    private suspend fun run() {
        if (progress.done) return
        val ok = listOf(
            step(MALA_BOX, "mala counts", ::moveMalaCounts),
            step(GROUP_MALA_BOX, "group mala counts", ::moveGroupCounts),
            step(PLANS_BOX, "plan actions", ::movePlanActions),
            step(HOME_BOX, "series enrolments", ::moveSeriesEnrollments),
            step(TIMERS_BOX, "timer stops", ::moveTimerStops),
        ).all { it }
        progress.attempts += 1
        if (ok || progress.attempts >= MAX_ATTEMPTS) {
            progress.done = true
            Log.i(TAG, "Flutter data move-over finished${if (ok) "" else " with boxes left behind"}")
        }
    }

    private suspend fun step(id: String, what: String, move: suspend () -> Unit): Boolean = try {
        if (id !in progress.moved) {
            move()
            progress.moved += id
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        nonFatals.record(e, "migration: move Flutter $what")
        false
    }

    private suspend fun moveMalaCounts() {
        val box = boxes.read(MALA_BOX) { !it.startsWith("catalogue:") } ?: return
        for ((key, raw) in box.strings) {
            val (userId, presetId) = userAndId(key) ?: continue
            val json = parseObject(raw) ?: continue
            if (malaCounts.count(userId, presetId) != null) continue
            val beadUrl = json.nonBlank("beadImageUrl")
            malaCounts.upsert(
                MalaCountRow(
                    userId = userId,
                    presetId = presetId,
                    total = json.int("total") ?: 0,
                    syncedTotal = json.int("syncedTotal") ?: 0,
                    totalCounted = json.int("totalCounted") ?: 0,
                    accumulatorId = json.nonBlank("accumulatorId"),
                    beadImageUrl = beadUrl,
                ),
            )
            val bead = json.string("beadImageBase64")
            if (beadUrl != null && !bead.isNullOrEmpty()) seedBead(beadUrl, bead)
        }
    }

    /** A picture that does not decode or write only costs a download later. */
    private fun seedBead(url: String, base64: String) {
        try {
            beadImages.put(url, Base64.decode(base64))
        } catch (e: Exception) {
            Log.w(TAG, "Bead picture not cached: ${e.javaClass.simpleName}")
        }
    }

    private suspend fun moveGroupCounts() {
        val box = boxes.read(GROUP_MALA_BOX) { true } ?: return
        for ((key, raw) in box.strings) {
            val (userId, groupId) = userAndId(key) ?: continue
            val json = parseObject(raw) ?: continue
            if (groupCounts.count(userId, groupId) != null) continue
            groupCounts.upsert(
                GroupMalaCountRow(
                    userId = userId,
                    groupAccumulatorId = groupId,
                    total = json.int("total") ?: 0,
                    syncedTotal = json.int("syncedTotal") ?: 0,
                ),
            )
        }
    }

    /** Oldest first, as Flutter queued them. An action naming nothing could never be sent, so it is dropped. */
    private suspend fun movePlanActions() {
        for ((userId, items) in queues(PLANS_BOX, PLAN_ACTIONS_PREFIX)) {
            if (planActions.pending(userId).isNotEmpty()) continue
            for (item in items.filterIsInstance<JsonObject>()) {
                val type = PendingPlanActionType.of(item.string("type"))
                val payload = item.obj("payload") ?: continue
                val target = payload.nonBlank(type.payloadKey) ?: continue
                planActions.insert(
                    PendingPlanActionRow(
                        userId = userId,
                        type = type.wire,
                        targetId = target,
                        createdAtMs = item.double("createdAtMs")?.toLong() ?: 0L,
                    ),
                )
            }
        }
    }

    /** Flutter keeps a set of ids, in the order they were added; created times keep that order here. */
    private suspend fun moveSeriesEnrollments() {
        val base = now()
        for ((userId, items) in queues(HOME_BOX, SERIES_PREFIX)) {
            items.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.ifEmpty { null } }
                .distinct()
                .forEachIndexed { index, seriesId ->
                    seriesEnrollments.insert(PendingSeriesEnrollmentRow(userId, seriesId, base + index))
                }
        }
    }

    private suspend fun moveTimerStops() {
        for ((userId, items) in queues(TIMERS_BOX, TIMER_STOPS_PREFIX)) {
            if (timerStops.forUser(userId).isNotEmpty()) continue
            for (item in items.filterIsInstance<JsonObject>()) {
                val timerId = item.nonBlank("timerId") ?: continue
                timerStops.insert(
                    PendingTimerStopRow(
                        userId = userId,
                        timerId = timerId,
                        durationMs = item.int("durationMs") ?: 0,
                        createdAtMs = item.double("createdAtMs")?.toLong() ?: 0L,
                    ),
                )
            }
        }
    }

    /** Each user's queue in [box] stored under `<prefix><userId>` as a JSON list. */
    private fun queues(box: String, prefix: String): List<Pair<String, JsonArray>> {
        val read = boxes.read(box) { it.startsWith(prefix) } ?: return emptyList()
        return read.strings.mapNotNull { (key, raw) ->
            val userId = key.removePrefix(prefix).ifEmpty { return@mapNotNull null }
            val list = parse(raw) as? JsonArray ?: return@mapNotNull null
            userId to list
        }
    }

    companion object {
        private const val TAG = "FlutterMigration"
        const val MAX_ATTEMPTS = 3

        const val MALA_BOX = "mala_counts"
        const val GROUP_MALA_BOX = "mala_group_counts"
        const val PLANS_BOX = "plans_local_data"
        const val HOME_BOX = "home_local_data"
        const val TIMERS_BOX = "timers_local_data"
        const val PLAN_ACTIONS_PREFIX = "pending_plan_actions:"
        const val SERIES_PREFIX = "pending_series_enrollments:"
        const val TIMER_STOPS_PREFIX = "pending_timer_stops:"

        /**
         * `userId:id`, as Flutter's mala keys. Split at the last colon: the
         * ids after it are server UUIDs, while an old sign-in id before it
         * is the part that could hold anything.
         */
        internal fun userAndId(key: String): Pair<String, String>? {
            val at = key.lastIndexOf(':')
            if (at <= 0 || at == key.length - 1) return null
            return key.substring(0, at) to key.substring(at + 1)
        }

        private fun parse(raw: String): JsonElement? = try {
            Json.parseToJsonElement(raw)
        } catch (_: Exception) {
            null
        }

        private fun parseObject(raw: String): JsonObject? = parse(raw) as? JsonObject

        /** The payload field Flutter's `UserPlansRepository` put the id under, per action. */
        private val PendingPlanActionType.payloadKey: String
            get() = when (this) {
                PendingPlanActionType.SUBSCRIBE, PendingPlanActionType.UNSUBSCRIBE -> "planId"
                PendingPlanActionType.COMPLETE_TASK, PendingPlanActionType.DELETE_TASK -> "taskId"
                PendingPlanActionType.COMPLETE_SUB_TASK -> "subTaskId"
            }
    }
}
