package org.pecha.app.feature.auth.ui

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.compose.ui.window.DialogProperties
import androidx.core.os.ConfigurationCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.pecha.app.core.auth.PhoneResendToken
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.theme.AppColors
import org.pecha.app.core.theme.wb
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon
import org.pecha.app.feature.auth.domain.LoginFailureReason
import org.pecha.app.feature.auth.domain.PhoneCodeStart
import org.pecha.app.feature.auth.domain.text

/**
 * Phone sign-in: a number, then the code Firebase texts to it. Flutter
 * `PhoneLoginScreen`. Opens over everything, the drawer included, and closes
 * itself once there is a full account. No leaving while a code is being
 * sent or checked: the answer would still arrive, and could sign in someone
 * who thought they had backed out.
 */
@Composable
fun PhoneLoginOverlay() {
    val ui = LocalSignInUi.current
    if (ui.phoneSource == null) return
    val session by ui.session.collectAsState()
    LaunchedEffect(session) { if (session.isFullAccount()) ui.closePhoneLogin() }
    Dialog(
        onDismissRequest = ui::closePhoneLogin,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, decorFitsSystemWindows = false),
    ) {
        // A dialog has its own window: give it the app's bar icons, dark on a
        // light page, or the clock goes white on white.
        val dark = MaterialTheme.wb.isDark
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
        }
        PhoneLoginScreen(onClose = ui::closePhoneLogin)
    }
}

@Composable
private fun PhoneLoginScreen(onClose: () -> Unit) {
    val ui = LocalSignInUi.current
    val s = LocalWbStrings.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    // Start from the phone's region: the app language says nothing about where a number is from.
    var country by remember { mutableStateOf(Countries.default(ConfigurationCompat.getLocales(Resources.getSystem().configuration)[0]?.country)) }
    var number by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var resendToken by remember { mutableStateOf<PhoneResendToken?>(null) }
    var sentTo by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<LoginFailureReason?>(null) }
    var resendIn by remember { mutableIntStateOf(0) }
    var resendRound by remember { mutableIntStateOf(0) }
    var picking by remember { mutableStateOf(false) }
    val codeFocus = remember { FocusRequester() }
    val numberFocus = remember { FocusRequester() }

    // Leaving with a code requested: Android must not finish that sign-in after the person has gone.
    val pending by rememberUpdatedState(verificationId)
    DisposableEffect(Unit) { onDispose { if (pending != null) ui.controller.cancelPhoneSignIn() } }

    LaunchedEffect(resendRound) {
        if (resendRound == 0) return@LaunchedEffect
        resendIn = PHONE_RESEND_WAIT_SECONDS
        while (resendIn > 0) {
            delay(1_000)
            resendIn--
        }
    }
    LaunchedEffect(verificationId) { if (verificationId == null) numberFocus.requestFocus() else codeFocus.requestFocus() }

    fun sendCode(resend: Boolean = false) {
        if (busy) return
        val phone = if (resend) sentTo else composeE164(country.dialCode, number)
        if (phone == null) {
            error = LoginFailureReason.InvalidPhoneNumber
            return
        }
        focusManager.clearFocus()
        busy = true
        error = null
        scope.launch {
            val result = ui.controller.requestPhoneCode(ui.host, phone, if (resend) resendToken else null)
            result.fold(
                onSuccess = { start ->
                    // Verified without a code: signed in, and the screen is closing.
                    if (start is PhoneCodeStart.CodeSent) {
                        busy = false
                        verificationId = start.verificationId
                        resendToken = start.resendToken
                        sentTo = phone
                        code = ""
                        resendRound++
                    }
                },
                onFailure = {
                    busy = false
                    error = LoginFailureReason.of(it)
                },
            )
        }
    }

    fun verify() {
        val id = verificationId ?: return
        if (busy) return
        if (code.trim().length != PHONE_CODE_LENGTH) {
            error = LoginFailureReason.InvalidCode
            return
        }
        focusManager.clearFocus()
        busy = true
        error = null
        scope.launch {
            val failure = ui.controller.verifyPhoneCode(id, code.trim())
            // Signed in: the screen is closing; keep the spinner until it does.
            if (failure != null) {
                busy = false
                error = failure
            }
        }
    }

    fun changeNumber() {
        // The code for the old number may still be read by Android; the person has moved on from it.
        ui.controller.cancelPhoneSignIn()
        verificationId = null
        resendToken = null
        sentTo = null
        error = null
        resendIn = 0
        resendRound = 0
        code = ""
    }

    BackHandler { if (!busy) onClose() }

    val errorText = error?.text(s)
    Box(Modifier.fillMaxSize().background(MaterialTheme.wb.pageBackground).safeDrawingPadding().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            IconButton(onClick = { if (!busy) onClose() }, modifier = Modifier.padding(4.dp)) {
                PhosphorIcon(Ph.arrowLeft, contentDescription = null)
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp)) {
                if (verificationId == null) {
                    LoginFormHeader(s.phone_login_title, s.phone_login_subtitle)
                    Spacer(Modifier.height(32.dp))
                    OutlinedTextField(
                        value = number,
                        onValueChange = {
                            number = filterPhoneInput(it)
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth().focusRequester(numberFocus).semantics { contentType = ContentType.PhoneNumber },
                        enabled = !busy,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.titleMedium,
                        placeholder = { Text(s.phone_login_number_hint) },
                        isError = errorText != null,
                        supportingText = errorText?.let { { Text(it) } },
                        leadingIcon = {
                            Row(
                                Modifier.clickable(enabled = !busy) { picking = true }.padding(start = 16.dp, end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(country.flag, fontSize = 22.sp)
                                Spacer(Modifier.width(6.dp))
                                Text("+${country.dialCode}", style = MaterialTheme.typography.titleMedium)
                                PhosphorIcon(Ph.caretDown, contentDescription = null, size = 16.dp)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = loginFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { sendCode() }),
                    )
                    Spacer(Modifier.height(24.dp))
                    LoginFormButton(s.phone_login_send_code, busy) { sendCode() }
                } else {
                    LoginFormHeader(s.phone_login_code_title, s.phone_login_code_subtitle(sentTo.orEmpty()))
                    Spacer(Modifier.height(32.dp))
                    OutlinedTextField(
                        value = code,
                        onValueChange = {
                            code = filterCodeInput(it)
                            error = null
                            if (code.length == PHONE_CODE_LENGTH) verify()
                        },
                        modifier = Modifier.fillMaxWidth().focusRequester(codeFocus).semantics { contentType = ContentType.SmsOtpCode },
                        enabled = !busy,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.headlineSmall.copy(letterSpacing = 8.sp, textAlign = TextAlign.Center),
                        placeholder = {
                            Text(
                                s.phone_login_code_hint,
                                Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)),
                                textAlign = TextAlign.Center,
                            )
                        },
                        isError = errorText != null,
                        supportingText = errorText?.let { { Text(it) } },
                        shape = RoundedCornerShape(12.dp),
                        colors = loginFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { verify() }),
                    )
                    Spacer(Modifier.height(24.dp))
                    LoginFormButton(s.phone_login_verify, busy) { verify() }
                    Spacer(Modifier.height(8.dp))
                    val onSurface = MaterialTheme.colorScheme.onSurface
                    TextButton(onClick = { sendCode(resend = true) }, enabled = resendIn <= 0 && !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(if (resendIn > 0) s.phone_login_resend_in(resendIn) else s.phone_login_resend, color = onSurface.copy(alpha = if (resendIn > 0 || busy) 0.38f else 1f))
                    }
                    TextButton(onClick = ::changeNumber, enabled = !busy, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(s.phone_login_change_number, color = onSurface)
                    }
                }
            }
        }
    }
    if (picking) CountryPicker(onPick = { country = it; picking = false }, onDismiss = { picking = false })
}

