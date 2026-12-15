plugins {
    alias(libs.plugins.wb.android.compose)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.l10n"
}

// The bundled Flutter ARBs (src/main/assets/l10n, the same keys as the
// shared Tolgee project), the Tolgee override and the app language.
dependencies {
    api(project(":core:common"))
    api(project(":core:theme"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.okhttp.mockwebserver)
}

// ---------- UI strings ----------
// WbStrings: one member per key of the bundled app_en.arb (the Flutter ARBs,
// copied unchanged into assets/l10n), so screens read `strings.sign_in` and
// `strings.ai_greeting(name)` with the same names as Flutter. Generated on
// every build, never committed, so it cannot drift from the ARB.
abstract class GenerateWbStrings : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val templateArb: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        @Suppress("UNCHECKED_CAST")
        val arb = groovy.json.JsonSlurper().parse(templateArb.get().asFile, "UTF-8") as Map<String, Any?>
        val keys = arb.keys.filter { !it.startsWith("@") }
        fun kdoc(text: String) = text.replace("*/", "*&#47;").replace("\n", " ").trim()
        val members = keys.joinToString("\n\n") { key ->
            @Suppress("UNCHECKED_CAST")
            val meta = arb["@$key"] as? Map<String, Any?> ?: emptyMap()
            @Suppress("UNCHECKED_CAST")
            val placeholders = meta["placeholders"] as? Map<String, Map<String, Any?>> ?: emptyMap()
            val doc = (meta["description"] as? String)?.takeIf { it.isNotBlank() }?.let { "    /** ${kdoc(it)} */\n" } ?: ""
            if (placeholders.isEmpty()) {
                "$doc    val $key: String get() = lookup.text(\"$key\")"
            } else {
                val params = placeholders.entries.joinToString(", ") { (name, p) ->
                    val type = when ((p["type"] as? String)?.lowercase()) {
                        "int" -> "Int"
                        "num", "double" -> "Double"
                        else -> "String"
                    }
                    "$name: $type"
                }
                val args = placeholders.keys.joinToString(", ") { "\"$it\" to $it" }
                "$doc    fun $key($params): String = lookup.format(\"$key\", mapOf($args))"
            }
        }
        val dir = outputDir.get().asFile.resolve("org/pecha/app/core/l10n")
        dir.mkdirs()
        dir.resolve("WbStrings.kt").writeText(
            """
            |// Generated from assets/l10n/app_en.arb by :core:l10n:generateWbStrings. Do not edit.
            |@file:Suppress("PropertyName", "FunctionName", "ktlint")
            |
            |package org.pecha.app.core.l10n
            |
            |/** The app's UI strings in the current language; keys and placeholders as in `app_en.arb`. */
            |class WbStrings(internal val lookup: StringLookup) {
            |    /** The language these strings are in, as an app language tag (`bo`, `zh-Hans`). */
            |    val stringsLanguage: String get() = lookup.language
            |
            |$members
            |
            |    companion object {
            |        /** How many keys `app_en.arb` has; a test checks the lookup layer serves them all. */
            |        const val KEY_COUNT = ${keys.size}
            |    }
            |}
            |""".trimMargin(),
        )
    }
}

val generateWbStrings = tasks.register<GenerateWbStrings>("generateWbStrings") {
    templateArb.set(layout.projectDirectory.file("src/main/assets/l10n/app_en.arb"))
    outputDir.set(layout.buildDirectory.dir("generated/wbstrings"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(generateWbStrings, GenerateWbStrings::outputDir)
    }
}
