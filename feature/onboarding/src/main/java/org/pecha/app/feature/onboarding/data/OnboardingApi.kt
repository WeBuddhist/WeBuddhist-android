package org.pecha.app.feature.onboarding.data

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import retrofit2.http.GET

/** The account's onboarding status (v1). */
interface OnboardingApi {
    /** `GET /users/me/onboarding`: `{has_seen_onboarding}`. */
    @GET("users/me/onboarding")
    suspend fun status(): JsonObject
}

/** `has_seen_onboarding`, false when missing, as Flutter's `OnboardingStatusModel` reads it. */
fun JsonObject.hasSeenOnboarding(): Boolean = runCatching { this["has_seen_onboarding"]?.jsonPrimitive?.booleanOrNull }.getOrNull() ?: false
