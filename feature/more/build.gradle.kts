plugins {
    alias(libs.plugins.wb.android.feature)
}

android {
    namespace = "org.pecha.app.feature.more"
}

// Flutter `features/more`: the Me tab, settings, profile, about, legal.
dependencies {
    implementation(project(":core:auth"))
}
