package org.pecha.app.debug

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.pecha.app.core.auth.AuthService
import org.pecha.app.core.auth.Jwt
import org.pecha.app.core.auth.PhoneResendToken
import org.pecha.app.core.auth.SignInHost
import org.pecha.app.core.error.Outcome
import org.pecha.app.feature.auth.data.AccountApi
import org.pecha.app.feature.auth.domain.AuthController
import org.pecha.app.feature.auth.domain.LiveUpdatesSession

@EntryPoint
@InstallIn(SingletonComponent::class)
interface AuthDebugEntryPoint {
    fun authService(): AuthService

    fun authController(): AuthController

    fun accountApi(): AccountApi

    fun liveUpdates(): LiveUpdatesSession?
}

private fun Context.authDebug() = EntryPointAccessors.fromApplication(applicationContext, AuthDebugEntryPoint::class.java)

/**
 * Debug builds only: the session as the app sees it, and a button for each
 * auth flow, for the device checks of the core foundation plan.
 */
@Composable
fun AuthDebugScreen(host: SignInHost) {
    val deps = LocalContext.current.authDebug()
    val auth = deps.authService()
    val controller = deps.authController()
    val scope = rememberCoroutineScope()
    val state by auth.state.collectAsState()
    val ready by controller.ready.collectAsState()
    val live by (deps.liveUpdates()?.state ?: remember { MutableStateFlow(null) }).collectAsState()

    var log by remember { mutableStateOf("—") }
    var tokenInfo by remember { mutableStateOf("—") }
    var guestName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("+91") }
    var code by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var resendToken by remember { mutableStateOf<PhoneResendToken?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(state) {
        while (true) {
            val stored = auth.storedTokens()
            tokenInfo = if (stored == null) {
                "no tokens"
            } else {
                val exp = Jwt.expiresAt(stored.accessToken)
                val left = exp?.let { it - System.currentTimeMillis() / 1000 }
                "sub ${Jwt.subject(stored.accessToken)}, expires in ${left?.let { "${it / 60} min ${it % 60} s" } ?: "?"}"
            }
            delay(1_000)
        }
    }

    fun run(label: String, block: suspend () -> Any?) {
        log = "$label…"
        scope.launch {
            log = try {
                "$label: ${block() ?: "done"}"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "$label failed: ${e.javaClass.simpleName}: ${e.message}"
            }
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Session", style = MaterialTheme.typography.titleMedium)
        Mono("state: $state${if (ready) "" else " (restoring)"}")
        Mono("token: $tokenInfo")
        Mono("live updates: ${live ?: "no Firebase in this build"}")
        Mono("last: $log")

        HorizontalDivider()
        Text("Guest", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { run("Continue as guest") { auth.continueAsGuest() } }) { Text("Local guest") }
            OutlinedButton(onClick = { run("Guest account") { auth.loginAsGuest().let { "user ${it.userId}, new ${it.isNew}" } } }) {
                Text("Guest account, no name")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(guestName, { guestName = it }, label = { Text("Guest name") }, modifier = Modifier.weight(1f), singleLine = true)
            Button(onClick = { run("Guest account") { auth.loginAsGuest(guestName).let { "user ${it.userId}, new ${it.isNew}" } } }) {
                Text("With name")
            }
        }

        HorizontalDivider()
        Text("Sign in", style = MaterialTheme.typography.titleMedium)
        Button(onClick = {
            run("Google") { auth.loginWithGoogle(host); "signed in, merged guest: ${auth.takeGuestMergedIntoAccount()}" }
        }) { Text("Google") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                phone, { phone = it }, label = { Text("Phone (E.164)") }, modifier = Modifier.weight(1f), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            )
            Button(onClick = {
                run("Send code") {
                    when (val start = auth.requestPhoneCode(host, phone.trim(), resendToken)) {
                        is AuthService.PhoneLoginStart.SignedIn -> "verified without a code; signed in"
                        is AuthService.PhoneLoginStart.CodeSent -> {
                            verificationId = start.verificationId
                            resendToken = start.resendToken
                            start.autoSignIn?.let { auto ->
                                scope.launch { auto.await()?.let { log = "Android read the SMS; signed in" } }
                            }
                            "code sent"
                        }
                    }
                }
            }) { Text(if (resendToken == null) "Send code" else "Resend") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                code, { code = it }, label = { Text("SMS code") }, modifier = Modifier.weight(1f), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            )
            Button(enabled = verificationId != null, onClick = {
                run("Verify code") { auth.loginWithPhoneCode(verificationId!!, code.trim()); "signed in" }
            }) { Text("Verify") }
        }
        TextButton(onClick = { auth.cancelPhoneSignIn(); verificationId = null; resendToken = null; log = "phone sign-in left" }) {
            Text("Leave phone sign-in")
        }

        HorizontalDivider()
        Text("Session tools", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { run("GET /users/info") { deps.accountApi().userInfo().keys.joinToString(prefix = "fields: ") } }) {
                Text("Protected request")
            }
            OutlinedButton(onClick = { run("Force refresh") { auth.forceRefreshAccessToken(); "new access token" } }) { Text("Force refresh") }
            OutlinedButton(onClick = { run("Corrupt token") { auth.debugCorruptAccessToken(); "next protected request gets a 401" } }) {
                Text("Corrupt access token")
            }
            OutlinedButton(onClick = { run("Restore") { controller.restore() } }) { Text("Re-run restore") }
            OutlinedButton(onClick = { run("Sign out") { controller.logout() } }) { Text("Sign out") }
            OutlinedButton(onClick = { confirmDelete = true }) { Text("Delete account") }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete this account?") },
            text = { Text("DELETE /users/info removes the account on the backend for good.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    run("Delete account") {
                        when (val result = controller.deleteAccount()) {
                            is Outcome.Success -> "deleted and signed out"
                            is Outcome.Error -> "failed: ${result.failure}"
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Mono(text: String) = Text(text, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth())
