package org.pecha.app.core.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.compose.AsyncImagePainter
import coil3.compose.SubcomposeAsyncImage
import coil3.compose.SubcomposeAsyncImageContent
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.ImageRequest
import coil3.request.crossfade
import okio.Path.Companion.toOkioPath
import org.pecha.app.core.model.ResponsiveImage
import org.pecha.app.core.theme.AppColors
import org.pecha.app.core.theme.wb
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon

/**
 * A network image (Coil), with what shows while it loads and when it fails.
 * Ported from Flutter `CachedNetworkImageWidget`.
 *
 * - The cache key leaves out the query and fragment, so a presigned URL
 *   whose signature rotates is still the same image ([stableImageCacheKey]).
 * - Coil decodes at the size the layout gives it, which is what Flutter's
 *   `memCacheWidth` / `memCacheHeight` sums were for.
 * - [fallback] shows when there is no URL, it is not http(s), or it fails;
 *   without one, [error] or a broken-image box.
 * - While loading: [placeholder], or a flat grey box.
 */
@Composable
fun NetworkImage(
    url: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    fallback: Painter? = null,
    contentDescription: String? = null,
    placeholder: (@Composable () -> Unit)? = null,
    error: (@Composable () -> Unit)? = null,
    onLoaded: (() -> Unit)? = null,
) {
    val trimmed = url?.trim()?.takeIf { it.isNotEmpty() }
    val failed: @Composable () -> Unit = {
        when {
            fallback != null -> androidx.compose.foundation.Image(fallback, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
            error != null -> error()
            else -> BrokenImage()
        }
    }
    if (trimmed == null || !isNetworkUrl(trimmed)) {
        Box(modifier) { failed() }
        return
    }
    val key = stableImageCacheKey(trimmed)
    val request = ImageRequest.Builder(LocalContext.current)
        .data(trimmed)
        .memoryCacheKey(key)
        .diskCacheKey(key)
        .crossfade(200)
        .build()
    SubcomposeAsyncImage(
        model = request,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        onState = { if (it is AsyncImagePainter.State.Success) onLoaded?.invoke() },
    ) {
        val state by painter.state.collectAsState()
        when (state) {
            is AsyncImagePainter.State.Success -> SubcomposeAsyncImageContent()
            is AsyncImagePainter.State.Error -> failed()
            else -> placeholder?.invoke() ?: LoadingBox()
        }
    }
}

/** A cover from the API's sizes: the URL closest to the size it is drawn at. Flutter `ResponsiveCoverImage`. */
@Composable
fun ResponsiveCoverImage(
    image: ResponsiveImage?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    fallback: Painter? = null,
    placeholder: (@Composable () -> Unit)? = null,
    error: (@Composable () -> Unit)? = null,
) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current.density
        val width = if (constraints.hasBoundedWidth) maxWidth.value else null
        val height = if (constraints.hasBoundedHeight) maxHeight.value else null
        val url = image?.takeUnless { it.isEmpty }?.urlForLayout(width, height, density)
        if (url == null && fallback == null && placeholder == null) {
            error?.invoke()
            return@BoxWithConstraints
        }
        NetworkImage(url, Modifier.fillMaxSize(), contentScale, fallback, placeholder = placeholder, error = error)
    }
}

@Composable
private fun LoadingBox() {
    Box(Modifier.fillMaxSize().background(if (MaterialTheme.wb.isDark) AppColors.surfaceVariantDark else AppColors.grey100))
}

@Composable
private fun BrokenImage() {
    Box(Modifier.fillMaxSize().background(AppColors.grey300), contentAlignment = Alignment.Center) {
        PhosphorIcon(Ph.imageBroken, contentDescription = null, size = 48.dp, tint = Color.Gray)
    }
}

private fun isNetworkUrl(url: String): Boolean {
    val scheme = url.substringBefore("://", "").lowercase()
    return scheme == "http" || scheme == "https"
}

/** [url] without its query and fragment: presigned URLs with rotating signatures stay one cache entry. */
fun stableImageCacheKey(url: String): String = url.substringBefore('#').substringBefore('?')

/**
 * The app's image loader: one memory cache, and one disk cache for every
 * network image (Flutter `appImageCacheManager`, which kept 1,500 files for
 * up to 60 days; Coil's disk cache is bounded by size instead).
 */
object WbImageLoader {
    private const val DISK_CACHE_BYTES = 250L * 1024 * 1024

    fun create(context: Context): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory()) }
        .memoryCache { MemoryCache.Builder().maxSizePercent(context, 0.25).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(context.cacheDir.resolve("image_cache").toOkioPath())
                .maxSizeBytes(DISK_CACHE_BYTES)
                .build()
        }
        .build()
}
