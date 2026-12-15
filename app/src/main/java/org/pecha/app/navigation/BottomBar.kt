package org.pecha.app.navigation

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.l10n.WbStrings
import org.pecha.app.core.theme.AppColors
import org.pecha.app.core.theme.LocalWbLanguage
import org.pecha.app.core.theme.ThemeMode
import org.pecha.app.core.theme.WeBuddhistTheme
import org.pecha.app.core.theme.wb
import org.pecha.app.core.theme.withTibetanMetrics
import org.pecha.app.core.ui.icons.MeditationIcon
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhWeight
import org.pecha.app.core.ui.icons.PhosphorIcon
import org.pecha.app.core.ui.icons.ReelsIcon

/**
 * The bottom-bar tabs. The ordinal is the saved tab, as Flutter's `MainTab`
 * index: new tabs go at the end so saved values keep their meaning; the bar
 * draws them in [barOrder], not ordinal order.
 */
enum class MainTab {
    Home, Practice, Connect, Me, Learn;

    companion object {
        /** Home · Learn · Practice · Connect · Me with Learn on; without it, Home · Practice · Connect · Me. */
        fun barOrder(learnEnabled: Boolean) = listOfNotNull(Home, Learn.takeIf { learnEnabled }, Practice, Connect, Me)
    }
}

private fun MainTab.label(s: WbStrings) = when (this) {
    MainTab.Home -> s.nav_home
    MainTab.Practice -> s.nav_practice
    MainTab.Connect -> s.nav_connect
    MainTab.Me -> s.nav_me
    MainTab.Learn -> s.nav_learn
}

/**
 * The bar under the shell pages. Flutter `MainNavigationBottomBar` and
 * `AppBottomNavBar`: card-coloured, icon over label, the selected tab bold in
 * black (white in dark), the rest grey; a red dot on Connect for unread
 * spaces. Learn makes the bar dark, like the video above it.
 */
@Composable
fun BottomBar(selected: MainTab, learnEnabled: Boolean, connectHasUnread: Boolean, onSelect: (MainTab) -> Unit) {
    if (selected == MainTab.Learn) {
        // Black bar with a hairline on top (Figma "Learn / Bottom nav · dark").
        WeBuddhistTheme(themeMode = ThemeMode.Dark) {
            Bar(selected, learnEnabled, connectHasUnread, onSelect, background = Color.Black, hairline = Color(0x14FFFFFF))
        }
    } else {
        Bar(selected, learnEnabled, connectHasUnread, onSelect, background = MaterialTheme.wb.card, hairline = null)
    }
}

@Composable
private fun Bar(selected: MainTab, learnEnabled: Boolean, connectHasUnread: Boolean, onSelect: (MainTab) -> Unit, background: Color, hairline: Color?) {
    val s = LocalWbStrings.current
    val dark = MaterialTheme.wb.isDark
    // Flutter's Colors.black / white and grey.shade600 / shade500.
    val active = if (dark) Color.White else Color.Black
    val inactive = if (dark) Color(0xFF9E9E9E) else Color(0xFF757575)
    Row(
        Modifier
            .fillMaxWidth()
            .background(background)
            .drawBehind { if (hairline != null) drawLine(hairline, Offset.Zero, Offset(size.width, 0f), strokeWidth = 1.dp.toPx()) }
            .navigationBarsPadding()
            .padding(top = 8.dp),
    ) {
        MainTab.barOrder(learnEnabled).forEach { tab ->
            val isSelected = tab == selected
            val color = if (isSelected) active else inactive
            Column(
                Modifier
                    .weight(1f)
                    .semantics { this.selected = isSelected }
                    .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Tab) { onSelect(tab) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box {
                    Crossfade(isSelected, animationSpec = tween(300), label = "tab icon") { on -> TabIcon(tab, on, color) }
                    if (tab == MainTab.Connect && connectHasUnread) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 3.dp, y = (-2).dp)
                                .size(10.dp)
                                .background(if (dark) AppColors.unreadBadgeDark else AppColors.unreadBadge, CircleShape)
                                .border(1.5.dp, background, CircleShape),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    tab.label(s),
                    style = MaterialTheme.typography.bodySmall.withTibetanMetrics(LocalWbLanguage.current, compact = true),
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = color,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun TabIcon(tab: MainTab, selected: Boolean, color: Color) {
    val weight = if (selected) PhWeight.Fill else PhWeight.Regular
    when (tab) {
        MainTab.Home -> PhosphorIcon(Ph.house, contentDescription = null, weight = weight, tint = color)
        MainTab.Connect -> PhosphorIcon(Ph.usersThree, contentDescription = null, weight = weight, tint = color)
        MainTab.Me -> PhosphorIcon(Ph.userCircle, contentDescription = null, weight = weight, tint = color)
        MainTab.Practice -> MeditationIcon(fill = selected, tint = color)
        MainTab.Learn -> ReelsIcon(fill = selected, tint = color)
    }
}
