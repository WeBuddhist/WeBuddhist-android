package org.pecha.app.feature.auth.ui

import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.pecha.app.feature.auth.R
import org.pecha.app.core.auth.SessionState
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.theme.LocalWbLanguage
import org.pecha.app.core.theme.WbFonts
import org.pecha.app.core.theme.wb
import org.pecha.app.core.theme.withTibetanMetrics
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon
import org.pecha.app.feature.auth.domain.LoginFailureReason
import org.pecha.app.feature.auth.domain.SignInMethod
import org.pecha.app.feature.auth.domain.text

/** The logo, app name and tagline above the sign-in buttons. Flutter `LogoLabel`. */
@Composable
fun LogoLabel() {
    val s = LocalWbStrings.current
    val onSurface = MaterialTheme.colorScheme.onSurface
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(painterResource(R.drawable.webuddhist_logo), contentDescription = null, modifier = Modifier.height(120.dp))
        Spacer(Modifier.height(12.dp))
        Text(s.appTitle, textAlign = TextAlign.Center, fontSize = 32.sp, fontWeight = FontWeight.Bold, fontFamily = WbFonts.inter, color = onSurface)
        Spacer(Modifier.height(8.dp))
        Text(
            s.onboarding_tagline,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, color = onSurface),
        )
    }
}

/**
 * The login page (Flutter `LoginPage`). Its buttons show only while the
 * person is signed out and nothing is running; otherwise a spinner, so the
 * buttons never flash while the guard moves the app on.
 */
@Composable
fun LoginPage() {
    val ui = LocalSignInUi.current
    val session by ui.session.collectAsState()
    val signingIn by ui.controller.signingIn.collectAsState()
    val unauthenticated = !signingIn && session == SessionState.SignedOut
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.wb.pageBackground).safeDrawingPadding().padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            LogoLabel()
            Spacer(Modifier.height(48.dp))
            if (unauthenticated) AuthButtons(AuthSource.LoginPage) else CircularProgressIndicator()
        }
    }
}

