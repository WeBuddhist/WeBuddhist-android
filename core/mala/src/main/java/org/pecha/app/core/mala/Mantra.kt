package org.pecha.app.core.mala

import java.time.Instant
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.spaces.BEADS_PER_ROUND
import org.pecha.app.core.spaces.MantraText
import org.pecha.app.core.spaces.parseMantraText

/*
 * The mala catalogue: preset accumulators and their mantras. Ported from
 * Flutter `mala/domain/entities/mantra.dart` and the preset parts of
 * `mala/data/models/accumulator_model.dart` (WeBuddhist-app d3a07e671),
 * read straight from the API JSON (v2 `/accumulations?owner_type=platform`,
 * the v1 `PublicAccumulatorDTO` plus `last_used_at`). `MantraText` is
 * `:core:spaces`', shared with space accumulations.
 */

/** One language of a preset (`AccumulatorMetadataDTO`). */
data class AccumulatorMetadata(val language: String, val name: String, val description: String? = null)

/** A preset of the catalogue: what the user counts on the mala screen. */
data class Mantra(
    val presetId: String,
    /** The preset's lifetime goal; not the round size. */
    val targetCount: Int? = null,
    val beadImageUrl: String? = null,
    val metadata: List<AccumulatorMetadata> = emptyList(),
    val mantra: MantraText? = null,
    /** When the user last counted on it (personal or a space's accumulation of it); null if never or signed out. */
    val lastUsedAt: Instant? = null,
) {
    val mantraId: String? get() = mantra?.id

    val beadsPerRound: Int get() = mantra?.roundSize ?: BEADS_PER_ROUND

    /** The name in [language], else English, else the first; else the mantra's title, else the preset id. */
    fun localizedName(language: String): String =
        (byLanguage(language) ?: byLanguage("en") ?: metadata.firstOrNull())?.name ?: mantra?.title ?: presetId

    /** The mantra's title when it has one, else [localizedName]. */
    fun displayTitle(language: String): String = mantra?.title?.ifEmpty { null } ?: localizedName(language)

    /** The description in [language], else English. */
    fun description(language: String): String? = (byLanguage(language) ?: byLanguage("en"))?.description

    /** The mantra in its own script. */
    val tibetan: String? get() = mantra?.text

    val deityImage: ResponsiveImage? get() = mantra?.deityImage?.takeUnless { it.isEmpty }

    /** The server localizes the pronunciation by the request's language. */
    val transliteration: String? get() = mantra?.pronunciation

    private fun byLanguage(language: String) = metadata.firstOrNull { it.language.equals(language, ignoreCase = true) }

    companion object {
        /**
         * A preset row. The bead image is the mantra's, else the row's: the
         * mantra's matches what the user's detail answers, so the bead does
         * not change once the count loads. Null without an id.
         */
        fun fromJson(json: JsonObject): Mantra? {
            val id = json.string("id")?.ifEmpty { null } ?: return null
            val mantra = json.obj("mantra")?.let(::parseMantraText)
            return Mantra(
                presetId = id,
                targetCount = json.int("target_count"),
                beadImageUrl = mantra?.beadImageUrl ?: json.string("mala_image_url"),
                metadata = json.objects("metadata").map {
                    AccumulatorMetadata(it.string("language").orEmpty(), it.string("name").orEmpty(), it.string("description"))
                },
                mantra = mantra,
                lastUsedAt = json.instant("last_used_at"),
            )
        }
    }
}

/** A page of presets (v1 `PublicAccumulatorsResponse` plus `last_used_id`). */
data class PresetsPage(
    val presets: List<Mantra>,
    /** Rows served, readable or not, for paging. */
    val rawCount: Int,
    val total: Int,
    /**
     * The preset the user counted on last, across their whole history. It
     * may not be in [presets] (filters, favourites), so screens order by each
     * row's [Mantra.lastUsedAt] instead.
     */
    val lastUsedId: String? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): PresetsPage {
            val rows = json.objects("accumulators")
            return PresetsPage(
                presets = rows.mapNotNull(Mantra::fromJson),
                rawCount = rows.size,
                total = json.int("total") ?: rows.size,
                lastUsedId = json.string("last_used_id"),
            )
        }
    }
}

