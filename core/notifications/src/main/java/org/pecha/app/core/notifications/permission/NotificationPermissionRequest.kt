package org.pecha.app.core.notifications.permission

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch
import org.pecha.app.core.notifications.NotificationSettingsStore

@EntryPoint
@InstallIn(SingletonComponent::class)
internal interface PermissionRequestEntryPoint {
    fun status(): NotificationStatus
    fun settings(): NotificationSettingsStore
}

/**
 * Asks for the notification permission, as Flutter `requestPermission`:
 * already enabled answers true with no dialog; below Android 13 there is no
 * dialog and the answer is whether notifications are on; otherwise the ask
 * is recorded, the OS dialog runs, and a grant goes on to the exact-alarm
 * page when exact alarms are not allowed. [onResult] gets whether
 * notifications may now be shown.
 *
 * Call the returned function from a click or an effect, not during
 * composition. Features use this rather than reaching for the OS
 * permission themselves.
 */
@Composable
fun rememberNotificationPermissionRequest(onResult: (granted: Boolean) -> Unit = {}): () -> Unit {
    val context = LocalContext.current
    val deps = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, PermissionRequestEntryPoint::class.java)
    }
    val scope = rememberCoroutineScope()
    val latestOnResult = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && !deps.status().canScheduleExactAlarms()) {
            NotificationSettingsIntents.exactAlarms(context)?.let { runCatching { context.startActivity(it) } }
        }
        latestOnResult.value(granted)
    }
    return remember(launcher, deps) {
        {
            val status = deps.status()
            when {
                status.notificationsEnabled() -> latestOnResult.value(true)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> latestOnResult.value(false)
                else -> scope.launch {
                    deps.settings().markPermissionAsked()
                    launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }
}
