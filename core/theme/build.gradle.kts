plugins {
    alias(libs.plugins.wb.android.compose)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.theme"
}

// Colours, type and the WeBuddhist Tibetan font builds (res/font, with
// rewritten vertical metrics: never swap in upstream files).
dependencies {
    api(project(":core:common"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.compose.ui.text.google.fonts)
}
