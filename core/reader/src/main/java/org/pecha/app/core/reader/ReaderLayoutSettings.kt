package org.pecha.app.core.reader

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.pecha.app.core.json.bool
import org.pecha.app.core.json.obj
import org.pecha.app.core.json.string

/*
 * The reader's layout: which language, version and script each of its two
 * slots shows, and what a reader changed in one layout context. Ported from
 * Flutter `reader/data/models/` (`reader_slot_config.dart`,
 * `reader_context_layout_prefs.dart`) (WeBuddhist-app 19a2d0e2a).
 */

/** Equal by language, version, script and [versionUnavailable]; the labels only describe them, as in Flutter. */
class ReaderSlotConfig(
    val languageCode: String,
    val languageLabel: String,
    val versionId: String? = null,
    val versionLabel: String? = null,
    val scriptId: String? = null,
    val scriptLabel: String? = null,
    /**
     * True when a language is selected but no usable version could be
     * auto-selected for it. Tells "resolved: nothing available" from "not
     * yet resolved" (both have a null [versionId]), so the UI can say
     * "Not available".
     */
    val versionUnavailable: Boolean = false,
) {
    /** Whether no language has been picked yet. */
    val isUnset: Boolean get() = languageCode.isEmpty()

    fun copy(
        languageCode: String = this.languageCode,
        languageLabel: String = this.languageLabel,
        versionId: String? = this.versionId,
        versionLabel: String? = this.versionLabel,
        scriptId: String? = this.scriptId,
        scriptLabel: String? = this.scriptLabel,
        versionUnavailable: Boolean = this.versionUnavailable,
    ) = ReaderSlotConfig(languageCode, languageLabel, versionId, versionLabel, scriptId, scriptLabel, versionUnavailable)

    fun toJson(): JsonObject = buildJsonObject {
        put("languageCode", languageCode)
        put("languageLabel", languageLabel)
        put("versionId", versionId)
        put("versionLabel", versionLabel)
        put("scriptId", scriptId)
        put("scriptLabel", scriptLabel)
        put("versionUnavailable", versionUnavailable)
    }

    override fun equals(other: Any?) = other is ReaderSlotConfig &&
        other.languageCode == languageCode &&
        other.versionId == versionId &&
        other.scriptId == scriptId &&
        other.versionUnavailable == versionUnavailable

    override fun hashCode() = listOf(languageCode, versionId, scriptId, versionUnavailable).hashCode()

    override fun toString() = "ReaderSlotConfig($languageCode, $versionId, $scriptId, unavailable=$versionUnavailable)"

    companion object {
        /** An unselected slot: the secondary slot's first state, so it shows placeholders instead of a default. */
        val EMPTY = ReaderSlotConfig(languageCode = "", languageLabel = "")

        /** A stored slot missing its language reads as English, as in Flutter. */
        fun fromJson(json: JsonObject) = ReaderSlotConfig(
            languageCode = json.string("languageCode") ?: "en",
            languageLabel = json.string("languageLabel") ?: "English",
            versionId = json.string("versionId"),
            versionLabel = json.string("versionLabel"),
            scriptId = json.string("scriptId"),
            scriptLabel = json.string("scriptLabel"),
            versionUnavailable = json.bool("versionUnavailable") ?: false,
        )
    }
}

data class ReaderDualLayoutSettings(
    val secondaryEnabled: Boolean,
    /** Whether the original shows while a translation is on. Only meaningful with an active secondary; readers never hide both. */
    val originalVisible: Boolean = true,
    /**
     * Script the original is transliterated into for this visit, when the
     * reader is outside the library (whose pick is the app-wide script map).
     * Null shows the text as written.
     */
    val originalScriptId: String? = null,
    val primary: ReaderSlotConfig,
    val secondary: ReaderSlotConfig,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("secondaryEnabled", secondaryEnabled)
        put("originalVisible", originalVisible)
        put("originalScriptId", originalScriptId)
        put("primary", primary.toJson())
        put("secondary", secondary.toJson())
    }

    fun encode(): String = toJson().toString()

    companion object {
        val INITIAL = ReaderDualLayoutSettings(
            secondaryEnabled = false,
            primary = ReaderSlotConfig(languageCode = "en", languageLabel = "English"),
            secondary = ReaderSlotConfig.EMPTY,
        )

        fun fromJson(json: JsonObject) = ReaderDualLayoutSettings(
            secondaryEnabled = json.bool("secondaryEnabled") ?: false,
            originalVisible = json.bool("originalVisible") ?: true,
            originalScriptId = json.string("originalScriptId"),
            primary = ReaderSlotConfig.fromJson(json.obj("primary") ?: JsonObject(emptyMap())),
            secondary = ReaderSlotConfig.fromJson(json.obj("secondary") ?: JsonObject(emptyMap())),
        )

        /** Never throws: a corrupt value reads as [INITIAL]. */
        fun decode(source: String): ReaderDualLayoutSettings =
            (runCatching { Json.parseToJsonElement(source) }.getOrNull() as? JsonObject)?.let(::fromJson) ?: INITIAL
    }
}

