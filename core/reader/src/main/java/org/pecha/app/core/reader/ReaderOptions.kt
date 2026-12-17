package org.pecha.app.core.reader

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.int
import org.pecha.app.core.json.objects
import org.pecha.app.core.json.string
import org.pecha.app.core.json.strings

/*
 * What the reader's Languages sheet offers, and where a reader was opened
 * from. Ported from Flutter `reader/data/models/` (`reader_language_option.dart`,
 * `reader_script_option.dart`, `reader_version_detail.dart`,
 * `reader_settings_scope.dart`) and `reader/domain/layout/reader_layout_context.dart`
 * (WeBuddhist-app 19a2d0e2a).
 */

/**
 * Where the reader was opened from, as far as language defaults go. Each
 * context seeds its own initial layout and remembers the user's changes
 * separately, so turning the original off at an event never changes how a
 * text reads in the library. Which navigation source maps to which context
 * (Flutter `readerLayoutContextOf`) comes with the reader screen.
 */
enum class ReaderLayoutContext {
    /** The text library, search results and deep links: the app-wide reader settings. */
    LIBRARY,

    /** A group event's puja: any reader opened with an event id. */
    EVENT,

    /** The chant list, a routine, a recitation collection or a group chant outside an event. */
    CHANT,

    /** A plan subtask outside an event. */
    PLAN,
    ;

    /** The name Flutter stores and sends (`library`, `event`, ...). */
    val key: String get() = name.lowercase()
}

/**
 * Which dual-layout settings a reader uses: one text in one
 * [ReaderLayoutContext]. The same text opened from an event and from the
 * library keeps two separate sets of picks.
 */
data class ReaderSettingsScope(
    /** The edition the reader was opened with. */
    val textId: String,
    val context: ReaderLayoutContext,
)

data class ReaderLanguageOption(
    val code: String,
    val label: String,
    val versionCount: Int,
    /**
     * Versions that can be picked as a translation: [versionCount] less the
     * root texts, which are only ever the original. 0 when none of them
     * covers enough of the original to be offered; only whether it is 0 is read.
     */
    val translationCount: Int = versionCount,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("language_code", code)
        put("language", label)
        put("version_count", versionCount)
        put("translation_count", translationCount)
    }

    companion object {
        fun fromJson(json: JsonObject): ReaderLanguageOption {
            val versions = json.int("version_count") ?: 0
            return ReaderLanguageOption(
                code = json.string("language_code").orEmpty(),
                label = json.string("language").orEmpty(),
                versionCount = versions,
                translationCount = json.int("translation_count") ?: versions,
            )
        }
    }
}

data class ReaderLanguagesResponse(val textId: String, val title: String?, val availableLanguages: List<ReaderLanguageOption>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("text_id", textId)
        put("title", title)
        put("available_languages", JsonArray(availableLanguages.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject) = ReaderLanguagesResponse(
            textId = json.string("text_id").orEmpty(),
            title = json.string("title"),
            availableLanguages = json.objects("available_languages").map(ReaderLanguageOption::fromJson),
        )
    }
}

data class ReaderScriptOption(val id: String, val label: String, val name: String? = null) {
    fun toJson(): JsonObject = buildJsonObject {
        put("script_code", id)
        put("script", label)
        put("name", name)
    }

    companion object {
        fun fromJson(json: JsonObject) = ReaderScriptOption(
            id = json.string("script_code").orEmpty(),
            label = json.string("script").orEmpty(),
            name = json.string("name"),
        )
    }
}

data class ReaderScriptsResponse(val textId: String, val language: String, val availableScripts: List<ReaderScriptOption>)

data class ReaderVersionDetail(
    val id: String,
    val title: String,
    val parentId: String? = null,
    val priority: Int? = null,
    val language: String,
    val type: String? = null,
    val groupId: String? = null,
    val tableOfContents: List<String> = emptyList(),
    val isPublished: Boolean = true,
    val createdDate: String? = null,
    val updatedDate: String? = null,
    val publishedDate: String? = null,
    val publishedBy: String? = null,
    val sourceLink: String? = null,
    val ranking: Int? = null,
    val license: String? = null,
    val isSelected: Boolean = false,
    /** A root text (neither a translation nor a commentary): an original, never offered as a translation. */
    val isRoot: Boolean = false,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("title", title)
        put("parent_id", parentId)
        put("priority", priority)
        put("language", language)
        put("type", type)
        put("group_id", groupId)
        put("table_of_contents", JsonArray(tableOfContents.map(::JsonPrimitive)))
        put("is_published", isPublished)
        put("created_date", createdDate)
        put("updated_date", updatedDate)
        put("published_date", publishedDate)
        put("published_by", publishedBy)
        put("source_link", sourceLink)
        put("ranking", ranking)
        put("license", license)
        put("is_selected", isSelected)
        put("is_root", isRoot)
    }

    companion object {
        fun fromJson(json: JsonObject) = ReaderVersionDetail(
            id = json.string("id").orEmpty(),
            title = json.string("title").orEmpty(),
            parentId = json.string("parent_id"),
            priority = json.int("priority"),
            language = json.string("language").orEmpty(),
            type = json.string("type"),
            groupId = json.string("group_id"),
            tableOfContents = json.strings("table_of_contents"),
            isPublished = json.bool("is_published") ?: true,
            createdDate = json.string("created_date"),
            updatedDate = json.string("updated_date"),
            publishedDate = json.string("published_date"),
            publishedBy = json.string("published_by"),
            sourceLink = json.string("source_link"),
            ranking = json.int("ranking"),
            license = json.string("license"),
            isSelected = json.bool("is_selected") ?: false,
            isRoot = json.bool("is_root") ?: false,
        )
    }
}

data class ReaderVersionsResponse(val textId: String, val language: String, val availableVersions: List<ReaderVersionDetail>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("text_id", textId)
        put("language", language)
        put("available_versions", JsonArray(availableVersions.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject) = ReaderVersionsResponse(
            textId = json.string("text_id").orEmpty(),
            language = json.string("language").orEmpty(),
            availableVersions = json.objects("available_versions").map(ReaderVersionDetail::fromJson),
        )
    }
}
