package org.pecha.app.core.analytics.clarity

import android.content.Context
import com.microsoft.clarity.Clarity
import com.microsoft.clarity.ClarityConfig
import com.microsoft.clarity.models.LogLevel

/** The real Microsoft Clarity SDK. */
class ClaritySdkClient(
    private val context: Context,
    private val projectId: String,
    private val debug: Boolean,
) : ClarityClient {
    override fun start(): Boolean {
        val config = ClarityConfig(projectId).apply { logLevel = if (debug) LogLevel.Info else LogLevel.None }
        return Clarity.initialize(context, config) == true
    }

    override fun setCustomUserId(userId: String) {
        Clarity.setCustomUserId(userId)
    }

    override fun setCustomTag(key: String, vararg values: String) {
        Clarity.setCustomTag(key, *values)
    }

    override fun sendCustomEvent(event: String) {
        Clarity.sendCustomEvent(event)
    }

    override fun setCurrentScreenName(name: String) {
        Clarity.setCurrentScreenName(name)
    }

    override fun startNewSession() {
        Clarity.startNewSession {}
    }
}
