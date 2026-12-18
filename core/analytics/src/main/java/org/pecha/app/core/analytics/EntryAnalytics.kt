package org.pecha.app.core.analytics

import java.time.LocalTime
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import org.pecha.app.core.di.AppScope

/** App state when a push was tapped, carried on `push_notification_opened`. */
enum class PushAppState { FOREGROUND, BACKGROUND, TERMINATED }

/** Whose permission dialog was shown, carried on the permission events. Always Android here; kept so the values match Flutter's. */
enum class NotificationOs { ANDROID, IOS }

/** Minutes since the last daily occurrence of [scheduledMinuteOfDay]: a reminder tapped after midnight still counts from the evening before. */
fun minutesSinceScheduled(scheduledMinuteOfDay: Int, now: LocalTime): Int {
    val nowMinute = now.hour * 60 + now.minute
    return Math.floorMod(nowMinute - scheduledMinuteOfDay, 24 * 60)
}

/**
 * Product analytics for the ways into the app: deep links, notification taps
 * and the OS notification permission (Flutter `entry_analytics.dart`). One
 * method per tracked action; each fires and forgets, after the link or tap
 * was actually routed.
 */
class EntryAnalytics @Inject constructor(
    private val analytics: AnalyticsService,
    @AppScope private val scope: CoroutineScope,
) {
    /**
     * A deep link was routed to a screen. [source] is the handler that got it
     * (`app_links` or `airbridge`). The `utm_*` values are the link's own,
     * sent only when it had them.
     */
    fun deepLinkOpened(
        source: String,
        routeKind: String,
        targetId: String?,
        utmSource: String? = null,
        utmMedium: String? = null,
        utmCampaign: String? = null,
    ) = track(
        AnalyticsEvents.DEEP_LINK_OPENED,
        buildMap {
            put(AnalyticsProperties.SOURCE, source)
            put(AnalyticsProperties.ROUTE_KIND, routeKind)
            put(AnalyticsProperties.TARGET_ID, targetId)
            if (utmSource != null) put(AnalyticsProperties.UTM_SOURCE, utmSource)
            if (utmMedium != null) put(AnalyticsProperties.UTM_MEDIUM, utmMedium)
            if (utmCampaign != null) put(AnalyticsProperties.UTM_CAMPAIGN, utmCampaign)
        },
    )

    /**
     * A push tap was routed. [sessionType] and [sourceId] are the payload's
     * own values, null when it carried none; [notificationId] and [campaign]
     * are left out until the backend sends them.
     */
    fun pushNotificationOpened(
        appState: PushAppState,
        sessionType: String?,
        sourceId: String?,
        notificationId: String? = null,
        campaign: String? = null,
    ) = track(
        AnalyticsEvents.PUSH_NOTIFICATION_OPENED,
        buildMap {
            put(AnalyticsProperties.SESSION_TYPE, sessionType)
            put(AnalyticsProperties.SOURCE_ID, sourceId)
            put(AnalyticsProperties.APP_STATE, appState.name.lowercase())
            if (notificationId != null) put(AnalyticsProperties.NOTIFICATION_ID, notificationId)
            if (campaign != null) put(AnalyticsProperties.CAMPAIGN, campaign)
        },
    )

    /** A local notification tap was handled. [type] is the routine item type (`recitation`, `timer`, ...) or `timer_session`. */
    fun localNotificationOpened(type: String, minutesAfterScheduled: Int? = null) = track(
        AnalyticsEvents.LOCAL_NOTIFICATION_OPENED,
        mapOf(AnalyticsProperties.TYPE to type, AnalyticsProperties.MINUTES_AFTER_SCHEDULED to minutesAfterScheduled),
    )

    /** The OS notification dialog is being shown. */
    fun notificationPermissionPrompted(os: NotificationOs = NotificationOs.ANDROID) =
        track(AnalyticsEvents.NOTIFICATION_PERMISSION_PROMPTED, mapOf(AnalyticsProperties.OS to os.name.lowercase()))

    /** The dialog returned: `notification_permission_granted` or `_denied`. */
    fun notificationPermissionAnswered(granted: Boolean, os: NotificationOs = NotificationOs.ANDROID) = track(
        if (granted) AnalyticsEvents.NOTIFICATION_PERMISSION_GRANTED else AnalyticsEvents.NOTIFICATION_PERMISSION_DENIED,
        mapOf(AnalyticsProperties.OS to os.name.lowercase()),
    )

    private fun track(event: String, properties: Map<String, Any?>) = analytics.trackInBackground(scope, event, properties)
}
