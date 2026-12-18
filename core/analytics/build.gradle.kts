plugins {
    alias(libs.plugins.wb.android.library)
    alias(libs.plugins.wb.hilt)
}

android {
    namespace = "org.pecha.app.core.analytics"
}

// Product analytics (PostHog, Clarity) behind one AnalyticsService that
// features inject (Flutter lib/core/analytics).
dependencies {
    api(project(":core:common"))
    implementation(libs.posthog.android)
    implementation(libs.clarity)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    testImplementation(project(":core:testing"))
}
