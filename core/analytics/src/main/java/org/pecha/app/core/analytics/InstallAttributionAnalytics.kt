package org.pecha.app.core.analytics

import java.util.concurrent.atomic.AtomicBoolean
import org.pecha.app.core.analytics.appopen.AppOpenStore

/**
 * Sends Airbridge's install attribution to PostHog, once per install: as an
 * `install_attributed` event, and with `$set_once` on the person, so later
 * logins and later attribution callbacks never overwrite the first source
 * (Flutter `InstallAttributionAnalytics`).
 *
 * [store] is the open tracking's, which logout does not clear and which the
 * Flutter app wrote [SENT_KEY] to, so an install that already sent its
 * attribution from Flutter does not send it again.
 */
class InstallAttributionAnalytics(
    private val analytics: AnalyticsService,
    private val store: AppOpenStore,
    /** Returns once analytics setup has run, so [canStorePersonProperties] is settled. */
    private val awaitReady: suspend () -> Unit = {},
) {
    /**
     * Set by the first call that gets past validation, before anything is
     * awaited: Airbridge callbacks can overlap, and this stops the second from
     * reading the stored flag before the first writes it.
     */
    private val claimed = AtomicBoolean(false)

    /**
     * [attribution] is the map Airbridge's `OnAttributionResultReceiveListener`
     * delivers. Does nothing when it names no channel or campaign, or when
     * this install already sent one, including from a call still in flight.
     * When PostHog is not running (no key, or its setup failed), nothing is
     * sent and nothing is marked as sent, so a later launch can send it.
     */
    suspend fun attributionReceived(attribution: Map<String, String>) {
        val values = buildMap {
            for ((property, field) in FIELDS) clean(attribution[field])?.let { put(property, it) }
        }
        if (AnalyticsProperties.ACQUISITION_CHANNEL !in values && AnalyticsProperties.ACQUISITION_CAMPAIGN !in values) return
        awaitReady()
        if (!analytics.canStorePersonProperties) return
        if (!claimed.compareAndSet(false, true)) return
        if (store.getBool(SENT_KEY) == true) return
        store.setBool(SENT_KEY, true)

        analytics.track(AnalyticsEvents.INSTALL_ATTRIBUTED, values + (AnalyticsProperties.PERSON_SET_ONCE to values))
    }

    companion object {
        const val SENT_KEY = "analytics_install_attribution_sent"

        /** Airbridge's attribution field for each property sent. */
        private val FIELDS = linkedMapOf(
            AnalyticsProperties.ACQUISITION_CHANNEL to "attributedChannel",
            AnalyticsProperties.ACQUISITION_CAMPAIGN to "attributedCampaign",
            AnalyticsProperties.ACQUISITION_AD_GROUP to "attributedAdGroup",
            AnalyticsProperties.ACQUISITION_AD_CREATIVE to "attributedAdCreative",
        )

        private fun clean(value: String?) = value?.trim()?.ifEmpty { null }
    }
}
