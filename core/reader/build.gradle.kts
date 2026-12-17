plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.reader"
}

// The reader's settings: what the Languages sheet offers (from the library),
// the per-context layout picks, the settings kept on the device and their
// sync with the account's copy on the server (`/users/me/settings`). No
// screens.
dependencies {
    api(project(":core:common"))
    api(project(":core:library"))
    implementation(project(":core:network"))
    implementation(project(":core:l10n"))
    implementation(libs.androidx.datastore.preferences)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