/** The user's count on one preset or space accumulation. */
data class MalaCount(
    val accumulatorId: String? = null,
    val mantraId: String? = null,
    /** The current count, which a reset sets back to 0. */
    val total: Int,
    /** Everything ever counted, resets included. */
    val totalCounted: Int = 0,
    val beadImageUrl: String? = null,
    val updatedAt: Instant? = null,
) {
    companion object {
        /** The user's own accumulator (`AccumulatorDTO`, from create and update). */
        fun fromAccumulator(json: JsonObject) = MalaCount(
            accumulatorId = json.string("id").orEmpty(),
            mantraId = json.string("mantra_id"),
            total = json.int("current_count") ?: 0,
            updatedAt = json.instant("updated_at"),
        )

        /**
         * The user's detail for a preset (`AccumulatorHistoryDTO`). After a
         * reset [accumulatorId] is null and the count 0; [totalCounted]
         * keeps the history.
         */
        fun fromDetail(json: JsonObject) = MalaCount(
            accumulatorId = json.string("accumulator_id"),
            total = json.int("current_count") ?: 0,
            totalCounted = json.int("total_counted") ?: 0,
            beadImageUrl = json.string("mala_image_url"),
        )
    }
}

/** A space accumulation built on a preset (`GET /accumulators/{id}/groups`). */
data class AccumulatorGroup(
    val groupAccumulatorId: String,
    val groupId: String,
    /** The accumulation's own title; not localized. */
    val title: String? = null,
    /** The space's name, localized by the request's language; null when the space is not published. */
    val groupName: String? = null,
    /** The latest event linking it, localized; null when none does. */
    val eventTitle: String? = null,
    val image: ResponsiveImage? = null,
    /** The user's lifetime total in it. */
    val userTotalCount: Int = 0,
    /** Everyone's lifetime total, the user's synced count included. */
    val groupTotalCount: Int = 0,
    val isJoined: Boolean = false,
    /** When it stops taking counts; null when it never does. */
    val endDate: Instant? = null,
) {
    companion object {
        /** Null without its two ids (Flutter throws). */
        fun fromJson(json: JsonObject): AccumulatorGroup? {
            val id = json.string("group_accumulator_id")?.ifEmpty { null } ?: return null
            val groupId = json.string("group_id")?.ifEmpty { null } ?: return null
            return AccumulatorGroup(
                groupAccumulatorId = id,
                groupId = groupId,
                title = json.string("title"),
                groupName = json.string("group_name"),
                eventTitle = json.string("event_title"),
                image = imageOf(json),
                userTotalCount = json.int("user_total_count") ?: 0,
                groupTotalCount = json.int("group_total_count") ?: 0,
                isJoined = json.bool("is_joined") ?: false,
                endDate = json.instant("end_date"),
            )
        }

        /** The groups in the order the API sent them. */
        fun listOf(json: JsonObject): List<AccumulatorGroup> = json.objects("groups").mapNotNull(::fromJson)
    }
}

/**
 * `image` as `{thumbnail, medium, original}` or a URL, else `image_url`
 * (Flutter `ImageModel.fromJsonMap`). Null when there is none.
 */
internal fun imageOf(json: JsonObject): ResponsiveImage? {
    when (val image = json["image"]) {
        is JsonObject -> return ResponsiveImage(image.string("thumbnail"), image.string("medium"), image.string("original")).takeUnless { it.isEmpty }
        is JsonPrimitive -> if (image.isString && image.content.isNotEmpty()) return ResponsiveImage.uniform(image.content)
        else -> Unit
    }
    return json.string("image_url")?.ifEmpty { null }?.let(ResponsiveImage::uniform)
}
