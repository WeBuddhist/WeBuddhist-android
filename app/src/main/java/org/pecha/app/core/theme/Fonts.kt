package org.pecha.app.core.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font as GoogleFontFont
import androidx.compose.ui.text.googlefonts.GoogleFont
import org.pecha.app.R

/**
 * Fonts per language, ported from Flutter `lib/core/theme/font_config.dart`.
 *
 * Each language has a **system** font for the interface (tabs, buttons,
 * settings) and a **content** font for text from the backend (texts, plans,
 * recitations).
 *
 * | Set | System | Content |
 * |---|---|---|
 * | Tibetan (`bo`, `tib`) | NotoSerifTibetanWB (bundled) | WBTibetanContent (bundled) |
 * | English (`en`, `tibphono`) and the fallback | Inter (bundled) | Source Serif 4 (bundled) |
 * | Traditional Chinese (`zh`) | Noto Sans TC | Noto Serif TC |
 * | Simplified Chinese (`zh-Hans`, or `zh` text with Simplified characters) | Noto Sans SC | Noto Serif SC |
 *
 * The Tibetan fonts have rewritten vertical metrics (docs/fonts/README.md):
 * never swap in upstream files. The Noto CJK fonts are 5–10 MB each, so they
 * are fetched by the Google Play services font provider rather than bundled;
 * until they arrive, or on phones without Play services, Android's own CJK
 * fallback shows. Other scripts (Devanagari, Thai, Myanmar, Sinhala) are not
 * in Inter or Source Serif 4 and fall back to the system font, as in Flutter.
 */
enum class FontSet { Tibetan, English, ChineseTraditional, ChineseSimplified }

enum class FontType {
    /** Interface: tabs, navigation, settings, buttons. */
    System,

    /** Text from the backend: texts, practice plans, recitations. */
    Content,
}

const val TIBETAN_LANGUAGE_CODE = "bo"
const val TIBETAN_ADAPTATION_LANGUAGE_CODE = "tib"
const val TIBETAN_TRANSLITERATION_LANGUAGE_CODE = "tibphono"

/** `bo` or `tib`, in any case. */
fun isTibetanLanguage(languageCode: String?): Boolean {
    val code = languageCode?.lowercase()
    return code == TIBETAN_LANGUAGE_CODE || code == TIBETAN_ADAPTATION_LANGUAGE_CODE
}

/**
 * Whether [text] in [languageCode] is set in the Simplified Chinese fonts:
 * the code says Simplified, or it says Chinese and [text] holds Simplified
 * characters (content APIs label both scripts `zh`).
 */
fun isSimplifiedChinese(languageCode: String?, text: String? = null): Boolean {
    val code = (languageCode ?: "").trim().lowercase().replace('_', '-')
    if (code == "zh-hans" || code.startsWith("zh-hans-")) return true
    if (code != "zh" && !code.startsWith("zh-") && code != "lzh") return false
    return hasSimplifiedChinese(text)
}

/**
 * The font set for a language. Pass a locale's whole tag (`zh-Hans`), not
 * just its language, and content's [text] when known.
 *
 * As in Flutter, only the exact codes listed in [FontSet]'s table match;
 * anything else, including `zh-Hant` or `zh-TW`, gets the English set.
 */
fun fontSetFor(languageCode: String?, text: String? = null): FontSet {
    if (languageCode == null) return FontSet.English
    if (isSimplifiedChinese(languageCode, text)) return FontSet.ChineseSimplified
    return when (languageCode.lowercase()) {
        TIBETAN_LANGUAGE_CODE, TIBETAN_ADAPTATION_LANGUAGE_CODE -> FontSet.Tibetan
        "zh" -> FontSet.ChineseTraditional
        else -> FontSet.English
    }
}

object WbFonts {
    val tibetanSystem = FontFamily(
        Font(R.font.noto_serif_tibetan_wb_regular, FontWeight.Normal),
        Font(R.font.noto_serif_tibetan_wb_medium, FontWeight.Medium),
        Font(R.font.noto_serif_tibetan_wb_semibold, FontWeight.SemiBold),
        Font(R.font.noto_serif_tibetan_wb_bold, FontWeight.Bold),
    )

    val tibetanContent = FontFamily(Font(R.font.wb_tibetan_content, FontWeight.Normal))

    // Variable fonts: Android 8+ picks the weight from the wght axis. Android
    // 6 and 7 cannot, so they show the default instance and Compose fakes
    // bold for 600 and up.
    val inter = variableFamily(R.font.inter, 300, 400, 500, 600, 700)
    val sourceSerif4 = variableFamily(R.font.source_serif_4, 400, 500, 600, 700)

    private val provider = GoogleFont.Provider(
        providerAuthority = "com.google.android.gms.fonts",
        providerPackage = "com.google.android.gms",
        certificates = R.array.wb_google_fonts_certs,
    )

    val notoSansTc = googleFamily("Noto Sans TC")
    val notoSerifTc = googleFamily("Noto Serif TC")
    val notoSansSc = googleFamily("Noto Sans SC")
    val notoSerifSc = googleFamily("Noto Serif SC")

    fun family(set: FontSet, type: FontType): FontFamily = when (set) {
        FontSet.Tibetan -> if (type == FontType.System) tibetanSystem else tibetanContent
        FontSet.English -> if (type == FontType.System) inter else sourceSerif4
        FontSet.ChineseTraditional -> if (type == FontType.System) notoSansTc else notoSerifTc
        FontSet.ChineseSimplified -> if (type == FontType.System) notoSansSc else notoSerifSc
    }

    /** The font for [type] text in [languageCode]; see [fontSetFor]. */
    fun family(languageCode: String?, type: FontType, text: String? = null): FontFamily =
        family(fontSetFor(languageCode, text), type)

    @OptIn(ExperimentalTextApi::class)
    private fun variableFamily(resId: Int, vararg weights: Int) = FontFamily(
        weights.map { w ->
            Font(
                resId = resId,
                weight = FontWeight(w),
                variationSettings = FontVariation.Settings(FontVariation.weight(w)),
            )
        },
    )

    private fun googleFamily(name: String) = FontFamily(
        listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map {
            GoogleFontFont(googleFont = GoogleFont(name), fontProvider = provider, weight = it)
        },
    )
}
