plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.auth"
}

dependencies {
    api(project(":core:common"))
    api(project(":core:network"))
    implementation(libs.androidx.core.ktx)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
