plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.timer"
}

// Preset and user timers: what the timer feature, routines and bookmarks
// share. The model, the API, the stored list, and the queue of finished
// sessions not yet sent (Room).
dependencies {
    api(project(":core:common"))
    api(project(":core:cache"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
