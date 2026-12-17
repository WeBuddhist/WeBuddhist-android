package org.pecha.app.core.notifications.push

/** A push from FCM: its notification block, if any, and its data payload. Flutter `PushMessage`. */
data class PushMessage(
    val title: String? = null,
    val body: String? = null,
    val data: Map<String, String> = emptyMap(),
) {
    /** Whether there is anything to show: data-only messages have neither title nor body. */
    val hasNotification: Boolean get() = !title.isNullOrEmpty() || !body.isNullOrEmpty()
}

/** How the app was when a push was tapped, for `push_notification_opened`. Flutter `PushAppState`. */
enum class PushAppState { Foreground, Background, Terminated }
