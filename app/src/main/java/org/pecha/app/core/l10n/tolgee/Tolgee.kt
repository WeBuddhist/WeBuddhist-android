package org.pecha.app.core.l10n.tolgee

import android.util.Log
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import org.pecha.app.core.l10n.BundledStrings.Companion.messages

/**
 * App language ↔ the tag Tolgee publishes the language under. Only the
 * fetch uses these; bundled ARBs and Android stay on the app tags.
 * Flutter: `tolgee_locale_map.dart`.
 */
object TolgeeLocaleMap {
    fun cdnTagFor(language: String): String = when {
        language == "bo" -> "bo-IN"
        language.equals("zh-Hans", ignoreCase = true) -> "zh-Hans-CN"
        language == "zh" -> "zh-Hant-TW"
        // The Tolgee project already had vi-VN, which another client may read.
        language == "vi" -> "vi-VN"
        else -> language.substringBefore('-')
    }

    fun appLanguageOf(tagOrLocaleName: String): String {
        val normalized = tagOrLocaleName.replace('_', '-')
        val lower = normalized.lowercase()
        return when {
            lower == "bo-in" || lower == "bo" -> "bo"
            lower.startsWith("zh-hans") -> "zh-Hans"
            lower.startsWith("zh") -> "zh"
            else -> normalized.substringBefore('-')
        }
    }
}

/**
 * Reads `{base}/{tag}.json` from Tolgee Content Delivery: flat JSON, public,
 * no key. Any failure is an empty map, as in Flutter's `TolgeeCdn.fetch`.
 */
class TolgeeCdn(private val client: OkHttpClient, private val baseUrl: String = BASE_URL) {
    suspend fun fetch(tag: String): Map<String, String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder().url("${baseUrl.trimEnd('/')}/$tag.json").get().build()
            client.newCall(request).execute().use { response ->
                if (response.code != 200) return@withContext emptyMap()
                val body = response.body.string()
                (json.parseToJsonElement(body) as? JsonObject)?.messages() ?: emptyMap()
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            emptyMap()
        }
    }

    companion object {
        /** The project's public Content Delivery prefix, namespace included. Flutter: `TolgeeCdn.baseUrl`. */
        const val BASE_URL = "https://cdn-tolgee.webuddhist.com/98ea5e8e6dd1af9deaa582e1908240bf/webuddhist"
        const val TIMEOUT_SECONDS = 15L

        private val json = Json
    }
}

/** The last good payload per language, so a cold start shows Tolgee's text from the first frame. */
interface TolgeeCache {
    fun read(language: String): Map<String, String>?

    fun write(language: String, strings: Map<String, String>)
}

class FileTolgeeCache(private val dir: File) : TolgeeCache {
    private fun file(language: String) = File(dir, "$language.json")

    override fun read(language: String): Map<String, String>? = try {
        file(language).takeIf { it.isFile }?.readText()
            ?.let { (Json.parseToJsonElement(it) as? JsonObject)?.messages() }
            ?.takeIf { it.isNotEmpty() }
    } catch (e: Exception) {
        Log.w(TAG, "Unreadable Tolgee cache for $language: ${e.javaClass.simpleName}")
        null
    }

