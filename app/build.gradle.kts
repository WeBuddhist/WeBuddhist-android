import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

fun props(path: String) = Properties().apply {
    rootProject.file(path).takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val keystoreProperties = props("key.properties")
val localProperties = props("local.properties")

// Same keys as the Flutter app's .env files. Values come from the gitignored
// env/<flavor>.properties; a missing file leaves them empty.
val envKeys = listOf(
    "BASE_API_URL", "ENVIRONMENT",
    "LIBRARY_API_URL", "LIBRARY_CHANTS_TAG_ID", "LIBRARY_API_KEY",
    "POSTHOG_API_KEY", "POSTHOG_HOST", "POSTHOG_ENABLED",
    "CLARITY_PROJECT_ID", "CLARITY_ENABLED",
    "LOCATIONIQ_TOKEN", "STT_API_URL",
    "LEARN_TAB_ENABLED", "REELS_API_BASE_URL",
)

// The backend can differ from the flavor, like the Flutter workflow of
// `flutter run --flavor prod -t lib/main_dev.dart` (app installed as
// org.pecha.app, talking to the dev backend). Set it per build with
// `-PwbEnv=dev`, or for every build, including Android Studio runs, with
// `wb.env=dev` in local.properties. Unset: each flavor uses its own env file.
val envOverride = ((findProperty("wbEnv") as String?) ?: localProperties.getProperty("wb.env"))
    ?.trim()?.takeIf { it.isNotEmpty() }
    ?.also { require(it in setOf("dev", "staging", "prod")) { "wbEnv must be dev, staging or prod, got '$it'" } }

fun com.android.build.api.dsl.ApplicationProductFlavor.env(flavor: String) {
    val p = props("env/${envOverride ?: flavor}.properties")
    envKeys.forEach { k ->
        val v = p.getProperty(k, "").trim().trim('"').replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", k, "\"$v\"")
    }
}

android {
    // The app language is chosen in the app, not by the phone, so every
    // language's Android resources (Material's own text) must be installed:
    // no per-language bundle splits.
    bundle {
        language {
            enableSplit = false
        }
    }

    namespace = "org.pecha.app"
    // compileSdk only decides which APIs the code can see. targetSdk stays 36
    // until the Android 17 behaviour changes are reviewed.
    // Compose 1.13 needs API 37.1.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "org.pecha.app"
        minSdk = 23
        targetSdk = 36
        // Must stay above the last Flutter release on Play (pubspec 2.52.0+105
        // on 2026-12-14). Check Play Console before the first upload.
        versionCode = 106
        versionName = "3.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val airbridgeName = System.getenv("AIRBRIDGE_APP_NAME")
            ?: localProperties.getProperty("airbridge.app.name", "")
        val airbridgeToken = System.getenv("AIRBRIDGE_SDK_TOKEN")
            ?: localProperties.getProperty("airbridge.app.token", "")
        buildConfigField("String", "AIRBRIDGE_APP_NAME", "\"$airbridgeName\"")
        buildConfigField("String", "AIRBRIDGE_SDK_TOKEN", "\"$airbridgeToken\"")
        manifestPlaceholders["airbridgeAppName"] = airbridgeName
    }

    // CI sets CM_KEYSTORE_*; locally key.properties is used, as in the Flutter app.
    val ciKeystore = System.getenv("CM_KEYSTORE_PATH")
    val isCi = !ciKeystore.isNullOrBlank()
    signingConfigs {
        listOf("dev", "staging", "prod").forEach { flavor ->
            val store = if (isCi) ciKeystore
                else keystoreProperties["$flavor.storeFile"]?.toString()
            if (store.isNullOrBlank()) return@forEach
            create("${flavor}Release") {
                storeFile = file(store)
                storePassword = if (isCi) System.getenv("CM_KEYSTORE_PASSWORD")
                    else keystoreProperties["$flavor.storePassword"]?.toString()
                keyAlias = if (isCi) System.getenv("CM_KEY_ALIAS")
                    else keystoreProperties["$flavor.keyAlias"]?.toString()
                keyPassword = if (isCi) System.getenv("CM_KEY_PASSWORD")
                    else keystoreProperties["$flavor.keyPassword"]?.toString()
            }
        }
    }

    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationId = "org.pecha.app.dev"
            versionNameSuffix = "-dev"
            resValue("string", "app_name", "[Dev] WeBuddhist")
            signingConfigs.findByName("devRelease")?.let { signingConfig = it }
            env("dev")
        }
        create("staging") {
            dimension = "environment"
            applicationId = "org.pecha.app.staging"
            versionNameSuffix = "-staging"
            resValue("string", "app_name", "[Stage] WeBuddhist")
            signingConfigs.findByName("stagingRelease")?.let { signingConfig = it }
            env("staging")
        }
        create("prod") {
            dimension = "environment"
            applicationId = "org.pecha.app"
            resValue("string", "app_name", "WeBuddhist")
            signingConfigs.findByName("prodRelease")?.let { signingConfig = it }
            env("prod")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // android.util.Log and friends return defaults in JVM unit tests instead of throwing.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true // flavors set app_name; off by default since AGP 9
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui.text.google.fonts)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.auth)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services)
    implementation(libs.googleid)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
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
            |// Generated from assets/l10n/app_en.arb by :app:generateWbStrings. Do not edit.
            |@file:Suppress("PropertyName", "FunctionName", "ktlint")
            |
            |package org.pecha.app.core.l10n
            |
            |/** The app's UI strings in the current language; keys and placeholders as in `app_en.arb`. */
            |class WbStrings(internal val lookup: StringLookup) {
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
