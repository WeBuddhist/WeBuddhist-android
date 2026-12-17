plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.library"
}

// The public library (texts) API: texts, editions, segments, tables of
// contents, alignments, recordings and search, composed into what the
// reader, segment panels, reader settings and chant lists need. No screens.
dependencies {
    api(project(":core:common"))
    implementation(project(":core:network"))

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
