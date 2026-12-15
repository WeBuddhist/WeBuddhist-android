plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.migration"
}

// Moves what the Flutter app stored (session, theme, language) on the first
// launch after the update. Losing the session here is a release blocker.
dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:auth"))
    implementation(project(":core:theme"))
    implementation(project(":core:l10n"))
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))
}
