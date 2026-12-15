plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.share"
}

// Share links, the app share message and share counts (Flutter
// lib/core/services/share_url, app_share, share_count).
dependencies {
    api(project(":core:common"))
    api(project(":core:network"))

    testImplementation(libs.okhttp.mockwebserver)
}
