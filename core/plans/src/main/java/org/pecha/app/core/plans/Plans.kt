package org.pecha.app.core.plans

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage

/*
 * Plans, the user's plans and their progress, and authors. Ported from
 * Flutter `plans/data/models/` (`plans_model.dart`, `plan_tag_model.dart`,
 * `user/user_plans_model.dart`, `plan_progress_model.dart`, `author/`,
 * `response/all_plan_response_model.dart`,
 * `response/user_plan_list_response_model.dart`) and
 * `domain/entities/plan.dart` (WeBuddhist-app d3a07e671): one [Plan]
 * stands for both `PlansModel` and the `Plan` entity. A row without an id
 * is dropped; other missing fields read as empty.
 */

enum class DifficultyLevel {
    BEGINNER,
    INTERMEDIATE,
    ADVANCED,
    ALL_LEVELS,
    ;

    companion object {
        /** `difficulty_level`, any case; `all`, missing or unknown is [ALL_LEVELS]. */
        fun of(value: String?): DifficultyLevel = when (value?.lowercase()) {
            "beginner" -> BEGINNER
            "intermediate" -> INTERMEDIATE
            "advanced" -> ADVANCED
            else -> ALL_LEVELS
        }
    }
}

/**
 * A plan's cover: `image` as an object, or a legacy single URL in `image`
 * or `image_url` (Flutter `ImageModel.fromJsonMap`). Null when there is none.
 */
internal fun planImageOf(json: JsonObject): ResponsiveImage? {
    when (val image = json["image"]) {
        is JsonObject -> return ResponsiveImage(image.string("thumbnail"), image.string("medium"), image.string("original")).takeUnless { it.isEmpty }
        is JsonPrimitive -> if (image.isString && image.content.isNotEmpty()) return ResponsiveImage.uniform(image.content)
        else -> Unit
    }
    return json.string("image_url")?.ifEmpty { null }?.let(ResponsiveImage::uniform)
}

data class PlanTag(
    val id: String,
    val name: String,
    val image: String? = null,
    val imageKey: String? = null,
    val description: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): PlanTag? {
            val id = json.string("id") ?: return null
            return PlanTag(id, json.string("name").orEmpty(), json.string("image"), json.string("image_key"), json.string("description"))
        }
    }
}

/** The author as a plan names them (Flutter `AuthorDtoModel`). */
data class PlanAuthor(val id: String, val firstName: String, val lastName: String = "", val image: ResponsiveImage? = null) {
    val imageUrl: String? get() = image?.displayUrl

    companion object {
        fun fromJson(json: JsonObject): PlanAuthor? {
            val id = json.string("id") ?: return null
            return PlanAuthor(
                id = id,
                firstName = json.string("firstname").orEmpty(),
                lastName = json.string("lastname").orEmpty(),
                image = json.obj("image")?.let { ResponsiveImage(it.string("thumbnail"), it.string("medium"), it.string("original")) },
            )
        }
    }
}

data class Plan(
    val id: String,
    val title: String,
    val description: String = "",
    val language: String = "en",
    /** As sent; see [difficulty]. */
    val difficultyLevel: String? = null,
    val coverImage: ResponsiveImage? = null,
    val totalDays: Int = 0,
    val tags: List<PlanTag> = emptyList(),
    val author: PlanAuthor? = null,
    /** Day 1 of a plan that runs on fixed dates; null when each user starts on enrolling. */
    val startDate: LocalDate? = null,
    /** The plan's place in its series. */
    val displayOrder: Int? = null,
) {
    val difficulty: DifficultyLevel get() = DifficultyLevel.of(difficultyLevel)

    /** The smallest cover URL: notifications and other non-UI uses. */
    val coverImageUrl: String? get() = coverImage?.displayUrl

    val authorId: String get() = author?.id.orEmpty()

    /** The author's first name, as Flutter's `Plan.authorName`; null when the plan names no author. */
    val authorName: String? get() = author?.firstName

    companion object {
        fun fromJson(json: JsonObject): Plan? {
            val id = json.string("id") ?: return null
            return Plan(
                id = id,
                title = json.string("title").orEmpty(),
                description = json.string("description").orEmpty(),
                language = json.string("language") ?: "en",
                difficultyLevel = json.string("difficulty_level"),
                coverImage = planImageOf(json),
                totalDays = json.int("total_days") ?: 0,
                tags = json.objects("tags").mapNotNull(PlanTag::fromJson),
                author = json.obj("author")?.let(PlanAuthor::fromJson),
                startDate = parseCalendarDate(json.string("start_date")),
                displayOrder = json.int("display_order"),
            )
        }

        /** Plans with an order first, by that order; the rest keep their place (Flutter `SeriesPlanUtils.sortPlansByDisplayOrder`). */
        fun sortedByDisplayOrder(plans: List<Plan>): List<Plan> =
            plans.sortedWith(compareBy(nullsLast()) { it.displayOrder })
    }
}

