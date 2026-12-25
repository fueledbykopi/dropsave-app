package com.dropsave.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class IosColors(
    val isDark: Boolean,
    val background: Color,
    val glassSurface: Color,
    val glassElevated: Color,
    val glassBorder: Color,
    val accent: Color,
    val destructive: Color,
    val success: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    val separator: Color,
    val pillBackground: Color
)

private val LightIosColors = IosColors(
    isDark = false,
    background = Color(0xFFF2F2F7),
    glassSurface = Color(0xD9FFFFFF),
    glassElevated = Color(0xF2FFFFFF),
    glassBorder = Color(0xCCFFFFFF),
    accent = Color(0xFF007AFF),
    destructive = Color(0xFFFF3B30),
    success = Color(0xFF34C759),
    labelPrimary = Color(0xFF000000),
    labelSecondary = Color(0x993C3C43),
    labelTertiary = Color(0x4D3C3C43),
    separator = Color(0x1F3C3C43),
    pillBackground = Color(0x14767680)
)

private val DarkIosColors = IosColors(
    isDark = true,
    background = Color(0xFF000000),
    glassSurface = Color(0xCC1C1C1E),
    glassElevated = Color(0xE62C2C2E),
    glassBorder = Color(0x26FFFFFF),
    accent = Color(0xFF0A84FF),
    destructive = Color(0xFFFF453A),
    success = Color(0xFF30D158),
    labelPrimary = Color(0xFFFFFFFF),
    labelSecondary = Color(0x99EBEBF5),
    labelTertiary = Color(0x4DEBEBF5),
    separator = Color(0x2E545458),
    pillBackground = Color(0x3D767680)
)

val LocalIosColors = staticCompositionLocalOf { LightIosColors }

@Composable
fun DropSaveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val iosColors = if (darkTheme) DarkIosColors else LightIosColors
    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = iosColors.accent,
            background = iosColors.background,
            surface = iosColors.glassSurface,
            onPrimary = Color.White,
            onBackground = iosColors.labelPrimary,
            onSurface = iosColors.labelPrimary
        )
    } else {
        lightColorScheme(
            primary = iosColors.accent,
            background = iosColors.background,
            surface = iosColors.glassSurface,
            onPrimary = Color.White,
            onBackground = iosColors.labelPrimary,
            onSurface = iosColors.labelPrimary
        )
    }

    CompositionLocalProvider(LocalIosColors provides iosColors) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content
        )
    }
}
