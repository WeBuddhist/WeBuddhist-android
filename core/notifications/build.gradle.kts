plugins {
    alias(libs.plugins.wb.android.compose)
    alias(libs.plugins.wb.hilt)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "org.pecha.app.core.notifications"
}

// Notifications: channels and id scheme, the permission prompt, daily local
// reminders (AlarmManager) and FCM push with device registration. No screens;
// Compose only for rememberNotificationPermissionRequest.
dependencies {
    api(project(":core:common"))
    implementation(project(":core:network"))
    implementation(project(":core:auth"))
    implementation(project(":core:navigation"))
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.lifecycle.process)

    testImplementation(project(":core:testing"))
}
