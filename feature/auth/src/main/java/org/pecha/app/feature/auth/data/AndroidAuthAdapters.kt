package org.pecha.app.feature.auth.data

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import org.pecha.app.core.error.ServerException
import org.pecha.app.feature.auth.domain.AccountDeleter
import org.pecha.app.feature.auth.domain.CustomToken
import org.pecha.app.feature.auth.domain.CustomTokenSource
import org.pecha.app.feature.auth.domain.FirebaseAuthGateway
import org.pecha.app.feature.auth.domain.LiveUpdatesDisabled

/** Firebase Auth for the live-updates session. */
class FirebaseAuthGatewayImpl(private val auth: FirebaseAuth) : FirebaseAuthGateway {
    override val currentUid: String? get() = auth.currentUser?.uid

    override val uidChanges: Flow<String?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.distinctUntilChanged()

    override suspend fun signInWithCustomToken(token: String): String =
        auth.signInWithCustomToken(token).await().user?.uid ?: error("Firebase returned no user")

    override suspend fun signOut() = auth.signOut()

    companion object {
        /** Null in a build without Firebase. */
        fun createOrNull(context: Context): FirebaseAuthGatewayImpl? =
            if (FirebaseApp.getApps(context).isEmpty()) null else FirebaseAuthGatewayImpl(FirebaseAuth.getInstance())
    }
}

/** `POST /auth/firebase-token`, with its 503 as "live updates are off here". */
class ApiCustomTokenSource(private val api: AccountApi) : CustomTokenSource {
    override suspend fun fetch(): CustomToken {
        val data = try {
            api.firebaseToken()
        } catch (e: ServerException) {
            if (e.statusCode == 503) throw LiveUpdatesDisabled()
            throw e
        }
        val token = (data["token"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        val uid = (data["uid"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        if (token.isNullOrEmpty() || uid == null) throw ServerException("Firebase token response malformed")
        return CustomToken(token, uid)
    }
}

class ApiAccountDeleter(private val api: AccountApi) : AccountDeleter {
    override suspend fun delete() {
        api.deleteAccount()
    }
}

