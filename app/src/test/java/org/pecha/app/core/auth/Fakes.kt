package org.pecha.app.core.auth

import java.util.Base64
import kotlinx.coroutines.CompletableDeferred

/** An unsigned JWT that expires [expiresInSeconds] from now. */
fun jwt(expiresInSeconds: Long = 3600, sub: String = "user-1", tag: String = "a"): String {
    fun seg(json: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
    val exp = System.currentTimeMillis() / 1000 + expiresInSeconds
    return "${seg("""{"alg":"HS256"}""")}.${seg("""{"sub":"$sub","exp":$exp,"tag":"$tag"}""")}.sig"
}

class FakeSecureValues : SecureValues {
    val map = mutableMapOf<String, String>()
    var reads = 0
    var failReads: Exception? = null
    var failWrites: Exception? = null

    override fun get(key: String): String? {
        reads++
        failReads?.let { throw it }
        return map[key]
    }

    override fun put(key: String, value: String) {
        failWrites?.let { throw it }
        map[key] = value
    }

    override fun remove(key: String) {
        map.remove(key)
    }
}

class FakeSessionTokenStore(var tokens: SessionTokens? = null) : SessionTokenStore {
    var readError: Exception? = null

    override suspend fun read(): SessionTokens? {
        readError?.let { throw it }
        return tokens
    }

    override suspend fun write(tokens: SessionTokens) {
        this.tokens = tokens
    }

    override suspend fun clear() {
        tokens = null
    }
}

class FakeGuestKeys : GuestDeviceKeyStore {
    var key = "k".repeat(40)
    var replaced = 0
    var cleared = false
    var clears = 0
    var clearError: Exception? = null

    override suspend fun readOrCreate() = key

    override suspend fun replace(): String {
        replaced++
        key = "r".repeat(40)
        return key
    }

    override suspend fun clear() {
        clears++
        clearError?.let { throw it }
        cleared = true
    }
}

class FakeFirebaseSignIn : FirebaseSignIn {
    /** A [FirebaseProof] to return, or an exception to throw. */
    var google: Any = FirebaseProof("firebase-google", "Tenzin", "Dolma")
    var phoneStart: Any = PhoneVerificationStart.CodeSent("v-1", PhoneResendToken(7), null)
    var smsCode: Any = FirebaseProof("firebase-phone")
    var smsCodeSignIns = 0
    val verified = mutableListOf<String>()
    var lastResendToken: PhoneResendToken? = null
    var providerSignOuts = 0

    @Suppress("UNCHECKED_CAST")
    private fun <T> answer(value: Any): T = if (value is Exception) throw value else value as T

    override suspend fun signInWithGoogle(host: SignInHost): FirebaseProof = answer(google)

    override suspend fun verifyPhoneNumber(host: SignInHost, phoneNumber: String, resendToken: PhoneResendToken?): PhoneVerificationStart {
        verified += phoneNumber
        lastResendToken = resendToken
        return answer(phoneStart)
    }

    override suspend fun signInWithSmsCode(verificationId: String, smsCode: String): FirebaseProof {
        smsCodeSignIns++
        return answer(this.smsCode)
    }

    override suspend fun signOutProviders() {
        providerSignOuts++
    }
}

object TestHost : SignInHost

class FakeAuthPrefs : AuthPrefs {
    override var isGuestMode = false
    override var isGuestAccount = false
    override var currentUserId: String? = null
    val stored = mutableMapOf<String, Any>()

    override fun string(key: String) = stored[key] as? String

    override fun putString(key: String, value: String?) {
        if (value == null) stored.remove(key) else stored[key] = value
    }

    override fun boolean(key: String) = stored[key] as? Boolean

    override fun putBoolean(key: String, value: Boolean) {
        stored[key] = value
    }

    override fun clearIdentity() {
        isGuestMode = false
        isGuestAccount = false
        currentUserId = null
        stored.keys.removeAll(listOf(AuthPrefs.USER_DATA, AuthPrefs.SIGN_IN_METHOD))
    }

    override fun putAll(values: Map<String, Any>) {
        stored.putAll(values)
        (values[AuthPrefs.IS_GUEST_MODE] as? Boolean)?.let { isGuestMode = it }
        (values[AuthPrefs.IS_GUEST_ACCOUNT] as? Boolean)?.let { isGuestAccount = it }
        (values[AuthPrefs.CURRENT_USER_ID] as? String)?.let { currentUserId = it }
    }
}

/** Answers from queues: a value is returned, an exception thrown. */
class FakeTokenApi : AuthTokenApi {
    val refreshResults = ArrayDeque<Any>()
    val guestResults = ArrayDeque<Any>()
    var refreshCalls = 0
    val guestCalls = mutableListOf<Pair<String, String?>>()

    /** When set, a refresh waits for it. */
    var refreshGate: CompletableDeferred<Unit>? = null
    val refreshStarted = CompletableDeferred<Unit>()

    /** Each exchange takes the next: [SessionTokens], an exception, or a [CompletableDeferred] to answer later. */
    val exchangeResults = ArrayDeque<Any>()
    val exchanges = mutableListOf<Triple<String, String?, String?>>()
    val exchangeGuestTokens = mutableListOf<String?>()

    override suspend fun exchangeFirebaseToken(firebaseToken: String, firstName: String?, lastName: String?, guestToken: String?): SessionTokens {
        exchanges += Triple(firebaseToken, firstName, lastName)
        exchangeGuestTokens += guestToken
        @Suppress("UNCHECKED_CAST")
        return when (val r = synchronized(exchangeResults) { exchangeResults.removeFirst() }) {
            is SessionTokens -> r
            is CompletableDeferred<*> -> (r as CompletableDeferred<SessionTokens>).await()
            else -> throw r as Exception
        }
    }

    override suspend fun loginGuest(deviceKey: String, name: String?): GuestSession {
        guestCalls += deviceKey to name
        return when (val r = guestResults.removeFirst()) {
            is Exception -> throw r
            else -> r as GuestSession
        }
    }

    override suspend fun refreshAccessToken(refreshToken: String): String {
        refreshCalls++
        refreshStarted.complete(Unit)
        refreshGate?.await()
        return when (val r = refreshResults.removeFirst()) {
            is Exception -> throw r
            else -> r as String
        }
    }
}
