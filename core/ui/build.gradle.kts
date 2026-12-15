plugins {
    alias(libs.plugins.wb.android.compose)
}

android {
    namespace = "org.pecha.app.core.ui"
}

// Phosphor icons and the widgets shared by features: error state,
// skeletons, avatars, images (Coil), audio controls.
dependencies {
    api(project(":core:common"))
    api(project(":core:theme"))
    api(project(":core:l10n"))
    api(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
}
