plugins {
    alias(libs.plugins.wb.android.library)
}

android {
    namespace = "org.pecha.app.core.timer"
}

// Preset and user timers: what the timer feature, routines and bookmarks
// share. The model comes first (routines embed it); the API, the repository
// and the pending-stop queue follow in C.4 step 10.
dependencies {
    api(project(":core:common"))

    testImplementation(project(":core:testing"))
}
