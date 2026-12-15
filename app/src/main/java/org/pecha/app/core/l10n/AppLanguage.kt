package org.pecha.app.core.l10n

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.Locale
import kotlinx.coroutines.flow.first

/**
 * The app's UI languages, as language tags. Simplified Chinese is the one
 * with a script (`zh-Hans`); `zh` is Traditional. Flutter: `L10n.all`,
 * `AppConfig.defaultLanguage`.
 */
object AppLanguages {
    const val DEFAULT = "en"

    val ALL = listOf("en", "bo", "zh", "zh-Hans", "hi", "mr", "mn", "ne", "th", "my", "vi", "si", "it")

    /** The supported tag [tag] names (`zh_Hans`, `ZH-hans` → `zh-Hans`), or null. */
    fun normalize(tag: String?): String? {
        val t = tag?.trim()?.replace('_', '-')?.takeIf { it.isNotEmpty() } ?: return null
        ALL.firstOrNull { it.equals(t, ignoreCase = true) }?.let { return it }
        return if (t.lowercase().startsWith("zh-hans")) "zh-Hans" else null
    }

    fun locale(tag: String): Locale = Locale.forLanguageTag(tag)

    /** The bundled ARB for [tag]: `app_zh_Hans.arb`. */
    fun arbFile(tag: String) = "app_${tag.replace('-', '_')}.arb"

    /** The bundled ARBs a lookup in [tag] falls through, as gen-l10n does. */
    fun fallbackChain(tag: String): List<String> = listOfNotNull(tag, "zh".takeIf { tag == "zh-Hans" }, DEFAULT).distinct()
}

/** Where the chosen language is kept. A fake replaces it in tests. */
interface AppLanguageStore {
    suspend fun read(): String?

    suspend fun write(tag: String)
}

private val Context.languageDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_language")

class DataStoreAppLanguageStore(context: Context) : AppLanguageStore {
    private val store = context.applicationContext.languageDataStore

    override suspend fun read(): String? = store.data.first()[KEY]

    override suspend fun write(tag: String) {
        store.edit { it[KEY] = tag }
    }

    private companion object {
        val KEY = stringPreferencesKey("locale")
    }
}
