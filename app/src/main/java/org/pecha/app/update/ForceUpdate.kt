package org.pecha.app.update

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.theme.AppColors

/**
 * Whether Google Play has a newer version, which the app must be updated
 * to before it can be used. Ported from Flutter's `upgrader` check
 * (`app_upgrade_service.dart`, `upgrade_provider.dart`), with Play's
 * in-app update API in place of the store lookup.
 *
 * - Checked at every resume ([check]), so a release published while the
 *   app is open, or a check that failed at launch, still lands.
 * - Never in a debug build, whose version is ahead of or behind the store.
 * - An install not from Play, or no Play services, reads as no update.
 */
class ForceUpdate(private val activity: ComponentActivity, private val debug: Boolean) {
    private val manager: AppUpdateManager by lazy { AppUpdateManagerFactory.create(activity) }
    private val _required = MutableStateFlow(false)
    val required: StateFlow<Boolean> = _required.asStateFlow()
    private var info: AppUpdateInfo? = null

    /** Registered with the activity, so it must be created before the activity starts. */
    private val launcher: ActivityResultLauncher<IntentSenderRequest> =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { check() }

    fun check() {
        if (debug) return
        runCatching {
            manager.appUpdateInfo
                .addOnSuccessListener { latest ->
                    info = latest
                    _required.value = isUpdateRequired(latest.updateAvailability(), debug)
                }
                .addOnFailureListener { _required.value = false }
        }.onFailure { _required.value = false }
    }

    /** Play's full-screen update when it allows one, else the Play listing (Flutter opened the store). */
    fun update() {
        val latest = info
        val started = latest != null && latest.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) && runCatching {
            manager.startUpdateFlowForResult(latest, launcher, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build())
        }.getOrDefault(false)
        if (!started) openPlayListing()
    }

    private fun openPlayListing() {
        val id = activity.packageName
        try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$id".toUri()).setPackage("com.android.vending"))
        } catch (_: ActivityNotFoundException) {
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, "https://play.google.com/store/apps/details?id=$id".toUri())) }
        }
    }

    companion object {
        /** Play has a newer version, or an update the person started is still going. Never in a debug build. */
        fun isUpdateRequired(availability: Int, debug: Boolean): Boolean = !debug && (
            availability == UpdateAvailability.UPDATE_AVAILABLE ||
                availability == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            )
    }
}

/**
 * Draws [content] and, while [required], a modal on top that cannot be
 * dismissed: back is swallowed, and the screens behind it take no taps,
 * focus or accessibility. It sits above the NavHost, so no navigation can
 * remove it. Flutter `ForceUpdateGate` + `ForceUpdateDialog`.
 */
@Composable
fun ForceUpdateGate(required: Boolean, onUpdate: () -> Unit, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        // The same tree in both states, so the NavHost is never rebuilt.
        Box(if (required) Modifier.fillMaxSize().clearAndSetSemantics {} else Modifier.fillMaxSize()) { content() }
        if (required) {
            BackHandler(enabled = true) {}
            val strings = LocalWbStrings.current
            Box(
                Modifier.fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.54f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                contentAlignment = Alignment.Center,
            ) {
                Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.padding(32.dp), tonalElevation = 6.dp) {
                    Column(Modifier.padding(24.dp)) {
                        Text(strings.force_update_title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        Spacer(Modifier.height(16.dp))
                        Text(strings.force_update_message, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = onUpdate,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(vertical = 14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AppColors.primaryDark, contentColor = AppColors.onPrimary),
                        ) {
                            Text(strings.force_update_button, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }
            }
        }
    }
}
