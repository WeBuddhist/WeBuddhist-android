package org.pecha.app.core.mala

import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.image
import org.pecha.app.core.json.instant
import org.pecha.app.core.json.int
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.model.ResponsiveImage

/*
 * A space's own malas and the requests its admins send for new ones.
 * Ported from Flutter `space_mantra_model.dart`, `space_mala.dart`,
 * `space_mala_draft.dart`, `mala_request.dart` and `mala_request_model.dart`
 * (WeBuddhist-app d3a07e671); checked against v2 `CMSMantraDTO`,
 * `MalaRequestDTO` and `MalaRequestInput`.
 */

/** The API's language code for an app one: `en` is `EN`, `zh-hans` and `zh_Hans` are `ZH-HANS`. */
fun mantraLanguageCode(appCode: String): String = appCode.trim().replace('_', '-').uppercase()

/** One language of a space's mantra (`MantraMetadataDTO`). [language] is the API's code. */
data class SpaceMantraMetadata(val language: String, val title: String, val mantra: String, val pronunciation: String? = null)

/** A space's mantra as listed (`CMSMantraDTO`). */
data class SpaceMantra(
    val id: String,
    val metadata: List<SpaceMantraMetadata> = emptyList(),
    val malaImageId: String? = null,
    /** Presigned and expiring. */
    val malaImageUrl: String? = null,
    val deityImage: ResponsiveImage? = null,
    val ownerGroupId: String? = null,
) {
    /** In [appLanguage], else English, else its first language. Null without an id or a language. */
    fun toMala(appLanguage: String): SpaceMala? {
        if (id.isEmpty() || metadata.isEmpty()) return null
        val wanted = mantraLanguageCode(appLanguage)
        fun pick(code: String) = metadata.firstOrNull { it.language.uppercase() == code }
        val chosen = pick(wanted) ?: pick("EN") ?: metadata.first()
        return SpaceMala(
            id = id,
            title = chosen.title,
            text = chosen.mantra,
            pronunciation = chosen.pronunciation?.trim()?.ifEmpty { null },
            beadImageUrl = malaImageUrl?.ifEmpty { null },
            deityImage = deityImage?.takeUnless { it.isEmpty },
        )
    }

    companion object {
        fun fromJson(json: JsonObject) = SpaceMantra(
            id = json.string("id").orEmpty(),
            metadata = json.objects("metadata").map {
                SpaceMantraMetadata(it.string("language").orEmpty(), it.string("title").orEmpty(), it.string("mantra").orEmpty(), it.string("pronunciation"))
            },
            malaImageId = json.string("mala_image_id"),
            malaImageUrl = json.string("mala_image_url"),
            deityImage = json.image("deity_image"),
            ownerGroupId = json.string("owner_group_id"),
        )

        /** `{"mantras": [...]}` or a bare list. */
        fun listOf(json: JsonElement): List<SpaceMantra> = when (json) {
            is JsonObject -> json.objects("mantras")
            is JsonArray -> json.filterIsInstance<JsonObject>()
            else -> emptyList()
        }.map(::fromJson)
    }
}

/** A mala a space added for its members, in one language. */
data class SpaceMala(
    /** The mantra id. */
    val id: String,
    val title: String,
    /** The mantra in its own script. */
    val text: String,
    val pronunciation: String? = null,
    /** Presigned and expiring, so never stored. */
    val beadImageUrl: String? = null,
    val deityImage: ResponsiveImage? = null,
)

/** What an admin typed into the Request a mala form, before it is sent. */
data class SpaceMalaDraft(
    val name: String,
    /** The mantra in its own script (`original_script`). */
    val script: String,
    /** How it sounds, by app language code (`en`, `bo`, `zh-hans`). */
    val pronunciations: Map<String, String> = emptyMap(),
    /** The bead skin picked; null keeps the server's default. */
    val malaSkinId: String? = null,
    val beadsPerRound: Int = DEFAULT_BEADS_PER_ROUND,
    /** For the WeBuddhist team reviewing the request. */
    val notes: String = "",
) {
    /** A name and the script: the API requires `original_script`; pronunciations are extras. */
    val canSubmit: Boolean get() = name.isNotBlank() && script.isNotBlank()

    companion object {
        /** The bead counts the form offers, in chip order. */
        val BEADS_PER_ROUND_OPTIONS = listOf(108, 54, 27, 21)
        const val DEFAULT_BEADS_PER_ROUND = 108
    }
}

