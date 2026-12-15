package org.pecha.app.core.share

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException

/** Shortens share links. Flutter `ShareUrlService`. */
class ShareUrlService(private val remote: ShareUrlRemote) {
    /** A short link for [longUrl], or [longUrl] (trimmed) when shortening fails: a share never fails for it. */
    suspend fun shorten(longUrl: String): String {
        val trimmed = longUrl.trim()
        if (trimmed.isEmpty()) return trimmed
        return try {
            remote.shortenUrl(trimmed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("Failed to shorten share URL, using original", e)
            trimmed
        }
    }
}

/** The "share the app" message. Flutter `AppShareService`. */
class AppShareService(private val urls: ShareUrlService) {
    /** [localizedMessage], a blank line, then the (shortened) Airbridge link that sends people to their store. */
    suspend fun buildShareMessage(localizedMessage: String): String =
        "$localizedMessage\n\n${urls.shorten(AIRBRIDGE_TRACKING_LINK)}"

    companion object {
        /** Flutter `AppConfig.airbridgeTrackingLink`. */
        const val AIRBRIDGE_TRACKING_LINK = "https://join.webuddhist.com/get-app"
    }
}

/**
 * Reads and records share counts. Failures come back as null: a count must
 * never break the share it describes. Flutter `ShareCountService`.
 */
interface ShareCountService {
    suspend fun fetchCount(surface: ShareSurface, contentId: String): Int?

    /** Records one share that went out and returns the new count. [channel] is the app the share went to. */
    suspend fun trackShare(surface: ShareSurface, contentId: String, format: String? = null, channel: String? = null): Int?
}

/** [ShareCountService] over the API; failures are logged. */
class RemoteShareCountService(private val remote: ShareCountRemote) : ShareCountService {
    override suspend fun fetchCount(surface: ShareSurface, contentId: String): Int? = guard("Failed to load share count") {
        remote.fetchCount(surface, contentId)
    }

    override suspend fun trackShare(surface: ShareSurface, contentId: String, format: String?, channel: String?): Int? =
        guard("Failed to record share") {
            remote.trackShare(surface, contentId, format, PLATFORM, cleanChannel(channel))
        }

    private suspend fun guard(what: String, block: suspend () -> Int): Int? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log(what, e)
        null
    }

    companion object {
        const val PLATFORM = "android"

        /** The backend's limit on `channel`. */
        private const val MAX_CHANNEL_LENGTH = 255

        /** Blank becomes null; longer than the backend takes is cut. */
        fun cleanChannel(channel: String?): String? {
            val trimmed = channel?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            return trimmed.take(MAX_CHANNEL_LENGTH)
        }
    }
}

private fun log(message: String, e: Exception) {
    // Only the class: a message can hold the URL or other values.
    runCatching { Log.w("Share", "$message: ${e.javaClass.simpleName}") }
}
