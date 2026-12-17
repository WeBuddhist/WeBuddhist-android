plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.practice"
}

// Routines, bookmarks, recitations and recitation collections: the data the
// practice, home, plans, mala, timer and reader features share. No screens.
dependencies {
    api(project(":core:common"))
    api(project(":core:cache"))
    api(project(":core:timer"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))
    implementation(project(":core:l10n"))
    // The chant catalogue comes from the library, narrowed to the user's traditions.
    implementation(project(":core:library"))
    implementation(project(":core:traditions"))

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