    override fun write(language: String, strings: Map<String, String>) {
        try {
            dir.mkdirs()
            val tmp = File(dir, "$language.json.tmp")
            tmp.writeText(JsonObject(strings.mapValues { JsonPrimitive(it.value) }).toString())
            if (!tmp.renameTo(file(language))) {
                file(language).delete()
                tmp.renameTo(file(language))
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not save the Tolgee payload for $language: ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val TAG = "Tolgee"
    }
}

/** One language's Tolgee strings. [fetched] is false while only the saved copy is shown. */
data class TolgeePayload(val language: String, val strings: Map<String, String>, val fetched: Boolean)

/**
 * Loads Tolgee's strings for the app language and keeps them fresh. Ported
 * from Flutter `TolgeeService`:
 * - a language switch drops the previous language's strings first, so the
 *   old language never shows under the new one;
 * - a fetch for a language nobody wants any more is thrown away;
 * - [refresh] (on foreground) fetches at most every 5 minutes, keeps what is
 *   on screen while fetching and when the fetch fails or comes back empty,
 *   and publishes only a changed payload; a load that failed is retried.
 *
 * Deliberate change: the last good payload of each language is saved
 * ([TolgeeCache]) and shown at once on a switch or a cold start, then
 * replaced by the fetched one. Flutter shows the bundled text until the
 * fetch lands.
 */
class TolgeeService(
    private val fetch: suspend (cdnTag: String) -> Map<String, String>,
    private val cache: TolgeeCache,
    private val clock: () -> Long = System::currentTimeMillis,
    private val refreshIntervalMillis: Long = 5 * 60_000L,
) {
    private val _payload = MutableStateFlow<TolgeePayload?>(null)
    val payload: StateFlow<TolgeePayload?> = _payload.asStateFlow()

    private val lock = Mutex()
    @Volatile private var desired: String? = null
    private var loaded: String? = null
    private var lastFetchAt: Long? = null

    /** Shows the saved copy for [language] at once, without the network. For the first frame. */
    fun showSaved(language: String) {
        if (_payload.value?.language == language) return
        _payload.value = cache.read(language)?.let { TolgeePayload(language, it, fetched = false) }
    }

    /** Loads [language]: the saved copy at once, then the CDN. True when the CDN answered. */
    suspend fun setLanguage(language: String): Boolean {
        desired = language
        return lock.withLock { load() }
    }

    /** On return to the foreground. True when new strings were published. */
    suspend fun refresh(): Boolean = lock.withLock {
        val target = desired ?: return@withLock false // the first load owns the start
        val last = lastFetchAt
        if (last != null && clock() - last < refreshIntervalMillis) return@withLock false
        // The last load failed (offline at launch): nothing fetched to keep, so load again.
        if (loaded != target || _payload.value?.let { it.language == target && it.fetched } != true) return@withLock load()
        lastFetchAt = clock()
        val strings = fetchSafely(target)
        val current = _payload.value
        // A language switch queued behind this owns the payload now, and an
        // empty answer is a bad response, not a reason to drop every string.
        if (desired != target || strings.isEmpty() || (current?.language == target && current.strings == strings)) {
            return@withLock false
        }
        publish(target, strings)
        Log.i(TAG, "Tolgee refreshed $target (${strings.size} strings)")
        true
    }

    private suspend fun load(): Boolean {
        while (true) {
            val target = desired ?: return false
            val current = _payload.value
            if (loaded == target && current?.language == target && current.fetched) return true
            // Never the previous language's strings under this one.
            if (current?.language != target) {
                _payload.value = cache.read(target)?.let { TolgeePayload(target, it, fetched = false) }
            }
            lastFetchAt = clock()
            val strings = fetchSafely(target)
            if (desired != target) continue // the person picked another language meanwhile
            if (strings.isEmpty()) {
                Log.w(TAG, "Tolgee CDN returned no strings for ${TolgeeLocaleMap.cdnTagFor(target)}; keeping " +
                    if (_payload.value != null) "the saved copy" else "the bundled strings")
                return false
            }
            publish(target, strings)
            loaded = target
            Log.i(TAG, "Tolgee ready for $target (${strings.size} strings)")
            return true
        }
    }

    private fun publish(language: String, strings: Map<String, String>) {
        val unchanged = _payload.value?.let { it.language == language && it.strings == strings } == true
        _payload.value = TolgeePayload(language, strings, fetched = true)
        if (!unchanged) cache.write(language, strings)
    }

    private suspend fun fetchSafely(language: String): Map<String, String> = try {
        fetch(TolgeeLocaleMap.cdnTagFor(language))
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        Log.w(TAG, "Tolgee fetch failed: ${e.javaClass.simpleName}")
        emptyMap()
    }

    private companion object {
        const val TAG = "Tolgee"
    }
}
