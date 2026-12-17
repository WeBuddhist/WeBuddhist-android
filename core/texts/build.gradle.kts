plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.texts"
}

// What the reader reads: segments, sections, translations, commentaries,
// text details, outlines and search, served from the library and kept in
// the screen cache. No screens.
dependencies {
    api(project(":core:common"))

    testImplementation(project(":core:testing"))
}
