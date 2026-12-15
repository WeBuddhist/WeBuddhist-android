package org.pecha.app.core.error

import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * Errors worth knowing about that the app survives, recorded in Crashlytics
 * as non-fatals. Never pass tokens or personal data in [where]; only the
 * exception's class is sent, not its message, which can hold values.
 */
fun interface NonFatals {
    fun record(error: Throwable, where: String)

    companion object {
        val Log = NonFatals { error, where -> android.util.Log.w("NonFatal", "$where: ${error.javaClass.name}") }

        val Crashlytics = NonFatals { error, where ->
            Log.record(error, where)
            runCatching { FirebaseCrashlytics.getInstance().recordException(NonFatal("$where: ${error.javaClass.name}")) }
        }
    }
}

/** What Crashlytics gets in place of the real exception: where, and its class. */
private class NonFatal(message: String) : Exception(message)
