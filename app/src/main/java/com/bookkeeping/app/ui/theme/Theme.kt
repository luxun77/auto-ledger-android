package com.bookkeeping.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = IosBlue,
    onPrimary = IosCardLight,
    primaryContainer = IosBlueTintLight,
    onPrimaryContainer = IosLabelLight,
    secondary = IosBlue,
    onSecondary = IosCardLight,
    secondaryContainer = IosBlueTintLight,
    onSecondaryContainer = IosLabelLight,
    tertiary = IosGreen,
    onTertiary = IosCardLight,
    tertiaryContainer = IosGreenTintLight,
    onTertiaryContainer = IosLabelLight,
    background = IosBackgroundLight,
    onBackground = IosLabelLight,
    surface = IosCardLight,
    onSurface = IosLabelLight,
    surfaceVariant = IosFillLight,
    onSurfaceVariant = IosMuted,
    outline = IosTertiaryLight,
    outlineVariant = IosSeparatorLight,
    error = IosRed,
    onError = IosCardLight,
    errorContainer = IosRedTintLight,
    onErrorContainer = IosLabelLight,
    scrim = Color(0x99000000),
)

private val DarkColors = darkColorScheme(
    primary = IosBlue,
    onPrimary = IosCardDark,
    primaryContainer = IosBlueTintDark,
    onPrimaryContainer = IosLabelDark,
    secondary = IosBlue,
    onSecondary = IosCardDark,
    secondaryContainer = IosBlueTintDark,
    onSecondaryContainer = IosLabelDark,
    tertiary = IosGreen,
    onTertiary = IosCardDark,
    tertiaryContainer = IosGreenTintDark,
    onTertiaryContainer = IosLabelDark,
    background = IosBackgroundDark,
    onBackground = IosLabelDark,
    surface = IosCardDark,
    onSurface = IosLabelDark,
    surfaceVariant = IosFillDark,
    onSurfaceVariant = IosMuted,
    outline = IosTertiaryDark,
    outlineVariant = IosSeparatorDark,
    error = IosRedDark,
    onError = IosCardDark,
    errorContainer = IosRedTintDark,
    onErrorContainer = IosLabelDark,
    scrim = Color(0x99000000),
)

/**
 * 方案 A 的主题。
 *
 * dynamicColor 默认关掉：Android 12+ 的动态取色会把整套界面换成系统壁纸色，
 * 用户选的是 iOS 蓝白灰，不能被系统配色覆盖。
 */
@Composable
fun BookkeepingAppTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        content = content,
    )
}
