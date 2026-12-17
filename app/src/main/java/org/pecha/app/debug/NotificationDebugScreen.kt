package org.pecha.app.debug

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.ZonedDateTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.pecha.app.core.notifications.NotificationChannels
import org.pecha.app.core.notifications.NotificationIdScheme
import org.pecha.app.core.notifications.NotificationSettingsStore
import org.pecha.app.core.notifications.permission.NotificationSettingsIntents
import org.pecha.app.core.notifications.permission.NotificationStatus
import org.pecha.app.core.notifications.permission.rememberNotificationPermissionRequest
import org.pecha.app.core.notifications.reminders.Reminder
import org.pecha.app.core.notifications.reminders.ReminderAlarms

@EntryPoint
@InstallIn(SingletonComponent::class)
interface NotificationDebugEntryPoint {
    fun status(): NotificationStatus

    fun settings(): NotificationSettingsStore

    fun alarms(): ReminderAlarms
}

private fun Context.notificationDebug() = EntryPointAccessors.fromApplication(applicationContext, NotificationDebugEntryPoint::class.java)

/**
 * Debug builds only: what Android allows, the push registration, and a test
 * reminder (the diagnostic id Flutter's settings screen uses), for the
 * device check "a push and a local reminder both arrive". Until Practice
 * binds the routine, nothing else schedules a local reminder.
 */
@Composable
fun NotificationDebugScreen() {
    val context = LocalContext.current
    val deps = context.notificationDebug()
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("—") }
    var push by remember { mutableStateOf("—") }
    var token by remember { mutableStateOf<String?>(null) }
    var scheduled by remember { mutableStateOf("—") }
    var log by remember { mutableStateOf("—") }
    val askPermission = rememberNotificationPermissionRequest { log = "permission granted: $it" }

    LaunchedEffect(Unit) {
        while (true) {
            val s = deps.status()
            status = buildString {
                appendLine("notifications: ${s.notificationsEnabled()}")
                appendLine("exact alarms: ${s.canScheduleExactAlarms()}")
                appendLine("battery exempt: ${s.isBatteryOptimizationExempt()}")
                NotificationChannels.all.forEach { appendLine("channel ${it.id}: ${s.isChannelEnabled(it.id)}") }
            }.trimEnd()
            val settings = deps.settings()
            token = settings.fcmToken()
            push = "registration id: ${settings.serverId() ?: "none"}\ndevice id: ${settings.deviceId()}"
            scheduled = deps.alarms().scheduled().values.sortedBy { it.id }
                .joinToString("\n") { "${it.id} at %02d:%02d ${it.title}".format(it.hour, it.minute) }
                .ifEmpty { "none" }
            delay(1_000)
        }
    }

    fun testIn(minutes: Long) {
        val at = ZonedDateTime.now().plusMinutes(minutes)
        val reminder = Reminder(
            id = NotificationIdScheme.DIAGNOSTIC_TEST_ID,
            hour = at.hour,
            minute = at.minute,
            title = "Test reminder",
            body = "Set from the debug screen for %02d:%02d.".format(at.hour, at.minute),
        )
        scope.launch {
            deps.alarms().schedule(reminder)
            log = "test reminder set for %02d:%02d".format(at.hour, at.minute)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Android allows", style = MaterialTheme.typography.titleMedium)
        Mono(status)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = askPermission) { Text("Ask permission") }
            OutlinedButton(onClick = { context.startActivity(NotificationSettingsIntents.app(context)) }) { Text("App settings") }
            NotificationSettingsIntents.exactAlarms(context)?.let { intent ->
                OutlinedButton(onClick = { context.startActivity(intent) }) { Text("Alarms") }
            }
        }

        HorizontalDivider()
        Text("Push", style = MaterialTheme.typography.titleMedium)
        Mono(push)
        Text("FCM token (long-press to copy, then send a test from the Firebase console):", style = MaterialTheme.typography.bodySmall)
        SelectionContainer { Mono(token ?: "none yet") }

        HorizontalDivider()
        Text("Local reminder", style = MaterialTheme.typography.titleMedium)
        Text(
            "Fires once at the minute. For the reboot check, set it 5 minutes ahead and restart the phone.",
            style = MaterialTheme.typography.bodySmall,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { testIn(1) }) { Text("In 1 minute") }
            OutlinedButton(onClick = { testIn(5) }) { Text("In 5 minutes") }
            OutlinedButton(onClick = {
                scope.launch {
                    deps.alarms().cancel(NotificationIdScheme.DIAGNOSTIC_TEST_ID)
                    log = "test reminder cancelled"
                }
            }) { Text("Cancel") }
        }
        Text("Scheduled", style = MaterialTheme.typography.labelLarge)
        Mono(scheduled)
        Mono("last: $log")
    }
}

@Composable
private fun Mono(text: String) = Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
