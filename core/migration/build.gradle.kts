plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.migration"
}

// Moves what the Flutter app stored (session, theme, language, reader and
// notification settings, and the mala
// counts, plan actions, series enrolments and timer stops not yet sent) on
// the first launch after the update. Losing the session or plan progress
// here is a release blocker.
dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:auth"))
    implementation(project(":core:theme"))
    implementation(project(":core:l10n"))
    implementation(project(":core:mala"))
    implementation(project(":core:plans"))
    implementation(project(":core:timer"))
    implementation(project(":core:reader"))
    implementation(project(":core:notifications"))
    implementation(libs.coil)
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))
}
