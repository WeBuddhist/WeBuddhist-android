package org.pecha.app.core.model

import kotlin.math.roundToInt

/**
 * The API's multi-resolution image URLs (`thumbnail`, `medium`, `original`).
 * Pick the one closest to the on-screen size. Ported from Flutter
 * `ResponsiveImage` (`lib/shared/domain/value_objects`).
 */
data class ResponsiveImage(
    val thumbnail: String? = null,
    val medium: String? = null,
    val original: String? = null,
) {
    val isEmpty: Boolean get() = thumbnail.isNullOrEmpty() && medium.isNullOrEmpty() && original.isNullOrEmpty()

    /** The smallest URL there is: notifications, placeholders, non-UI uses. */
    val displayUrl: String? get() = thumbnail ?: medium ?: original

    /** The URL best matched to a layout of [width] × [height] (dp) at [density]. */
    fun urlForLayout(width: Float?, height: Float?, density: Float): String? =
        urlForMaxPhysicalPixels(maxPhysicalPixels(width, height, density))

    /** The URL best matched to a known budget in physical pixels. */
    fun urlForMaxPhysicalPixels(maxPhysicalPixels: Int): String? {
        if (isEmpty) return null
        if (maxPhysicalPixels <= 0) return displayUrl
        if (maxPhysicalPixels <= THUMBNAIL_MAX_PX) return thumbnail ?: medium ?: original
        if (maxPhysicalPixels <= MEDIUM_MAX_PX) return medium ?: original ?: thumbnail
        return original ?: medium ?: thumbnail
    }

    companion object {
        /** Physical pixel ceiling for the thumbnail (list tiles, small avatars). */
        const val THUMBNAIL_MAX_PX = 400

        /** Physical pixel ceiling for medium (cards, 16:9 covers on phones). */
        const val MEDIUM_MAX_PX = 1200

        /** Legacy single-URL payloads, where every size is the same address. */
        fun uniform(url: String) = ResponsiveImage(url, url, url)

        /** The larger side of [width] × [height] (dp) in physical pixels; a missing or infinite side counts as 0. */
        fun maxPhysicalPixels(width: Float?, height: Float?, density: Float): Int {
            fun px(v: Float?) = if (v != null && v.isFinite() && v > 0) (v * density).roundToInt() else 0
            return maxOf(px(width), px(height))
        }
    }
}
