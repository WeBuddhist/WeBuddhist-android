package org.pecha.app.core.analytics.posthog

import android.content.Context
import com.posthog.PersonProfiles
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig

/**
 * The real PostHog SDK, set up as Flutter's `PostHogAnalyticsService` and
 * the posthog_flutter plugin set it up, so dashboards see the same events.
 */
class PostHogSdkClient(
    private val context: Context,
    private val apiKey: String,
    private val host: String,
    private val debug: Boolean,
) : PostHogClient {
    override fun setup() {
        val config = PostHogAndroidConfig(projectToken = apiKey, host = host).apply {
            debug = this@PostHogSdkClient.debug
            personProfiles = PersonProfiles.IDENTIFIED_ONLY
            // AppOpenAnalytics sends these once the UI is shown; the SDK's own
            // also fire for starts with no screen (a push, an alarm).
            captureApplicationLifecycleEvents = false
            // Screens come from the screen tracker, deep links from DeepLinks.
            captureScreenViews = false
            captureDeepLinks = false
            // Our own push_notification_opened already counts every push tap.
            capturePushNotificationOpened = false
            // 4.x sends the FCM token to PostHog's push service by default. The
            // backend sends our pushes, and Flutter's 3.x SDK never shared the token.
            capturePushNotificationSubscriptions = false
            // Surveys need posthog-android-surveys-compose to show; not added yet.
            surveys = false
            // Release builds only. Avatars, banners and user uploads must not reach replay.
            sessionReplay = !this@PostHogSdkClient.debug
            sessionReplayConfig.maskAllTextInputs = true
            sessionReplayConfig.maskAllImages = true
            sessionReplayConfig.captureLogcat = false
            addBeforeSend { event ->
                event.properties?.let(::redactPii)
                event
            }
        }
        PostHogAndroid.setup(context, config)
    }

    override fun capture(event: String, properties: Map<String, Any>?) = PostHog.capture(event, properties = properties)

    override fun screen(name: String) = PostHog.screen(name)

    override fun identify(userId: String, userProperties: Map<String, Any>?, userPropertiesSetOnce: Map<String, Any>?) =
        PostHog.identify(userId, userProperties = userProperties, userPropertiesSetOnce = userPropertiesSetOnce)

    override fun reset() = PostHog.reset()

    override fun register(key: String, value: Any) = PostHog.register(key, value)
}
