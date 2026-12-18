plugins {
    alias(libs.plugins.wb.android.library)
}

android {
    namespace = "org.pecha.app.core.testing"
}

// Hand-written fakes shared by more than one module's tests (testImplementation only).
dependencies {
    api(project(":core:auth"))
    api(project(":core:realtime"))
    api(project(":core:cache"))
    api(project(":core:spaces"))
    api(project(":core:chat"))
    api(project(":core:practice"))
    api(project(":core:plans"))
    api(project(":core:mala"))
    api(project(":core:timer"))
    api(project(":core:library"))
    api(project(":core:analytics"))
    // FakeLibraryApi implements the library's Retrofit API (RequestFlags) and runs on a test clock.
    api(project(":core:network"))
    implementation(libs.kotlinx.coroutines.test)
}
