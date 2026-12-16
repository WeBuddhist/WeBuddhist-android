plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.chat"
}

// The chat rooms list and its unread counts: what the chat feature, the
// bottom bar's badge and the space screen's chat dots share. Messages,
// prayer requests and the room screen stay in the chat feature.
dependencies {
    api(project(":core:common"))
    api(project(":core:cache"))
    api(project(":core:realtime"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))

    testImplementation(project(":core:testing"))
    testImplementation(libs.okhttp.mockwebserver)
}
