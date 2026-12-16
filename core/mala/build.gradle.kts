plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.mala"
}

// Mala: the preset catalogue (stored first), the user's and spaces' counts
// (Room, sent by MalaSyncEngine), bead and deity appearance, a space's own
// malas and its mala requests. No screens.
dependencies {
    api(project(":core:common"))
    // MantraText, shared with space accumulations.
    api(project(":core:spaces"))
    api(project(":core:cache"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
