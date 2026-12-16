package org.pecha.app.core.plans

import java.time.LocalDate
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage

/*
 * A series: plans taken one after another, often by a whole space. Ported
 * from Flutter `SeriesModel` and the `Series` entity in
 * `lib/features/home` (WeBuddhist-app d3a07e671), read straight from the
 * API JSON into the entity, with the metadata picked for the language.
 */

/** The space that runs a series. */
data class SeriesGroup(
    val id: String,
    val slug: String = "",
    val isPublic: Boolean = false,
    val title: String = "",
    val subTitle: String? = null,
    val description: String? = null,
    val avatarUrl: String? = null,
    val bannerUrl: String? = null,
)

data class SeriesProgress(val totalDayCount: Int, val currentDayNumber: Int) {
    /** 0 to 1, safe against a zero or overflowing day count. */
    val fraction: Double
        get() = if (totalDayCount <= 0) 0.0 else (currentDayNumber.toDouble() / totalDayCount).coerceIn(0.0, 1.0)
}

/** The partner space shown on a series card. */
data class SeriesPartner(val groupName: String, val groupImage: String? = null)

data class Series(
    val id: String,
    val title: String,
    val subTitle: String? = null,
    val description: String = "",
    val coverImage: ResponsiveImage? = null,
    val featured: Boolean = false,
    val totalDays: Int = 0,
    val planCount: Int = 0,
    val enrolledCount: Int = 0,
    val startDate: LocalDate? = null,
    val endDate: LocalDate? = null,
    val plans: List<Plan> = emptyList(),
    val group: SeriesGroup? = null,
    val progress: SeriesProgress? = null,
    val partner: SeriesPartner? = null,
) {
    /** The smallest cover, for callers that take one URL. */
    val imageUrl: String? get() = coverImage?.displayUrl

    /** A list row counts plans the detail has not loaded yet. */
    val isPlansPayloadPending: Boolean get() = plans.isEmpty() && planCount > 0

    companion object {
        /**
         * The series in [language]: its metadata in that language, else
         * English, else the first. Metadata may be one object or a list.
         * Null without an id.
         */
        fun fromJson(json: JsonObject, language: String): Series? {
            val id = json.idString() ?: return null
            val metadata = when (val raw = json["metadata"]) {
                is JsonArray -> raw.filterIsInstance<JsonObject>()
                is JsonObject -> listOf(raw)
                else -> emptyList()
            }
            val resolved = metadataFor(metadata, language)
            val plans = json.objects("plans").mapNotNull(Plan::fromJson)
            return Series(
                id = id,
                title = resolved?.string("title").orEmpty(),
                subTitle = resolved?.string("sub_title"),
                description = resolved?.string("description").orEmpty(),
                coverImage = planImageOf(json),
                featured = json.bool("featured") ?: false,
                totalDays = json.int("total_days") ?: 0,
                planCount = json.int("plan_count") ?: plans.size,
                enrolledCount = json.int("enrolled_count") ?: 0,
                startDate = parseCalendarDate(json.scalar("start_date")),
                endDate = parseCalendarDate(json.scalar("end_date")),
                plans = plans,
                group = (json.obj("group") ?: json.obj("space"))?.let { groupOf(it, language) },
                progress = json.obj("progress")?.let {
                    SeriesProgress(totalDayCount = it.int("total_day_count") ?: 0, currentDayNumber = it.int("current_day_number") ?: 0)
                },
                partner = json.obj("partner")?.let { partner ->
                    partner.string("group_name")?.ifEmpty { null }?.let { SeriesPartner(it, partner.string("group_image")) }
                },
            )
        }

        private fun metadataFor(list: List<JsonObject>, language: String): JsonObject? {
            if (list.isEmpty()) return null
            return list.firstOrNull { it.string("language").orEmpty().equals(language, ignoreCase = true) }
                ?: list.firstOrNull { it.string("language").orEmpty().equals("en", ignoreCase = true) }
                ?: list.first()
        }

        /** A group's metadata in [language], else its first (no English step, as in Flutter). */
        private fun groupOf(json: JsonObject, language: String): SeriesGroup {
            val metadata = when (val raw = json["metadata"]) {
                is JsonObject -> raw
                is JsonArray -> raw.filterIsInstance<JsonObject>().let { list ->
                    list.firstOrNull { it.string("language").orEmpty().equals(language, ignoreCase = true) } ?: list.firstOrNull()
                }
                else -> null
            }
            return SeriesGroup(
                id = json.string("id").orEmpty(),
                slug = json.string("slug").orEmpty(),
                isPublic = json.bool("is_public") ?: false,
                title = metadata?.string("title").orEmpty(),
                subTitle = metadata?.string("sub_title"),
                description = metadata?.string("description"),
                avatarUrl = json.string("avatar_url"),
                bannerUrl = json.string("banner_url"),
            )
        }
    }
}

