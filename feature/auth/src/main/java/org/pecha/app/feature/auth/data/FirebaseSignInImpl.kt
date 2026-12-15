package org.pecha.app.feature.auth.data

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseException
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.AuthCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.pecha.app.core.auth.FirebaseProof
import org.pecha.app.core.auth.FirebaseSignIn
import org.pecha.app.core.auth.FirebaseSignInException
import org.pecha.app.core.auth.PhoneResendToken
import org.pecha.app.core.auth.PhoneVerificationStart
import org.pecha.app.core.auth.SignInHost
import org.pecha.app.core.auth.splitDisplayName

/** The activity a sign-in shows its sheets over. */
class ActivityHost(val activity: Activity) : SignInHost

/**
 * Google (Credential Manager) and phone sign-in through Firebase Auth.
 * Ported from Flutter `FirebaseSignInImpl`.
 */
class FirebaseSignInImpl(
    context: Context,
    /** The `default_web_client_id` google-services generates in `:app` from `google-services.json`. */
    private val googleWebClientId: String,
) : FirebaseSignIn {
    private val app = context.applicationContext
    private val credentials = CredentialManager.create(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Firebase sign-ins with an SMS code, by verification id. A code works
     * once, and on Android two tries can come at the same moment (Firebase
     * reading the SMS, and the code the keyboard fills in): the second joins
     * the first instead of failing as `session-expired`.
     */
    private val phoneSignIns = mutableMapOf<String, Deferred<FirebaseProof>>()

    private val auth: FirebaseAuth
        get() {
            if (FirebaseApp.getApps(app).isEmpty()) {
                throw FirebaseSignInException(FirebaseSignInException.NOT_CONFIGURED, "Firebase is not initialised")
            }
            return FirebaseAuth.getInstance()
        }

    private fun activityOf(host: SignInHost): Activity = (host as ActivityHost).activity

    // ========== Google ==========

    override suspend fun signInWithGoogle(host: SignInHost): FirebaseProof {
        val auth = auth
        try {
            val google = authenticateWithGoogle(activityOf(host))
            val fallback = google.displayName ?: listOfNotNull(google.givenName, google.familyName).joinToString(" ").ifEmpty { null }
            return proofFor(auth, GoogleAuthProvider.getCredential(google.idToken, null), fallbackName = fallback)
        } catch (e: GetCredentialException) {
            throw FirebaseSignInException(
                when {
                    // Still failing after the retry: an error to show, not a cancel.
                    e.isReauthFailure() -> "google-reauth-failed"
                    e is GetCredentialCancellationException -> FirebaseSignInException.CANCELLED
                    e is NoCredentialException -> "google-no-credential"
                    else -> "google-${e.type.substringAfterLast('.').lowercase()}"
                },
                e.errorMessage?.toString(),
            )
        } finally {
            scope.launch { signOutProviders() }
        }
    }

    /**
     * Google's account picker, asked a second time when Android fails the
     * first in a way the next try usually gets past (interrupted, unknown, or
     * "[16] Account reauth failed" reported as a cancel).
     */
    private suspend fun authenticateWithGoogle(activity: Activity): GoogleIdTokenCredential = try {
        requestGoogle(activity)
    } catch (e: GetCredentialException) {
        if (!(e is GetCredentialInterruptedException || e is GetCredentialUnknownException || e.isReauthFailure())) throw e
        Log.w(TAG, "Google sign-in failed (${e.javaClass.simpleName}); trying once more")
        requestGoogle(activity)
    }

    private suspend fun requestGoogle(activity: Activity): GoogleIdTokenCredential {
        val option = GetSignInWithGoogleOption.Builder(googleWebClientId).build()
        val result = credentials.getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build())
        val credential = result.credential
        if (credential !is CustomCredential || credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            throw FirebaseSignInException("missing-google-id-token", "Google returned no ID token")
        }
        return GoogleIdTokenCredential.createFrom(credential.data)
    }

    private fun GetCredentialException.isReauthFailure() =
        this is GetCredentialCancellationException && errorMessage?.contains("[16]") == true

    override suspend fun signOutProviders() {
        try {
            credentials.clearCredentialState(ClearCredentialStateRequest())
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Nothing to forget, or Google sign-in is not set up in this build.
        }
    }

    // ========== Phone ==========

    override suspend fun verifyPhoneNumber(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken?): PhoneVerificationStart {
        val auth = auth
        // A new code replaces any earlier one.
        phoneSignIns.clear()
        val started = CompletableDeferred<PhoneVerificationStart>()
        val autoVerified = CompletableDeferred<FirebaseProof?>()
        var sentVerificationId: String? = null

        val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
            override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                // Before the code screen is up: the number was verified without
                // an SMS. After: Android read the SMS itself.
                val instant = !started.isCompleted
                if (!instant && autoVerified.isCompleted) return
                val sentId = sentVerificationId
                scope.launch {
                    try {
                        val proof = if (instant || sentId == null) {
                            proofFor(auth, credential)
                        } else {
                            phoneSignIn(sentId) { proofFor(auth, credential) }.await()
                        }
                        if (instant && !started.isCompleted) {
                            started.complete(PhoneVerificationStart.AutoVerified(proof))
                        } else {
                            autoVerified.complete(proof)
                        }
                    } catch (e: Exception) {
                        if (instant) started.completeExceptionally(e) else autoVerified.complete(null) // the code can still be typed
                    }
                }
            }

            override fun onVerificationFailed(e: FirebaseException) {
                started.completeExceptionally(fromFirebase(e))
            }

            override fun onCodeSent(verificationId: String, token: PhoneAuthProvider.ForceResendingToken) {
                if (started.isCompleted) return
                sentVerificationId = verificationId
                started.complete(PhoneVerificationStart.CodeSent(verificationId, PhoneResendToken(token), autoVerified))
            }

            override fun onCodeAutoRetrievalTimeOut(verificationId: String) {
                autoVerified.complete(null)
            }
        }
        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(phoneNumber)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activityOf(host))
            .setCallbacks(callbacks)
            .apply { (resendToken?.raw as? PhoneAuthProvider.ForceResendingToken)?.let(::setForceResendingToken) }
            .build()
        PhoneAuthProvider.verifyPhoneNumber(options)
        return started.await()
    }

    override suspend fun signInWithSmsCode(verificationId: String, smsCode: String): FirebaseProof {
        val auth = auth
        return phoneSignIn(verificationId) { proofFor(auth, PhoneAuthProvider.getCredential(verificationId, smsCode)) }.await()
    }

    /** The sign-in already running (or done) for [verificationId], or a new one. A failed one is forgotten, so a mistyped code can be followed by the right one. */
    private fun phoneSignIn(verificationId: String, signIn: suspend () -> FirebaseProof): Deferred<FirebaseProof> {
        phoneSignIns[verificationId]?.let { return it }
        val proof = scope.async { signIn() }
        phoneSignIns[verificationId] = proof
        proof.invokeOnCompletion { error ->
            if (error != null) scope.launch { if (phoneSignIns[verificationId] === proof) phoneSignIns.remove(verificationId) }
        }
        return proof
    }

    // ========== Firebase ==========

    /**
     * Signs in, reads the ID token and signs out again, so a Firebase user
     * from sign-in never outlives it (it would be mistaken for the
     * live-updates user). The token stays valid for the exchange.
     */
    private suspend fun proofFor(auth: FirebaseAuth, credential: AuthCredential, fallbackName: String? = null): FirebaseProof {
        try {
            val user = auth.signInWithCredential(credential).await().user
            val idToken = user?.getIdToken(false)?.await()?.token
            if (idToken.isNullOrEmpty()) throw FirebaseSignInException("missing-id-token", "Firebase returned no ID token")
            val (first, last) = splitDisplayName(user.displayName?.trim()?.ifEmpty { null } ?: fallbackName)
            return FirebaseProof(idToken, first, last)
        } catch (e: FirebaseException) {
            throw fromFirebase(e)
        } finally {
            runCatching { auth.signOut() }
        }
    }

    /** Firebase's error as the Flutter plugin names it, e.g. `invalid-verification-code`. */
    private fun fromFirebase(e: FirebaseException): FirebaseSignInException {
        val code = when (e) {
            is FirebaseAuthException -> e.errorCode.removePrefix("ERROR_").lowercase().replace('_', '-')
            is FirebaseNetworkException -> "network-request-failed"
            is FirebaseTooManyRequestsException -> "too-many-requests"
            else -> "unknown"
        }
        val cancelled = code in setOf("canceled", "cancelled", "web-context-canceled", "web-context-cancelled", "user-cancelled")
        return FirebaseSignInException(if (cancelled) FirebaseSignInException.CANCELLED else code, e.message)
    }

    private companion object {
        const val TAG = "FirebaseSignIn"
    }
}
