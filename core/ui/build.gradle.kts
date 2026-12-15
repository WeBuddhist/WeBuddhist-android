plugins {
    alias(libs.plugins.wb.android.compose)
}

android {
    namespace = "org.pecha.app.core.ui"
}

// Phosphor icons and the widgets shared by features.
dependencies {
    api(project(":core:theme"))
}
