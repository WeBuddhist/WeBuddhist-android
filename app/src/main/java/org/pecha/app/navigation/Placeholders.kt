package org.pecha.app.navigation

import android.os.Bundle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.pecha.app.core.navigation.queryOf
import org.pecha.app.core.navigation.AppRoutes
import org.pecha.app.core.navigation.LocalAppNavigator
import org.pecha.app.core.theme.wb
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhosphorIcon

/**
 * A route no feature module draws yet: it shows which route opened, so the
 * guard and links can be checked. Not translated: no user sees it in a
 * release once every feature is ported.
 */
@Composable
internal fun FeaturePlaceholder(route: AppRoutes.Route, args: Bundle?) {
    val navigator = LocalAppNavigator.current
    val pathArgs = args?.keySet()?.filter { route.pattern.contains(":$it") }?.map { "$it = ${args.getString(it)}" }.orEmpty()
    val params = (pathArgs + queryOf(args).map { (k, v) -> "$k = $v" }).joinToString()
    Column(Modifier.fillMaxSize().background(MaterialTheme.wb.pageBackground).statusBarsPadding()) {
        IconButton(onClick = navigator::back, modifier = Modifier.padding(4.dp)) { PhosphorIcon(Ph.arrowLeft, contentDescription = null) }
        Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(route.name, style = MaterialTheme.typography.headlineSmall)
            Text(route.pattern, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.wb.textSecondary)
            if (params.isNotEmpty()) Text(params, style = MaterialTheme.typography.bodyMedium)
            Text("Not built yet.", style = MaterialTheme.typography.bodyLarge)
        }
    }
}
