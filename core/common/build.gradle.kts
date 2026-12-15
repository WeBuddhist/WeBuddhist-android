plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.common"
}

// App-wide DI pieces (AppScope, AppConfig) and the error types every layer maps to.
dependencies {
    api(libs.retrofit)
    implementation(libs.kotlinx.serialization.json)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.crashlytics)
}
