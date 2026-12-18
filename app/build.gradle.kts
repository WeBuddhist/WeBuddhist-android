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
// env/<env>.properties; a missing file leaves them empty.
val envKeys = listOf(
    "BASE_API_URL", "ENVIRONMENT",
    "LIBRARY_API_URL", "LIBRARY_CHANTS_TAG_ID", "LIBRARY_API_KEY",
    "POSTHOG_API_KEY", "POSTHOG_HOST", "POSTHOG_ENABLED",
    "CLARITY_PROJECT_ID", "CLARITY_ENABLED",
    "LOCATIONIQ_TOKEN", "STT_API_URL",
    "LEARN_TAB_ENABLED", "REELS_API_BASE_URL",
)

// There is one app, org.pecha.app; the environment only picks the backend
// and its keys. Debug builds use dev and release builds prod, unless set per
// build with `-PwbEnv=staging`, or for every build, including Android Studio
// runs, with `wb.env=staging` in local.properties.
val envOverride = ((findProperty("wbEnv") as String?) ?: localProperties.getProperty("wb.env"))
    ?.trim()?.takeIf { it.isNotEmpty() }
    ?.also { require(it in setOf("dev", "staging", "prod")) { "wbEnv must be dev, staging or prod, got '$it'" } }

fun com.android.build.api.dsl.VariantDimension.env(default: String) {
    val p = props("env/${envOverride ?: default}.properties")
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
        // The link hosts ({name}.airbridge.io, .abr.ge): "webuddhist" in every
        // Flutter flavor, so a build without Airbridge credentials still
        // registers the right ones.
        manifestPlaceholders["airbridgeAppName"] = "webuddhist"
        resValue("string", "app_name", "WeBuddhist")
    }

    // The Play upload key, the one the Flutter app signs prod with. CI sets
    // CM_KEYSTORE_*; locally the `prod.` entries of the Flutter app's
    // key.properties are used.
    val ciKeystore = System.getenv("CM_KEYSTORE_PATH")
    val isCi = !ciKeystore.isNullOrBlank()
    val uploadKey = if (isCi) ciKeystore else keystoreProperties["prod.storeFile"]?.toString()
    signingConfigs {
        if (!uploadKey.isNullOrBlank()) {
            create("upload") {
                storeFile = file(uploadKey)
                storePassword = if (isCi) System.getenv("CM_KEYSTORE_PASSWORD")
                    else keystoreProperties["prod.storePassword"]?.toString()
                keyAlias = if (isCi) System.getenv("CM_KEY_ALIAS")
                    else keystoreProperties["prod.keyAlias"]?.toString()
                keyPassword = if (isCi) System.getenv("CM_KEY_PASSWORD")
                    else keystoreProperties["prod.keyPassword"]?.toString()
            }
        }
    }

    buildTypes {
        debug {
            env("dev")
        }
        release {
            env("prod")
            signingConfigs.findByName("upload")?.let { signingConfig = it }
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
        resValues = true // app_name; off by default since AGP 9
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    // :app only assembles: the activity, the NavHost that calls each
    // feature's graph, the bottom bar, BuildConfig (as AppConfig) and the
    // debug screens.
    implementation(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))
    implementation(project(":core:migration"))
    implementation(project(":core:theme"))
    implementation(project(":core:l10n"))
    implementation(project(":core:reader"))
    implementation(project(":core:ui"))
    implementation(project(":core:navigation"))
    implementation(project(":core:deeplink"))
    implementation(project(":core:share"))
    implementation(project(":core:traditions"))
    // Shared data the features read; here so Hilt installs their bindings in the app graph.
    implementation(project(":core:realtime"))
    implementation(project(":core:cache"))
    implementation(project(":core:spaces"))
    implementation(project(":core:chat"))
    implementation(project(":core:practice"))
    implementation(project(":core:plans"))
    implementation(project(":core:mala"))
    implementation(project(":core:timer"))
    implementation(project(":core:notifications"))
    implementation(project(":core:analytics"))
    implementation(project(":feature:auth"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:home"))
    implementation(project(":feature:practice"))
    implementation(project(":feature:connect"))
    implementation(project(":feature:more"))
    implementation(project(":feature:learn"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.play.app.update)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)
    implementation(libs.firebase.auth)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