/** Google, Phone and "Explore as guest", for the login page and the drawer. */
@Composable
private fun AuthButtons(source: AuthSource, showGuest: Boolean = true, spacing: Int = if (source == AuthSource.LoginPage) 12 else 16) {
    val ui = LocalSignInUi.current
    val s = LocalWbStrings.current
    val scope = ui.scope
    val error by ui.controller.loginError.collectAsState()
    val lastUsed by ui.controller.lastSignInMethod.collectAsState()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        LoginErrorText(error)
        SocialLoginButton(
            label = s.continueWithGoogle,
            icon = { Image(painterResource(R.drawable.google_icon), contentDescription = null, modifier = Modifier.size(20.dp)) },
            lastUsed = SignInMethod.isLastUsed(lastUsed, SignInMethod.GOOGLE),
        ) { scope.launch { ui.controller.signInWithGoogle(ui.host) } }
        Spacer(Modifier.height(spacing.dp))
        SocialLoginButton(
            label = s.continueWithPhone,
            icon = { PhosphorIcon(Ph.deviceMobile, contentDescription = null, size = 20.dp, tint = Color.Black) },
            lastUsed = SignInMethod.isLastUsed(lastUsed, SignInMethod.PHONE),
        ) { ui.openPhoneLogin(source) }
        if (showGuest) {
            Spacer(Modifier.height(if (source == AuthSource.LoginPage) 24.dp else 16.dp))
            TextButton(
                onClick = {
                    scope.launch {
                        val signedIn = ui.continueAsGuest(source, { s }, fallBackToLocalGuest = source == AuthSource.LoginPage)
                        if (signedIn && source == AuthSource.LoginDrawer) ui.closeLoginDrawer()
                    }
                },
            ) {
                Text(s.exploreAsGuest, fontSize = 16.sp, fontWeight = FontWeight.Normal, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** A "Continue with …" pill: 56 high, white, black border. Flutter `SocialLoginButton`. */
@Composable
private fun SocialLoginButton(label: String, icon: @Composable () -> Unit, lastUsed: Boolean, onClick: () -> Unit) {
    LastUsedTag(lastUsed) {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = RoundedCornerShape(28.dp),
            border = BorderStroke(1.dp, Color.Black),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Color.Black),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        ) {
            icon()
            Spacer(Modifier.width(12.dp))
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/**
 * A small "Last used" tag on the top edge of a sign-in button: the method
 * this phone last signed in with, so people do not land in a new, empty
 * account. On the edge, not inside, so a long label never has to make room.
 * Flutter `LastUsedTag`.
 */
@Composable
fun LastUsedTag(show: Boolean, content: @Composable () -> Unit) {
    if (!show) return content()
    val scheme = MaterialTheme.colorScheme
    Box {
        content()
        Text(
            LocalWbStrings.current.login_last_used,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = (-18).dp, y = (-9).dp)
                .background(scheme.onSurface, RoundedCornerShape(10.dp))
                .border(1.5.dp, MaterialTheme.wb.pageBackground, RoundedCornerShape(10.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            color = scheme.surface,
            fontSize = 11.sp,
            lineHeight = (11 * 1.3).sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Why the last Google sign-in failed; nothing when there is nothing to say. Flutter `LoginErrorText`. */
@Composable
private fun LoginErrorText(reason: LoginFailureReason?) {
    val text = reason?.text(LocalWbStrings.current) ?: return
    Text(
        text,
        modifier = Modifier.padding(bottom = 16.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

/**
 * The sign-in sheet for guests (Flutter `LoginDrawer`): logo, title,
 * subtitle, Google and Phone, and "Explore as guest" only without a session.
 * Closes itself once there is a full account.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginDrawer() {
    val ui = LocalSignInUi.current
    if (ui.drawerFeature == null) return
    val s = LocalWbStrings.current
    val session by ui.session.collectAsState()
    val signingIn by ui.controller.signingIn.collectAsState()
    LaunchedEffect(session) { if (session.isFullAccount()) ui.closeLoginDrawer() }
    ModalBottomSheet(
        onDismissRequest = ui::closeLoginDrawer,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.wb.pageBackground,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        dragHandle = null,
    ) {
        SheetSystemBars()
        val maxHeight = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.9f).toDp() }
        Column(
            Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.padding(bottom = 24.dp).size(40.dp, 4.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f), RoundedCornerShape(2.dp)))
            Image(painterResource(R.drawable.webuddhist_logo), contentDescription = null, modifier = Modifier.size(80.dp), contentScale = ContentScale.Fit)
            Spacer(Modifier.height(24.dp))
            Text(s.auth_drawer_title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(
                s.auth_drawer_subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            if (session == SessionState.Loading || signingIn) {
                CircularProgressIndicator(Modifier.padding(vertical = 24.dp))
            } else {
                // Signed out, or a guest without an account: a guest account
                // does what was asked, no sign-in needed.
                val hasSession = session is SessionState.SignedIn || session is SessionState.GuestAccount
                AuthButtons(AuthSource.LoginDrawer, showGuest = !hasSession)
            }
        }
    }
}

/** Asks a new guest for their name and makes their guest account. Flutter `GuestNameSheet`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GuestNameSheet() {
    val ui = LocalSignInUi.current
    val request = ui.guestName ?: return
    val s = LocalWbStrings.current
    val scope = ui.scope
    var name by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<LoginFailureReason?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    fun submit() {
        if (submitting) return
        submitting = true
        error = null
        scope.launch {
            error = ui.submitGuestName(request, name)
            submitting = false
        }
    }
    ModalBottomSheet(onDismissRequest = ui::closeGuestName, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetSystemBars()
        Column(Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp).navigationBarsPadding()) {
            Text(s.guest_name_title, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                s.guest_name_subtitle,
                Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            val errorText = error?.text(s)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(GUEST_NAME_MAX_LENGTH) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                enabled = !submitting,
                singleLine = true,
                placeholder = { Text(s.guest_name_hint) },
                isError = errorText != null,
                supportingText = {
                    Row(Modifier.fillMaxWidth()) {
                        Text(errorText.orEmpty(), Modifier.weight(1f))
                        Text("${name.length}/$GUEST_NAME_MAX_LENGTH")
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { submit() }),
            )
            Spacer(Modifier.height(16.dp))
            Button(onClick = ::submit, enabled = !submitting, modifier = Modifier.fillMaxWidth()) {
                if (submitting) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(s.onboarding_continue)
            }
        }
    }
}

/** The backend keeps 50 characters of a guest's name. */
private const val GUEST_NAME_MAX_LENGTH = 50

/** Title and one line of explanation at the top of a sign-in form. Flutter `LoginFormHeader`. */
@Composable
internal fun LoginFormHeader(title: String, subtitle: String?) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (subtitle != null) {
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f))
        }
    }
}

/** The form's action: a full-width pill, black on white (inverted in dark), with a spinner while [busy]. Flutter `LoginFormButton`. */
@Composable
internal fun LoginFormButton(label: String, busy: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(28.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = scheme.onSurface,
            contentColor = scheme.surface,
            disabledContainerColor = scheme.onSurface.copy(alpha = 0.3f),
            disabledContentColor = scheme.surface,
        ),
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = scheme.surface)
        } else {
            Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.labelLarge.withTibetanMetrics(LocalWbLanguage.current))
        }
    }
}

/**
 * A sheet has its own window, and Android lays a white scrim behind the
 * system buttons there: let the sheet's colour run under them instead, with
 * icons that read on it.
 */
@Composable
private fun SheetSystemBars() {
    val dark = MaterialTheme.wb.isDark
    val view = LocalView.current
    SideEffect {
        val window = generateSequence(view.parent) { it.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window ?: return@SideEffect
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !dark
    }
}
