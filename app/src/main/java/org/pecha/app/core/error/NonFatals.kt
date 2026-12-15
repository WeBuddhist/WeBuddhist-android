package org.pecha.app.core.error

/**
 * Errors worth knowing about that the app survives. Crashlytics records them
 * once it is set up; until then they go to the log. Never pass tokens or
 * personal data in [where] or the throwable's message.
 */
fun interface NonFatals {
    fun record(error: Throwable, where: String)

    companion object {
        val Log = NonFatals { error, where -> android.util.Log.w("NonFatal", "$where: ${error.javaClass.name}") }
    }
}
