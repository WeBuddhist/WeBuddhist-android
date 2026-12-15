package org.pecha.app.core.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TopAppBarColors
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Component styling from Flutter `app_theme.dart`. Compose has no global
 * component theme like Flutter's `ThemeData` slots, so screens use these
 * wrappers (or [WbDefaults] with a raw Material component) instead.
 */
object WbDefaults {
    val buttonShape = RoundedCornerShape(12.dp)
    val buttonPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
    val cardShape = RoundedCornerShape(12.dp)
    val cardMargin = 8.dp
    val inputShape = RoundedCornerShape(10.dp)
    val chipShape = RoundedCornerShape(8.dp)
    val chipPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    val snackbarShape = RoundedCornerShape(8.dp)

    /** 14 sp medium; compact Tibetan metrics so labels sit centred. */
    @Composable
    @ReadOnlyComposable
    fun buttonTextStyle(): TextStyle = TextStyle(
        fontFamily = WbFonts.family(LocalWbLanguage.current, FontType.System),
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
    ).withTibetanMetrics(LocalWbLanguage.current, compact = true)

    /** Text and outlined buttons: primary in light, the lighter red in dark. */
    @Composable
    @ReadOnlyComposable
    fun quietButtonContent(): Color =
        if (MaterialTheme.wb.isDark) AppColors.primaryLight else AppColors.primary

    @Composable
    fun textFieldColors(): TextFieldColors {
        val wb = MaterialTheme.wb
        return OutlinedTextFieldDefaults.colors(
            focusedContainerColor = wb.inputFill,
            unfocusedContainerColor = wb.inputFill,
            disabledContainerColor = wb.inputFill,
            focusedBorderColor = if (wb.isDark) AppColors.greyDark else AppColors.grey500,
            unfocusedBorderColor = Color.Transparent,
            disabledBorderColor = Color.Transparent,
            focusedPlaceholderColor = wb.textSecondary,
            unfocusedPlaceholderColor = wb.textSecondary,
            focusedLeadingIconColor = if (wb.isDark) AppColors.grey600 else AppColors.greyMedium,
            unfocusedLeadingIconColor = if (wb.isDark) AppColors.grey600 else AppColors.greyMedium,
        )
    }

    /** App bar matching the page: cream in light, black in dark; 20 sp semibold title. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun topAppBarColors(): TopAppBarColors {
        val wb = MaterialTheme.wb
        return TopAppBarDefaults.topAppBarColors(
            containerColor = wb.pageBackground,
            scrolledContainerColor = wb.pageBackground,
            titleContentColor = wb.textPrimary,
            navigationIconContentColor = wb.textPrimary,
            actionIconContentColor = wb.textPrimary,
        )
    }

    @Composable
    @ReadOnlyComposable
    fun topAppBarTitleStyle(): TextStyle = MaterialTheme.typography.headlineSmall.copy(
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

/** Filled primary button (Flutter `ElevatedButton`). */
@Composable
fun WbButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = WbDefaults.buttonShape,
        contentPadding = WbDefaults.buttonPadding,
        elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = AppColors.onPrimary,
        ),
    ) {
        ProvideButtonText { content() }
    }
}

/** Outlined button with a 1 dp red border. */
@Composable
fun WbOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = WbDefaults.buttonShape,
        contentPadding = WbDefaults.buttonPadding,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = WbDefaults.quietButtonContent()),
    ) {
        ProvideButtonText { content() }
    }
}

@Composable
fun WbTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = WbDefaults.quietButtonContent()),
    ) {
        ProvideButtonText { content() }
    }
}

@Composable
private fun RowScope.ProvideButtonText(content: @Composable RowScope.() -> Unit) {
    androidx.compose.material3.ProvideTextStyle(WbDefaults.buttonTextStyle()) { content() }
}

/**
 * Flat card with a 1 dp border. Like Flutter's `Card`, it keeps an 8 dp
 * margin unless [margin] says otherwise.
 */
@Composable
fun WbCard(
    modifier: Modifier = Modifier,
    margin: Dp = WbDefaults.cardMargin,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val wb = MaterialTheme.wb
    val colors = CardDefaults.cardColors(containerColor = wb.card, contentColor = wb.textPrimary)
    val border = BorderStroke(1.dp, wb.cardBorder)
    val elevation = CardDefaults.cardElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp, 0.dp)
    val padded = modifier.padding(margin)
    if (onClick != null) {
        Card(onClick, padded, shape = WbDefaults.cardShape, colors = colors, elevation = elevation, border = border, content = content)
    } else {
        Card(padded, shape = WbDefaults.cardShape, colors = colors, elevation = elevation, border = border, content = content)
    }
}

/** Filled, borderless text field; a grey 2 dp border while focused. */
@Composable
fun WbTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    singleLine: Boolean = true,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        enabled = enabled,
        singleLine = singleLine,
        // No font of its own: the placeholder inherits the field's system
        // font so placeholder and typed text match (Flutter #1140).
        placeholder = placeholder?.let { { Text(it) } },
        leadingIcon = leadingIcon,
        shape = WbDefaults.inputShape,
        colors = WbDefaults.textFieldColors(),
    )
}

/** Floating snackbar: black on cream in light, dark card in dark. */
@Composable
fun WbSnackbar(data: SnackbarData, modifier: Modifier = Modifier) {
    val wb = MaterialTheme.wb
    Snackbar(
        snackbarData = data,
        modifier = modifier,
        shape = WbDefaults.snackbarShape,
        containerColor = if (wb.isDark) AppColors.cardDark else AppColors.textPrimary,
        contentColor = if (wb.isDark) AppColors.textPrimaryDark else AppColors.surfaceLight,
    )
}
