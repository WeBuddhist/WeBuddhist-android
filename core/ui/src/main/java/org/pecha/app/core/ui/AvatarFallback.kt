package org.pecha.app.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.pecha.app.core.theme.AppColors
import org.pecha.app.core.theme.wb
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon

/**
 * The neutral stand-in (grey fill and a person icon) for someone with no
 * avatar, or one that failed to load. [size] null fills the parent. Callers
 * clip it (`Modifier.clip(CircleShape)`). Ported from Flutter `AvatarFallback`.
 */
@Composable
fun AvatarFallback(modifier: Modifier = Modifier, size: Dp? = null, iconSize: Dp = 24.dp) {
    val dark = MaterialTheme.wb.isDark
    Box(
        (if (size != null) modifier.size(size) else modifier.fillMaxSize())
            .background(if (dark) AppColors.surfaceVariantDark else AppColors.grey100),
        contentAlignment = Alignment.Center,
    ) {
        PhosphorIcon(Ph.user, contentDescription = null, size = iconSize, tint = if (dark) AppColors.grey500 else AppColors.grey600)
    }
}
