package org.pecha.app.core.plans

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.jsonObject
import org.pecha.app.core.cache.CachedResource
import org.pecha.app.core.cache.ScreenCacheKey
import org.pecha.app.core.cache.ScreenCacheStore
import org.pecha.app.core.error.Outcome
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string

/**
 * The plan catalogue, stored first: plan lists, one plan, a plan's days and
 * a day's content. The same for everyone, so stored without a user. Ported
 * from Flutter `PlansRepositoryImpl` and `PlanDaysRepository` (WeBuddhist-app
 * d3a07e671); Flutter's stubs that always answer null or "not implemented"
 * are left out.
 */
class PlansRepository(
    private val remote: PlansRemote,
    private val store: ScreenCacheStore,
) {
    /** A page of the catalogue, per language, tag, search and page. Each plan is also stored on its own. */
    fun plans(query: PlansQuery) = CachedResource(
        store = store,
        key = ScreenCacheKey.public("plans", query.language, params = listOf("${query.skip}", "${query.limit}", query.tag.orEmpty(), query.search.orEmpty())),
        fetchJson = {
            remote.plans(query).also { page -> page.objects("plans").forEach { plan -> plan.string("id")?.let { store.save(planKey(it), plan.toString()) } } }
        },
        fromJson = { PlansPage.fromJson(it.jsonObject).plans },
        failureMessage = "Failed to load plans",
    )

    fun watchPlans(query: PlansQuery): Flow<Outcome<List<Plan>>> = plans(query).watch()

    suspend fun refreshPlans(query: PlansQuery) = plans(query).refresh()

    fun plan(planId: String) = CachedResource(
        store = store,
        key = planKey(planId),
        fetchJson = { remote.plan(planId) },
        fromJson = { requireNotNull(Plan.fromJson(it.jsonObject)) },
        failureMessage = "Failed to load plan",
    )

    fun watchPlan(planId: String): Flow<Outcome<Plan>> = plan(planId).watch()

    suspend fun refreshPlan(planId: String) = plan(planId).refresh()

    /** The plan's days; each is also stored as that day's content. */
    fun planDays(planId: String) = CachedResource(
        store = store,
        key = daysKey(planId),
        fetchJson = {
            remote.planDays(planId).also { list ->
                list.objects("days").forEach { day -> day.int("day_number")?.let { store.save(dayKey(planId, it), day.toString()) } }
            }
        },
        fromJson = { json -> json.jsonObject.objects("days").mapNotNull(PlanDay::fromJson) },
        failureMessage = "Failed to load plan days",
    )

    fun watchPlanDays(planId: String): Flow<Outcome<List<PlanDay>>> = planDays(planId).watch()

    suspend fun refreshPlanDays(planId: String) = planDays(planId).refresh()

    /** A fetched day's lock is written into the stored days list. */
    fun planDay(planId: String, dayNumber: Int) = CachedResource(
        store = store,
        key = dayKey(planId, dayNumber),
        fetchJson = { remote.planDay(planId, dayNumber).also { saveDayLock(planId, dayNumber, DayLock.fromJson(it)) } },
        fromJson = { requireNotNull(PlanDay.fromJson(it.jsonObject)) },
        failureMessage = "Failed to load plan day content",
    )

    /** A locked day ends the stream with its lock (`Failure.dayLock`), even over a stored copy, which is dropped. */
    fun watchPlanDay(planId: String, dayNumber: Int): Flow<Outcome<PlanDay>> = planDay(planId, dayNumber).watchLockable()

    suspend fun refreshPlanDay(planId: String, dayNumber: Int): Outcome<PlanDay> = planDay(planId, dayNumber).refreshLockable()

    /** Copies [lock] into the stored days list; nothing without one. */
    suspend fun saveDayLock(planId: String, dayNumber: Int, lock: DayLock) {
        store.update(daysKey(planId)) { daysJsonWithLock(it, dayNumber, lock) }
    }

    private fun planKey(planId: String) = ScreenCacheKey.public("plan", "all", params = listOf(planId))

    private fun daysKey(planId: String) = ScreenCacheKey.public("plan_days", "all", params = listOf(planId))

    private fun dayKey(planId: String, dayNumber: Int) = ScreenCacheKey.public("plan_day", "all", params = listOf(planId, "$dayNumber"))
}