enum class MalaRequestStatus(val wire: String?) {
    IN_REVIEW("IN_REVIEW"),
    CHANGES_REQUESTED("CHANGES_REQUESTED"),
    APPROVED("APPROVED"),
    REJECTED("REJECTED"),
    UNKNOWN(null),
    ;

    companion object {
        fun of(value: String?): MalaRequestStatus = entries.firstOrNull { it.wire != null && it.wire == value } ?: UNKNOWN
    }
}

/** How a requested mantra sounds in one language (API code). */
data class MalaRequestPronunciation(val language: String, val text: String)

/** One mantra of a request. */
data class MalaRequestMantra(val originalScript: String, val pronunciations: List<MalaRequestPronunciation> = emptyList())

/** A space's mala request (`MalaRequestDTO`). Blank text reads as null. */
data class MalaRequest(
    val id: String,
    val spaceId: String,
    val status: MalaRequestStatus,
    val name: String,
    val mantras: List<MalaRequestMantra> = emptyList(),
    val beadsPerRound: Int = SpaceMalaDraft.DEFAULT_BEADS_PER_ROUND,
    val malaSkinId: String? = null,
    /** `mala_skin.url`: presigned and expiring. */
    val malaSkinUrl: String? = null,
    val backgroundImageKey: String? = null,
    val backgroundImage: ResponsiveImage? = null,
    val notes: String? = null,
    /** `SPACE` or `EVERYONE`. */
    val audience: String? = null,
    /** The team's answer, when it asked for changes or refused. */
    val reply: String? = null,
    /** The mantra made from it, once approved. */
    val mantraId: String? = null,
    val submittedAt: Instant? = null,
    val reviewedAt: Instant? = null,
) {
    companion object {
        fun fromJson(json: JsonObject): MalaRequest {
            fun present(key: String) = json.string(key)?.takeUnless { it.isBlank() }
            return MalaRequest(
                id = json.string("id").orEmpty(),
                spaceId = json.string("space_id").orEmpty(),
                status = MalaRequestStatus.of(json.string("status")),
                name = json.string("name").orEmpty(),
                mantras = json.objects("mantras").map { mantra ->
                    MalaRequestMantra(
                        originalScript = mantra.string("original_script").orEmpty(),
                        pronunciations = mantra.objects("pronunciations").map {
                            MalaRequestPronunciation(it.string("language").orEmpty(), it.string("text").orEmpty())
                        },
                    )
                },
                beadsPerRound = json.int("beads_per_round") ?: SpaceMalaDraft.DEFAULT_BEADS_PER_ROUND,
                malaSkinId = present("mala_image_id"),
                malaSkinUrl = json.obj("mala_skin")?.string("url")?.takeUnless { it.isBlank() },
                backgroundImageKey = present("background_image_key"),
                backgroundImage = json.image("background_image")?.takeUnless { it.isEmpty },
                notes = present("notes"),
                audience = present("audience"),
                reply = present("reply"),
                mantraId = present("mantra_id"),
                submittedAt = json.instant("submitted_at"),
                reviewedAt = json.instant("reviewed_at"),
            )
        }

        /** `{"requests": [...]}`. */
        fun listOf(json: JsonObject): List<MalaRequest> = json.objects("requests").map(::fromJson)
    }
}

/**
 * The `MalaRequestInput` body for [draft]: one mantra with its script and
 * each typed pronunciation (one per API language, the first spelling kept),
 * the beads, and the skin, image key and notes when set. Audience is always
 * `SPACE`: the form has no choice for it.
 */
fun malaRequestBody(draft: SpaceMalaDraft, backgroundImageKey: String? = null): JsonObject {
    val seen = mutableSetOf<String>()
    val pronunciations = draft.pronunciations.mapNotNull { (appCode, typed) ->
        val text = typed.trim()
        val language = mantraLanguageCode(appCode)
        if (text.isEmpty() || language.isEmpty() || !seen.add(language)) null else MalaRequestPronunciation(language, text)
    }
    val notes = draft.notes.trim()
    return buildJsonObject {
        put("name", draft.name.trim())
        put(
            "mantras",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("original_script", draft.script.trim())
                        put(
                            "pronunciations",
                            buildJsonArray {
                                pronunciations.forEach { p ->
                                    add(
                                        buildJsonObject {
                                            put("language", p.language)
                                            put("text", p.text)
                                        },
                                    )
                                }
                            },
                        )
                    },
                )
            },
        )
        put("beads_per_round", draft.beadsPerRound)
        draft.malaSkinId?.let { put("mala_image_id", it) }
        backgroundImageKey?.let { put("background_image_key", it) }
        if (notes.isNotEmpty()) put("notes", notes)
        put("audience", "SPACE")
    }
}
