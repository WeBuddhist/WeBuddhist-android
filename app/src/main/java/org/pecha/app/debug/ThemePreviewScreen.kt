package org.pecha.app.debug

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.pecha.app.core.l10n.AppLanguages
import org.pecha.app.core.l10n.LocalWbStrings
import org.pecha.app.core.l10n.WbFormat
import org.pecha.app.core.l10n.toTibetanDigits
import org.pecha.app.core.ui.icons.Ph
import org.pecha.app.core.ui.icons.PhWeight
import org.pecha.app.core.ui.icons.PhosphorIcon
import org.pecha.app.core.theme.AppColors
import org.pecha.app.core.theme.LocalWbLanguage
import org.pecha.app.core.theme.ThemeMode
import org.pecha.app.core.theme.WbButton
import org.pecha.app.core.theme.WbCard
import org.pecha.app.core.theme.WbDefaults
import org.pecha.app.core.theme.WbOutlinedButton
import org.pecha.app.core.theme.WbText
import org.pecha.app.core.theme.WbTextButton
import org.pecha.app.core.theme.WbTextField
import org.pecha.app.core.theme.WeBuddhistTheme
import org.pecha.app.core.theme.inContentFont
import org.pecha.app.core.theme.wb
import org.pecha.app.core.theme.withTibetanMetrics

/**
 * Debug-only screen to check the theme on a phone against the Flutter app:
 * palette, type scale, fonts per language, Tibetan line boxes, components.
 * The language chips switch the app language (saved, as the real setting
 * will be), which also switches the fonts and the strings shown below.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemePreviewScreen(themeMode: ThemeMode, onThemeMode: (ThemeMode) -> Unit, onLanguage: (String) -> Unit) {
    val language = LocalWbLanguage.current ?: AppLanguages.DEFAULT
    WeBuddhistTheme(themeMode = themeMode) {
        Scaffold(
            containerColor = MaterialTheme.wb.pageBackground,
            topBar = {
                TopAppBar(
                    title = { Text("Theme preview", style = WbDefaults.topAppBarTitleStyle()) },
                    colors = WbDefaults.topAppBarColors(),
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Choices(ThemeMode.entries.map { it.name }, themeMode.name) { onThemeMode(ThemeMode.valueOf(it)) }
                Choices(AppLanguages.ALL, language, onLanguage)
                StringsSample()
                PlatformFormats()
                Icons()
                Palette()
                TypeScale()
                TibetanBoxes()
                ContentFonts()
                Components()
                Section("Tibetan digits") {
                    Text("2026-12-14 · 108 · 1,316 → " + toTibetanDigits("2026-12-14 · 108 · 1,316"))
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

private const val TIBETAN = "སྐྱབས་འགྲོ་སེམས་བསྐྱེད། བསྒྲུབས་པའི་རྒྱལ་བ། ཨོཾ་མ་ཎི་པདྨེ་ཧཱུྃ། ཐུགས་རྗེ་ཆེན་པོ།"
private val SAMPLES = listOf(
    "bo" to TIBETAN,
    "en" to "May all beings be free from suffering.",
    "zh" to "願一切眾生離苦得樂",
    "zh" to "愿一切众生离苦得乐 (zh text with Simplified characters)",
    "hi" to "सभी प्राणी सुखी हों",
    "my" to "သတ္တဝါအားလုံး ချမ်းသာကြပါစေ",
)

@Composable
private fun Choices(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { FilterChip(selected = it == selected, onClick = { onSelect(it) }, label = { Text(it) }) }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    WbCard(margin = 0.dp) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Palette() = Section("Palette") {
    val wb = MaterialTheme.wb
    val cs = MaterialTheme.colorScheme
    val swatches = listOf(
        "primary" to cs.primary, "primaryContainer" to cs.primaryContainer, "surface" to cs.surface,
        "page" to wb.pageBackground, "card" to wb.card, "border" to wb.cardBorder, "input" to wb.inputFill,
        "link" to wb.link, "planProgress" to wb.planProgress, "malaBand" to wb.malaMantraBand,
        "chatOut" to wb.chatOutgoingBubble, "yigchung" to wb.readerYigchung, "myPractices" to AppColors.myPracticesBackground,
    )
    swatches.chunked(4).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { (name, color) ->
                Column(Modifier.width(72.dp)) {
                    Box(
                        Modifier
                            .size(72.dp, 36.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(color)
                            .border(1.dp, wb.cardBorder, RoundedCornerShape(6.dp)),
                    )
                    Text(name, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        wb.chatSenderColors.forEach { Box(Modifier.size(20.dp).background(it, RoundedCornerShape(10.dp))) }
    }
}

@Composable
private fun TypeScale() = Section("Type scale (system font)") {
    val t = MaterialTheme.typography
    val sample = if (LocalWbLanguage.current == "bo") "བཀྲ་ཤིས་བདེ་ལེགས། Aa 123" else "WeBuddhist Aa 123"
    listOf(
        "headlineSmall" to t.headlineSmall, "titleLarge" to t.titleLarge, "titleMedium" to t.titleMedium,
        "bodyLarge" to t.bodyLarge, "bodyMedium" to t.bodyMedium, "labelLarge" to t.labelLarge, "labelSmall" to t.labelSmall,
    ).forEach { (name, style) ->
        Text("$name  $sample", style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Tibetan line boxes, outlined so clipped vowel signs or stacks show: UI and
 * compact heights, untruncated and truncated to one and two lines.
 */
