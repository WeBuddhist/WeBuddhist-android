package org.pecha.app.core.l10n

import android.content.res.AssetManager
import java.io.FileNotFoundException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Reads a bundled ARB by file name, or null when there is none. */
fun interface ArbSource {
    fun read(fileName: String): String?
}

class AssetArbSource(private val assets: AssetManager) : ArbSource {
    override fun read(fileName: String): String? = try {
        assets.open("l10n/$fileName").use { it.readBytes().decodeToString() }
    } catch (_: FileNotFoundException) {
        null
    }
}

/** The ARBs shipped in the app (copied unchanged from Flutter), parsed once each. */
class BundledStrings(private val source: ArbSource) {
    private val parsed = mutableMapOf<String, Map<String, String>>()

    /** The tables a lookup in [language] falls through ([AppLanguages.fallbackChain]). Reads files: call off the main thread. */
    fun chain(language: String): List<Map<String, String>> = AppLanguages.fallbackChain(language).map(::table)

    @Synchronized
    fun table(language: String): Map<String, String> = parsed.getOrPut(language) {
        source.read(AppLanguages.arbFile(language))?.let(::parseArb) ?: emptyMap()
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** The messages of an ARB: string values, without `@` metadata or `@@locale`. */
        fun parseArb(text: String): Map<String, String> =
            json.parseToJsonElement(text).jsonObject.messages()

        /** String values of a flat JSON object (an ARB or a Tolgee payload), `@` keys dropped. */
        fun JsonObject.messages(): Map<String, String> = entries
            .filter { !it.key.startsWith("@") }
            .mapNotNull { (key, value) -> (value as? JsonPrimitive)?.takeIf { it.isString }?.let { key to it.content } }
            .toMap()
    }
}