/**
 * What a reader changed in one layout context (event, chant or plan), and
 * nothing else: every field is null until the person touches it, so the
 * initial-layout resolver keeps deciding the rest.
 *
 * [scripts] is keyed by source language; a key whose value is null is a
 * deliberate "as written", which is different from no pick at all.
 *
 * [translationVersions] holds the translation edition picked for each text
 * (keyed by the edition the reader was opened with), oldest first, capped at
 * [MAX_TRANSLATION_VERSIONS].
 */
data class ReaderContextLayoutPrefs(
    val originalVisible: Boolean? = null,
    val translationOn: Boolean? = null,
    val translationLanguage: String? = null,
    val scripts: Map<String, String?> = emptyMap(),
    val translationVersions: Map<String, String> = emptyMap(),
) {
    fun hasScriptFor(language: String): Boolean = language in scripts

    fun scriptFor(language: String): String? = scripts[language]

    fun translationVersionFor(textId: String): String? = translationVersions[textId]

    /** Records [scriptId] (null = as written) for [language]. */
    fun withScript(language: String, scriptId: String?) = copy(scripts = scripts + (language to scriptId))

    /** Records [versionId] as the translation edition picked for [textId], as the newest entry, dropping the oldest past the cap. */
    fun withTranslationVersion(textId: String, versionId: String): ReaderContextLayoutPrefs {
        val versions = LinkedHashMap(translationVersions).apply {
            remove(textId)
            put(textId, versionId)
        }
        return copy(translationVersions = versions.entries.drop((versions.size - MAX_TRANSLATION_VERSIONS).coerceAtLeast(0)).associate { it.key to it.value })
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("originalVisible", originalVisible)
        put("translationOn", translationOn)
        put("translationLanguage", translationLanguage)
        put("scripts", scriptsJson())
        put("translationVersions", JsonObject(translationVersions.mapValues { JsonPrimitive(it.value) }))
    }

    /** Server shape (`preferences.reader.<context>`): what was never picked is left out. A null in [scripts] stays, because it is a pick ("as written"). */
    fun toWire(): JsonObject = buildJsonObject {
        originalVisible?.let { put("original_visible", it) }
        translationOn?.let { put("translation_on", it) }
        translationLanguage?.let { put("translation_language", it) }
        if (scripts.isNotEmpty()) put("scripts", scriptsJson())
        if (translationVersions.isNotEmpty()) put("translation_versions", JsonObject(translationVersions.mapValues { JsonPrimitive(it.value) }))
    }

    fun encode(): String = toJson().toString()

    private fun scriptsJson() = JsonObject(scripts.mapValues { (_, id) -> id?.let(::JsonPrimitive) ?: JsonNull })

    companion object {
        val EMPTY = ReaderContextLayoutPrefs()

        /** How many texts keep their picked translation edition; the text whose pick changed longest ago is forgotten first. */
        const val MAX_TRANSLATION_VERSIONS = 50

        /** A stored value of the wrong type reads as "no pick" rather than throwing. */
        fun fromJson(json: JsonObject): ReaderContextLayoutPrefs = ReaderContextLayoutPrefs(
            originalVisible = json.bool("originalVisible"),
            translationOn = json.bool("translationOn"),
            translationLanguage = json.string("translationLanguage"),
            scripts = json.obj("scripts").orEmpty().mapNotNull { (language, value) ->
                when {
                    value is JsonNull -> language to null
                    value is JsonPrimitive && value.isString -> language to value.content
                    else -> null
                }
            }.toMap(),
            translationVersions = json.obj("translationVersions").orEmpty().mapNotNull { (textId, value) ->
                (value as? JsonPrimitive)?.takeIf { it.isString }?.let { textId to it.content }
            }.toMap(),
        )

        /** Reads [toWire]'s output, tolerating anything unexpected as [fromJson] does. */
        fun fromWire(json: JsonObject) = fromJson(
            JsonObject(
                mapOf(
                    "originalVisible" to (json["original_visible"] ?: JsonNull),
                    "translationOn" to (json["translation_on"] ?: JsonNull),
                    "translationLanguage" to (json["translation_language"] ?: JsonNull),
                    "scripts" to (json["scripts"] ?: JsonNull),
                    "translationVersions" to (json["translation_versions"] ?: JsonNull),
                ),
            ),
        )

        /** Never throws: a corrupt value reads as no picks. */
        fun decode(source: String): ReaderContextLayoutPrefs =
            (runCatching { Json.parseToJsonElement(source) }.getOrNull() as? JsonObject)?.let(::fromJson) ?: EMPTY
    }
}
