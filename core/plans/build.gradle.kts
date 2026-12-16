plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.plans"
}

// Plans: the models, day locks and calendar rules every plan screen, the
// routine and spaces share; the catalogue and the user's plans stored first,
// and the queue of plan actions taken offline (Room).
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
