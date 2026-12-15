plugins {
    alias(libs.plugins.wb.android.compose)
}

android {
    namespace = "org.pecha.app.core.navigation"
}

// Flutter's route table, the route guard, the navigator and the APIs
// features use to reach each other (routes, sign-in prompt, slots).
dependencies {
    api(libs.androidx.navigation.compose)
}
