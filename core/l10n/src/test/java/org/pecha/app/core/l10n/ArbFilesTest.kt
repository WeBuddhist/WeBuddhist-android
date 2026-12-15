package org.pecha.app.core.l10n

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ARBs this app ships (copied from Flutter): every message parses, and no
 * translation uses an argument the English template does not declare. The
 * structural part of Flutter's `tolgee_sync.dart doctor`, run on our copy.
 */
class ArbFilesTest {
    private val dir = File("src/main/assets/l10n")

    private fun arb(language: String) = BundledStrings.parseArb(File(dir, AppLanguages.arbFile(language)).readText())

    private val declared: Map<String, Set<String>> by lazy {
        val en = Json.parseToJsonElement(File(dir, "app_en.arb").readText()).jsonObject
        en.keys.filter { !it.startsWith("@") }.associateWith { key ->
            en["@$key"]?.jsonObject?.get("placeholders")?.jsonObject?.keys ?: emptySet()
        }
    }

    @Test
    fun `there is an ARB for every app language`() {
        AppLanguages.ALL.forEach { assertTrue(it, File(dir, AppLanguages.arbFile(it)).isFile) }
    }

    @Test
    fun `the generated accessors cover every English key`() {
        assertEquals(declared.size, WbStrings.KEY_COUNT)
    }

    @Test
    fun `every message in every language parses`() {
        val broken = AppLanguages.ALL.flatMap { language ->
            arb(language).filter { (_, v) -> !MessageFormat.parses(v) }.map { "$language:${it.key}" }
        }
        assertEquals(emptyList<String>(), broken)
    }

    @Test
    fun `translations use only the placeholders English declares`() {
        val wrong = AppLanguages.ALL.flatMap { language ->
            arb(language).mapNotNull { (key, value) ->
                val allowed = declared[key] ?: return@mapNotNull "$language:$key (not in en)"
                val used = MessageFormat.argumentNames(value)
                (used - allowed).takeIf { it.isNotEmpty() }?.let { "$language:$key uses $it" }
            }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `every placeholder key formats in every language`() {
        val failures = AppLanguages.ALL.flatMap { language ->
            val table = StringTable(language, BundledStrings { File(dir, it).readText() }.chain(language))
            declared.filterValues { it.isNotEmpty() }.mapNotNull { (key, names) ->
                val out = table.format(key, names.associateWith { 2 })
                if (out == key) "$language:$key" else null
            }
        }
        assertEquals(emptyList<String>(), failures)
    }
}
