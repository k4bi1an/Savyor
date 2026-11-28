package com.savyor.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object SavyorThemeState {
    private val _themeMode = MutableStateFlow(SavyorThemeMode.SYSTEM)
    val themeMode: StateFlow<SavyorThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(mode: SavyorThemeMode) {
        _themeMode.value = mode
    }
}

private val DarkColorScheme = darkColorScheme(
    primary = DarkSavyorColors.ctaBg,
    onPrimary = DarkSavyorColors.ctaFg,
    primaryContainer = DarkSavyorColors.surfaceElevated,
    onPrimaryContainer = DarkSavyorColors.inkPrimary,
    secondary = DarkSavyorColors.inkSecondary,
    onSecondary = DarkSavyorColors.bgCanvas,
    secondaryContainer = DarkSavyorColors.surfaceRecessed,
    onSecondaryContainer = DarkSavyorColors.inkPrimary,
    background = DarkSavyorColors.bgCanvas,
    surface = DarkSavyorColors.surfaceCard,
    surfaceVariant = DarkSavyorColors.surfaceRecessed,
    surfaceTint = Color.Transparent,
    onBackground = DarkSavyorColors.inkPrimary,
    onSurface = DarkSavyorColors.inkPrimary,
    onSurfaceVariant = DarkSavyorColors.inkSecondary,
    outline = DarkSavyorColors.hairlineSubtle,
    outlineVariant = DarkSavyorColors.hairlineSubtle,
    error = DarkSavyorColors.errorFg
)

private val LightColorScheme = lightColorScheme(
    primary = LightSavyorColors.ctaBg,
    onPrimary = LightSavyorColors.ctaFg,
    primaryContainer = LightSavyorColors.surfaceRecessed,
    onPrimaryContainer = LightSavyorColors.inkPrimary,
    secondary = LightSavyorColors.inkSecondary,
    onSecondary = LightSavyorColors.ctaFg,
    secondaryContainer = LightSavyorColors.surfaceRecessed,
    onSecondaryContainer = LightSavyorColors.inkPrimary,
    background = LightSavyorColors.bgCanvas,
    surface = LightSavyorColors.surfaceCard,
    surfaceVariant = LightSavyorColors.surfaceRecessed,
    surfaceTint = Color.Transparent,
    onBackground = LightSavyorColors.inkPrimary,
    onSurface = LightSavyorColors.inkPrimary,
    onSurfaceVariant = LightSavyorColors.inkSecondary,
    outline = LightSavyorColors.hairlineSubtle,
    outlineVariant = LightSavyorColors.hairlineSubtle,
    error = LightSavyorColors.errorFg
)

@Composable
fun SavyorAppTheme(
    themeMode: SavyorThemeMode = SavyorThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        SavyorThemeMode.SYSTEM -> systemDark
        SavyorThemeMode.DARK -> true
        SavyorThemeMode.LIGHT -> false
    }

    val savyorColors = if (darkTheme) DarkSavyorColors else LightSavyorColors
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(LocalSavyorColors provides savyorColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SavyorTypography,
            content = content
        )
    }
}

@Composable
fun SavyorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    SavyorAppTheme(
        themeMode = if (darkTheme) SavyorThemeMode.DARK else SavyorThemeMode.LIGHT,
        content = content
    )
}

/**
 * Calm flat matte Switch styling with zero border outline ring.
 */
@Composable
fun savyorSwitchColors(colors: SavyorColors = LocalSavyorColors.current): SwitchColors =
    SwitchDefaults.colors(
        checkedThumbColor = colors.ctaFg,
        checkedTrackColor = colors.ctaBg,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = colors.inkMuted,
        uncheckedTrackColor = colors.surfaceRecessed,
        uncheckedBorderColor = Color.Transparent
    )
