plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.reader"
}

// The reader's settings: what the Languages sheet offers (from the library),
// the per-context layout picks, and the account's copy on the server
// (`/users/me/settings`). No screens.
dependencies {
    api(project(":core:common"))
    api(project(":core:library"))
    implementation(project(":core:network"))

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
