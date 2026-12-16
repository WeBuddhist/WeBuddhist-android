plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.spaces"
}

// Spaces (groups), their members, events, posts and accumulators: the data
// the space, connect, chat, home and calendar features share.
dependencies {
    api(project(":core:common"))
    api(project(":core:cache"))
    api(project(":core:realtime"))
    api(project(":core:plans"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