/** A page of `/series`. [rawCount] counts the rows served, readable or not, so paging moves past bad rows. */
data class SeriesPage(
    val series: List<Series>,
    val skip: Int,
    val limit: Int,
    val total: Int,
    val rawCount: Int,
) {
    val nextSkip: Int get() = skip + rawCount
    val hasMore: Boolean get() = rawCount > 0 && nextSkip < total

    companion object {
        fun fromJson(json: JsonObject, language: String, query: SeriesQuery): SeriesPage {
            val rows = json.objects("series")
            val series = rows.mapNotNull { Series.fromJson(it, language) }
            val skip = json.int("skip") ?: query.skip
            return SeriesPage(
                series = series,
                skip = skip,
                limit = json.int("limit") ?: query.limit,
                total = json.int("total") ?: (skip + series.size),
                rawCount = (json["series"] as? JsonArray)?.size ?: 0,
            )
        }
    }
}

/** A `/series` query. A blank search is left out. */
data class SeriesQuery(
    val language: String,
    val skip: Int = 0,
    val limit: Int = 10,
    val search: String? = null,
    val includePrivateJoined: Boolean = false,
)

/**
 * The series ids in `GET /users/me/series`: a list of ids or objects, bare
 * or under `enrollments` or `series`, the id in `series_id` or `id`.
 */
fun enrolledSeriesIdsOf(json: JsonElement): Set<String> {
    val items = when (json) {
        is JsonArray -> json
        is JsonObject -> json["enrollments"] as? JsonArray ?: json["series"] as? JsonArray
        else -> null
    } ?: return emptySet()
    return items.mapNotNullTo(LinkedHashSet()) { item ->
        when (item) {
            is JsonPrimitive -> item.takeIf { it.isString }?.content
            is JsonObject -> item.string("series_id") ?: item.string("id")
            else -> null
        }?.ifEmpty { null }
    }
}

/** Series rules for plans. Ported from Flutter `SeriesPlanUtils`. */
object SeriesPlans {
    /** Days of the first plan of a series open before their calendar day, as a preview. */
    const val FIRST_PLAN_PREVIEW_DAY_COUNT = 10

    fun firstPlanIn(series: Series): Plan? = Plan.sortedByDisplayOrder(series.plans).firstOrNull()

    fun isFirstPlanInAny(planId: String, series: Iterable<Series>): Boolean = series.any { firstPlanIn(it)?.id == planId }

    /** [FIRST_PLAN_PREVIEW_DAY_COUNT] for the first plan of [series] or of any of [seriesList]; else 0. */
    fun previewUnlockDayCountFor(planId: String, series: Series? = null, seriesList: Iterable<Series>? = null): Int {
        if (series != null && isFirstPlanInAny(planId, listOf(series))) return FIRST_PLAN_PREVIEW_DAY_COUNT
        if (seriesList != null && isFirstPlanInAny(planId, seriesList)) return FIRST_PLAN_PREVIEW_DAY_COUNT
        return 0
    }
}

/** An id sent as a string or a number (Dart `toString()`). */
private fun JsonObject.idString(): String? = scalar("id")?.ifEmpty { null }

private fun JsonObject.scalar(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
