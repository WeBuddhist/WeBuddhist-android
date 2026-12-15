plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.deeplink"
}

// Flutter core/deep_linking and the Airbridge service: which route a link
// opens, when, and the app's share links.
dependencies {
    api(project(":core:navigation"))
    implementation(libs.airbridge)
}
