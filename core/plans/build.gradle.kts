plugins {
    alias(libs.plugins.wb.android.library)
}

android {
    namespace = "org.pecha.app.core.plans"
}

// Plans: the models, day locks and calendar rules every plan screen, the
// routine and spaces share. The API, repositories and the pending action
// queue follow in C.4 step 6.
dependencies {
    api(project(":core:common"))

    testImplementation(project(":core:testing"))
}
