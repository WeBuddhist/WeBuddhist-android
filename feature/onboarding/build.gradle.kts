plugins {
    alias(libs.plugins.wb.android.feature)
}

android {
    namespace = "org.pecha.app.feature.onboarding"
}

dependencies {
    implementation(project(":core:auth"))
    implementation(project(":core:network"))
}