@Composable
private fun TibetanBoxes() = Section("Tibetan line boxes (bo)") {
    val base = MaterialTheme.typography.bodyLarge.copy(fontFamily = org.pecha.app.core.theme.WbFonts.tibetanSystem)
    val ui = base.withTibetanMetrics("bo")
    val compact = base.withTibetanMetrics("bo", compact = true)
    Boxed("UI 1.9, full", ui, Int.MAX_VALUE)
    Boxed("UI 1.9, 1 line", ui, 1)
    Boxed("UI 1.9, 2 lines", ui, 2)
    Boxed("compact 1.5, 1 line", compact, 1)
    Boxed("content font, 1.9", MaterialTheme.typography.bodyLarge.inContentFont("bo").withTibetanMetrics("bo"), 2)
}

@Composable
private fun Boxed(label: String, style: TextStyle, maxLines: Int) {
    Text(label, style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.wb.textSecondary))
    Text(
        TIBETAN,
        style = style,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().border(1.dp, Color(0x55E94043)),
    )
}

@Composable
private fun ContentFonts() = Section("Content font per language") {
    SAMPLES.forEach { (lang, text) ->
        Text(lang, style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.wb.textSecondary))
        Text(
            text,
            style = TextStyle(fontSize = WbText.content).inContentFont(lang, text).withTibetanMetrics(lang),
            color = MaterialTheme.wb.textPrimary,
        )
    }
}

@Composable
private fun Components() = Section("Components") {
    val label = if (LocalWbLanguage.current == "bo") "སྐྱབས་འགྲོ།" else "Continue"
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WbButton(onClick = {}) { Text(label) }
        WbOutlinedButton(onClick = {}) { Text(label) }
        WbTextButton(onClick = {}) { Text(label) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(
            onClick = {},
            label = { Text(label, style = MaterialTheme.typography.labelMedium.withTibetanMetrics(LocalWbLanguage.current, compact = true)) },
            shape = WbDefaults.chipShape,
            colors = AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.wb.chipBackground),
            border = null,
        )
    }
    var text by remember { mutableStateOf("") }
    WbTextField(value = text, onValueChange = { text = it }, placeholder = label, modifier = Modifier.fillMaxWidth())
}

/** Strings in the app language: plain, with a placeholder, and a plural at 0, 1 and 5. */
@Composable
private fun StringsSample() = Section("Strings (${LocalWbStrings.current.stringsLanguage})") {
    val s = LocalWbStrings.current
    Text(s.continueWithGoogle)
    Text(s.mala_my_total("108"))
    listOf(0, 1, 5).forEach { Text("$it → ${s.mala_rounds_count(it)}") }
}

/** Dates, times and numbers as the app formats them ([WbFormat]), per language. */
@Composable
private fun PlatformFormats() = Section("Formats") {
    val date = java.util.Date(1_797_000_000_000L)
    AppLanguages.ALL.forEach { tag ->
        Text(
            "$tag | ${WbFormat.number(1_234_567.5, tag)} | ${WbFormat.date(date, tag)} | ${WbFormat.time(date, tag)}",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

/** Phosphor through the same font files as Flutter, in the three weights the app uses. */
@Composable
private fun Icons() = Section("Phosphor icons") {
    val icons = listOf(Ph.house, Ph.bookOpen, Ph.user, Ph.gear, Ph.bell, Ph.heart, Ph.magnifyingGlass, Ph.chatCircle, Ph.caretRight)
    PhWeight.entries.forEach { weight ->
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(weight.name, Modifier.width(64.dp), style = MaterialTheme.typography.labelSmall)
            icons.forEach { PhosphorIcon(it, contentDescription = null, weight = weight) }
        }
    }
}
