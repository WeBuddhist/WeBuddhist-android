plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.network"
}

dependencies {
    api(project(":core:common"))
    api(libs.okhttp)
    api(libs.retrofit)
    api(libs.kotlinx.serialization.json)
    implementation(libs.retrofit.kotlinx.serialization)
    api(libs.okhttp.logging) // NetworkModule.logging() is used by :core:auth

    testImplementation(libs.okhttp.mockwebserver)
}
