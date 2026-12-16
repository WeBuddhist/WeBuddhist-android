plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.cache"
}

// The screen cache: the last good copy of each screen's data, on disk in Room.
dependencies {
    api(project(":core:common"))
    api(libs.kotlinx.serialization.json)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)

    testImplementation(project(":core:testing"))
}