/** `GET /plans`: a page of the catalogue. */
data class PlansPage(val plans: List<Plan>, val total: Int, val skip: Int, val limit: Int) {
    companion object {
        fun fromJson(json: JsonObject): PlansPage {
            val rows = json.objects("plans")
            return PlansPage(rows.mapNotNull(Plan::fromJson), json.int("total") ?: rows.size, json.int("skip") ?: 0, json.int("limit") ?: rows.size)
        }
    }
}

/** A plan the user is on. */
data class UserPlan(
    val id: String,
    val title: String,
    val description: String = "",
    val language: String = "en",
    val difficultyLevel: String? = null,
    val coverImage: ResponsiveImage? = null,
    /** When the user began it. */
    val startedAt: Instant,
    val totalDays: Int = 0,
    val tags: List<PlanTag> = emptyList(),
    /** Day 1 of a plan on fixed dates. */
    val startDate: LocalDate? = null,
) {
    val imageUrl: String? get() = coverImage?.displayUrl

    /** Day 1: the plan's start date, or the day the user began it, in [zone]. */
    fun effectiveStartDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate = startDate ?: startedAt.atZone(zone).toLocalDate()

    companion object {
        /** A missing `started_at` reads as now, as in Flutter. */
        fun fromJson(json: JsonObject, now: () -> Instant = Instant::now): UserPlan? {
            val id = json.string("id") ?: return null
            return UserPlan(
                id = id,
                title = json.string("title").orEmpty(),
                description = json.string("description").orEmpty(),
                language = json.string("language") ?: "en",
                difficultyLevel = json.string("difficulty_level"),
                coverImage = planImageOf(json),
                startedAt = json.instant("started_at") ?: now(),
                totalDays = json.int("total_days") ?: 0,
                tags = json.objects("tags").mapNotNull(PlanTag::fromJson),
                startDate = parseCalendarDate(json.string("start_date")),
            )
        }
    }
}

/** `GET /users/me/plans`. */
data class UserPlansPage(val userPlans: List<UserPlan>, val total: Int, val skip: Int, val limit: Int) {
    companion object {
        fun fromJson(json: JsonObject): UserPlansPage {
            val rows = json.objects("plans")
            return UserPlansPage(rows.mapNotNull { UserPlan.fromJson(it) }, json.int("total") ?: rows.size, json.int("skip") ?: 0, json.int("limit") ?: rows.size)
        }
    }
}

/** The user's progress on a plan. */
data class PlanProgress(
    val id: String,
    val userId: String,
    val planId: String,
    val plan: Plan? = null,
    val startedAt: Instant,
    val streakCount: Int? = null,
    val longestStreak: Int? = null,
    val status: String? = null,
    val isCompleted: Boolean? = null,
    val completedAt: Instant? = null,
    val createdAt: Instant? = null,
) {
    companion object {
        /** Null without an id or `started_at`. */
        fun fromJson(json: JsonObject): PlanProgress? {
            val id = json.string("id") ?: return null
            val startedAt = json.instant("started_at") ?: return null
            return PlanProgress(
                id = id,
                userId = json.string("user_id").orEmpty(),
                planId = json.string("plan_id").orEmpty(),
                plan = json.obj("plan")?.let(Plan::fromJson),
                startedAt = startedAt,
                streakCount = json.int("streak_count"),
                longestStreak = json.int("longest_streak"),
                status = json.string("status"),
                isCompleted = json.bool("is_completed"),
                completedAt = json.instant("completed_at"),
                createdAt = json.instant("created_at"),
            )
        }
    }
}

data class SocialProfile(val account: String, val url: String)

/** An author's page (Flutter `AuthorModel`). */
data class Author(
    val id: String,
    val firstname: String,
    val lastname: String,
    val email: String = "",
    val imageUrl: String? = null,
    val bio: String? = null,
    /** Managed by admins. */
    val socialProfiles: List<SocialProfile> = emptyList(),
) {
    val fullName: String get() = "$firstname $lastname"

    val hasBio: Boolean get() = !bio.isNullOrEmpty()

    companion object {
        fun fromJson(json: JsonObject): Author? {
            val id = json.string("id") ?: return null
            return Author(
                id = id,
                firstname = json.string("firstname").orEmpty(),
                lastname = json.string("lastname").orEmpty(),
                email = json.string("email").orEmpty(),
                imageUrl = json.string("image_url"),
                bio = json.string("bio"),
                socialProfiles = json.objects("social_profiles").map { SocialProfile(it.string("account").orEmpty(), it.string("url").orEmpty()) },
            )
        }
    }
}