/** The outlined, 12-radius field of the sign-in forms. Flutter `loginFieldDecoration`. */
@Composable
private fun loginFieldColors() = MaterialTheme.wb.let { wb ->
    val idle = if (wb.isDark) AppColors.grey800 else AppColors.grey300
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = if (wb.isDark) AppColors.surfaceVariantDark else AppColors.surfaceWhite,
        unfocusedContainerColor = if (wb.isDark) AppColors.surfaceVariantDark else AppColors.surfaceWhite,
        disabledContainerColor = if (wb.isDark) AppColors.surfaceVariantDark else AppColors.surfaceWhite,
        unfocusedBorderColor = idle,
        disabledBorderColor = idle,
        focusedBorderColor = if (wb.isDark) AppColors.grey600 else AppColors.grey900,
    )
}

/** A searchable list of countries with their flag and dial code. Flutter `showCountryPicker`. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CountryPicker(onPick: (Country) -> Unit, onDismiss: () -> Unit) {
    val s = LocalWbStrings.current
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { ConfigurationCompat.getLocales(configuration)[0] ?: java.util.Locale.ENGLISH }
    var query by remember { mutableStateOf("") }
    val named = remember(locale) { Countries.all.map { it to it.name(locale) }.sortedBy { it.second } }
    val shown = remember(query, named) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) named else named.filter { (c, name) -> name.lowercase().contains(q) || c.englishName.lowercase().contains(q) || c.dialCode.startsWith(q.removePrefix("+")) || c.code.lowercase() == q }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.wb.pageBackground,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        val height = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.75f).toDp() }
        Column(Modifier.fillMaxWidth().height(height)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                singleLine = true,
                placeholder = { Text(s.phone_login_country_search) },
                leadingIcon = { PhosphorIcon(Ph.magnifyingGlass, contentDescription = null, size = 20.dp) },
                shape = RoundedCornerShape(12.dp),
                colors = loginFieldColors(),
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(Modifier.fillMaxWidth()) {
                items(shown, key = { it.first.code }) { (c, name) ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(c) }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(c.flag, fontSize = 22.sp)
                        Spacer(Modifier.width(12.dp))
                        Text("+${c.dialCode}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.width(64.dp))
                        Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
