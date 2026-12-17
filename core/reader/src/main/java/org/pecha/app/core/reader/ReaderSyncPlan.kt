package org.pecha.app.core.reader

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/** The parts of the reader's settings that sync, each saved on its own. */
enum class ReaderSyncBlock { APPEARANCE, CHANT, LIST_LANGUAGE }

/**
 * The synced reader settings in their server shape (Flutter
 * `ReaderSyncBlocks`). An empty object and a null language both mean
 * "nothing picked", the same as the key being absent.
 */
data class ReaderSyncBlocks(
    val appearance: JsonObject = EMPTY_OBJECT,
    val chant: JsonObject = EMPTY_OBJECT,
    val listLanguage: String? = null,
) {
    /** The content language the chant picks were made under; null when empty or saved before it was recorded. */
    val chantLanguage: String? get() = languageOf(chant[CHANT_LANGUAGE_KEY])

    /** The chant picks without their language: what the device stores. */
    val chantPicks: JsonObject get() = JsonObject(chant - CHANT_LANGUAGE_KEY)

    /** These blocks with the chant picks marked as made under [language]. An empty block has nothing to mark. */
    fun withChantLanguage(language: String): ReaderSyncBlocks =
        if (chant.isEmpty()) this else copy(chant = JsonObject(chant + (CHANT_LANGUAGE_KEY to JsonPrimitive(language))))

    /** Key order does not matter: JSON objects compare as maps. */
    fun sameBlock(block: ReaderSyncBlock, other: ReaderSyncBlocks): Boolean = when (block) {
        ReaderSyncBlock.APPEARANCE -> appearance == other.appearance
        ReaderSyncBlock.CHANT -> chant == other.chant
        ReaderSyncBlock.LIST_LANGUAGE -> listLanguage == other.listLanguage
    }

    /** These blocks with [blocks] taken from [other]. */
    fun withBlocksFrom(other: ReaderSyncBlocks, blocks: Collection<ReaderSyncBlock>) = ReaderSyncBlocks(
        appearance = if (ReaderSyncBlock.APPEARANCE in blocks) other.appearance else appearance,
        chant = if (ReaderSyncBlock.CHANT in blocks) other.chant else chant,
        listLanguage = if (ReaderSyncBlock.LIST_LANGUAGE in blocks) other.listLanguage else listLanguage,
    )

    fun encode(): String = buildJsonObject {
        put(APPEARANCE_KEY, appearance)
        put(CHANT_KEY, chant)
        put(LIST_LANGUAGE_KEY, listLanguage)
    }.toString()

    companion object {
        const val APPEARANCE_KEY = "reader_appearance"
        const val READER_KEY = "reader"
        const val CHANT_KEY = "chant"
        const val LIST_LANGUAGE_KEY = "chant_list_language"
        const val SCHEMA_VERSION_KEY = "schema_version"

        /** Key inside the chant block for the content language its picks were made under. */
        const val CHANT_LANGUAGE_KEY = "language"

        /** The version of this structure. Bumped when its format changes. */
        const val SCHEMA_VERSION = 1

        private val EMPTY_OBJECT = JsonObject(emptyMap())

        fun fromPreferences(preferences: JsonObject) = ReaderSyncBlocks(
            appearance = objectOf(preferences[APPEARANCE_KEY]),
            chant = objectOf(objectOf(preferences[READER_KEY])[CHANT_KEY]),
            listLanguage = languageOf(preferences[LIST_LANGUAGE_KEY]),
        )

        /** The language the chant picks in a server `reader` object were made under, when it says. */
        fun chantLanguageOfReader(reader: JsonObject): String? = languageOf(objectOf(reader[CHANT_KEY])[CHANT_LANGUAGE_KEY])

        /** Whether [preferences] holds anything this sync saved, even if empty now. */
        fun hasSettings(preferences: JsonObject): Boolean =
            APPEARANCE_KEY in preferences || LIST_LANGUAGE_KEY in preferences || CHANT_KEY in objectOf(preferences[READER_KEY])

        /** Whether [preferences] was saved by a newer app in a format this one cannot read safely. */
        fun isNewerSchema(preferences: JsonObject): Boolean {
            val version = (preferences[SCHEMA_VERSION_KEY] as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull
            return version != null && version > SCHEMA_VERSION
        }

        /** Never throws: a corrupt value reads as null, as if nothing had synced. */
        fun decode(source: String?): ReaderSyncBlocks? {
            if (source.isNullOrEmpty()) return null
            val json = runCatching { Json.parseToJsonElement(source) }.getOrNull() as? JsonObject ?: return null
            return ReaderSyncBlocks(
                appearance = objectOf(json[APPEARANCE_KEY]),
                chant = objectOf(json[CHANT_KEY]),
                listLanguage = languageOf(json[LIST_LANGUAGE_KEY]),
            )
        }

        internal fun objectOf(value: JsonElement?): JsonObject = value as? JsonObject ?: EMPTY_OBJECT

        private fun languageOf(value: JsonElement?): String? =
            (value as? JsonPrimitive)?.takeIf { it.isString && it !is JsonNull }?.content?.takeIf { it.isNotBlank() }
    }
}

/** What to do with the local and server settings when a session starts. */
data class ReaderSyncPlan(
    /** Blocks to overwrite on the device with [target]. */
    val apply: Set<ReaderSyncBlock>,
    /** Blocks where the device's value should go to the server. */
    val upload: Set<ReaderSyncBlock>,
    /** The values for [apply]. */
    val target: ReaderSyncBlocks,
)

/**
 * Decides each block when [userId]'s session starts (Flutter
 * `planReaderSettingsSync`).
 *
 * - The device last synced with this account ([owner] is [userId]): a block
 *   changed since [synced] is an edit not saved yet, so it goes up. Any other
 *   block takes the server's value.
 * - The device last synced with another account: everything takes the
 *   server's value, so nothing crosses from one account to the other.
 * - The device has never synced: an account with saved settings wins, and an
 *   account with none receives the device's settings.
 *
 * Chant picks belong to one content language. When the server's were made
 * under another language than the device reads ([languageMatches] false)
 * they are left alone, unless they belong to another account, in which case
 * they are cleared.
 */
fun planReaderSettingsSync(
    userId: String,
    owner: String?,
    synced: ReaderSyncBlocks?,
    local: ReaderSyncBlocks,
    server: ReaderSyncBlocks,
    serverHasSettings: Boolean,
    languageMatches: Boolean,
): ReaderSyncPlan {
    val foreign = owner != null && owner != userId
    val lastSynced = if (owner == userId) synced else null
    val apply = mutableSetOf<ReaderSyncBlock>()
    val upload = mutableSetOf<ReaderSyncBlock>()

    for (block in ReaderSyncBlock.entries) {
        if (block == ReaderSyncBlock.CHANT && !languageMatches) {
            if (foreign) apply += block
            continue
        }
        val goesUp = if (lastSynced != null) !local.sameBlock(block, lastSynced) else !foreign && !serverHasSettings
        (if (goesUp) upload else apply) += block
    }

    return ReaderSyncPlan(
        apply = apply,
        upload = upload,
        target = ReaderSyncBlocks(
            appearance = server.appearance,
            chant = if (languageMatches) server.chant else ReaderSyncBlocks().chant,
            listLanguage = server.listLanguage,
        ),
    )
}
