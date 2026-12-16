plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.mala"
}

// Mala: the preset catalogue, the user's and spaces' counts, bead and deity
// appearance, a space's own malas and its mala requests. The counts' storage
// and sync come in C.4 step 9. No screens.
dependencies {
    api(project(":core:common"))
    // MantraText, shared with space accumulations.
    api(project(":core:spaces"))
    implementation(project(":core:network"))

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
