plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.traditions"
}

// The person's traditions: the codes and library tags every feature reads.
dependencies {
    api(project(":core:common"))
    api(project(":core:auth"))
    implementation(project(":core:network"))
    implementation(libs.androidx.datastore.preferences)

    testImplementation(libs.okhttp.mockwebserver)
}
