package org.pecha.app.core.realtime

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.firestoreSettings
import com.google.firebase.firestore.memoryCacheSettings
import java.time.Instant
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** The only file that imports Firestore. Ported from Flutter `FirestoreRealtimeSignals`. */
class FirestoreRealtimeSignals(private val firestore: FirebaseFirestore) : RealtimeSignals {
    override fun watchDoc(path: String): Flow<SignalSnapshot> = callbackFlow {
        val registration = firestore.document(path).addSnapshotListener { doc, error ->
            when {
                error != null -> close(mapError(path, error))
                doc != null -> trySend(
                    SignalSnapshot(
                        exists = doc.exists(),
                        fields = doc.data.orEmpty().mapValues { (_, v) -> if (v is Timestamp) v.toInstantCompat() else v },
                    ),
                )
            }
        }
        awaitClose { registration.remove() }
    }

    private fun mapError(path: String, error: FirebaseFirestoreException): SignalException =
        if (error.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            SignalPermissionDenied(path)
        } else {
            SignalFailure(path, error.code.name.lowercase().replace('_', '-'), error.message)
        }

    // Firebase's own toInstant() needs API 26; java.time here is desugared.
    private fun Timestamp.toInstantCompat(): Instant = Instant.ofEpochSecond(seconds, nanoseconds.toLong())

    companion object {
        /** Named database the backend writes signals to (not `(default)`). */
        private const val DATABASE_ID = "app-backend"

        /**
         * Null where Firebase did not start. Signals are not worth disk: with
         * persistence on, every reopen first replays a stale cached copy,
         * which the field diff would take as a change.
         */
        fun createOrNull(context: Context): FirestoreRealtimeSignals? {
            if (FirebaseApp.getApps(context).isEmpty()) return null
            val firestore = FirebaseFirestore.getInstance(FirebaseApp.getInstance(), DATABASE_ID)
            firestore.firestoreSettings = firestoreSettings { setLocalCacheSettings(memoryCacheSettings {}) }
            return FirestoreRealtimeSignals(firestore)
        }
    }
}
