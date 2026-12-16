package org.pecha.app.core.plans

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.json.int

/*
 * How stored plan days behave around author locks, shared by the catalogue
 * and the user's plans. Ported from Flutter `PlanDaysRepository`,
 * `UserPlansRepository._watchSingle` and `PlansLocalDatasource`
 * (`savePlanDayLock`, `deletePlanDayContent`) (WeBuddhist-app d3a07e671).
 */

/**
 * Fetches, and when the server refuses the day as locked drops the stored
 * copy, so a locked day's content is not readable offline.
 */
internal suspend fun <T : Any> CachedResource<T>.refreshLockable(): Outcome<T> {
    val result = refresh()
    if (result is Outcome.Error && result.failure.dayLock != null) store.remove(key)
    return result
}

/**
 * Like [CachedResource.watch], but a refused locked day is reported even
 * over a stored copy (now dropped), and ends the stream: no later write,
 * such as a days list storing the day again, can replace the lock.
 */
internal fun <T : Any> CachedResource<T>.watchLockable(): Flow<Outcome<T>> = channelFlow {
    val stored = read()
    var last: T? = stored
    if (stored != null) send(Outcome.Success(stored))
    when (val fetched = refreshLockable()) {
        is Outcome.Success -> if (fetched.value != last) {
            last = fetched.value
            send(fetched)
        }
        is Outcome.Error -> {
            if (fetched.failure.dayLock != null) {
                send(fetched)
                return@channelFlow
            }
            if (stored == null) send(fetched)
        }
    }
    stored().collect { value ->
        if (value != last) {
            last = value
            send(Outcome.Success(value))
        }
    }
}

/**
 * The stored days list (`{"days": [...]}`, as served) with day [dayNumber]
 * carrying [lock], so an older list cannot keep a day closed after the
 * author opened it. Null when there is nothing to change.
 */
internal fun daysJsonWithLock(daysJson: String, dayNumber: Int, lock: DayLock): String? {
    val root = runCatching { Json.parseToJsonElement(daysJson) as? JsonObject }.getOrNull() ?: return null
    val days = root["days"] as? JsonArray ?: return null
    var changed = false
    val updated = days.map { element ->
        val day = element as? JsonObject
        if (day == null || day.int("day_number") != dayNumber || DayLock.fromJson(day) == lock) return@map element
        changed = true
        JsonObject(
            day + mapOf(
                "lock_mode" to (lock.mode?.let { JsonPrimitive(it.wire) } ?: JsonNull),
                "unlocks_at" to (lock.unlocksAt?.let { JsonPrimitive(it.toString()) } ?: JsonNull),
            ),
        )
    }
    return if (changed) JsonObject(root + ("days" to JsonArray(updated))).toString() else null
}
