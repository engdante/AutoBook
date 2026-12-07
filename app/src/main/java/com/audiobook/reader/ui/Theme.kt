package com.audiobook.reader.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFF1F3A5F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E3F7),
    onPrimaryContainer = Color(0xFF0A1C33),
    secondary = Color(0xFFB0662B),
    secondaryContainer = Color(0xFFFBE3C8),
    onSecondaryContainer = Color(0xFF3A1E05),
    tertiary = Color(0xFF52634F),
    background = Color(0xFFFBF7F0),
    onBackground = Color(0xFF1E1B16),
    surface = Color(0xFFFBF7F0),
    onSurface = Color(0xFF1E1B16),
    surfaceVariant = Color(0xFFEDE5D8),
    onSurfaceVariant = Color(0xFF4D463B),
    surfaceContainer = Color(0xFFF3EDE3),
    surfaceContainerHigh = Color(0xFFEDE6DA),
    surfaceContainerHighest = Color(0xFFE7DFD2),
    outline = Color(0xFF7F766A),
    outlineVariant = Color(0xFFD1C6B6),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFA9C7F0),
    onPrimary = Color(0xFF0B2747),
    primaryContainer = Color(0xFF27456B),
    onPrimaryContainer = Color(0xFFD6E3F7),
    secondary = Color(0xFFF2B784),
    secondaryContainer = Color(0xFF5C3613),
    onSecondaryContainer = Color(0xFFFBE3C8),
    background = Color(0xFF15130F),
    onBackground = Color(0xFFE9E1D5),
    surface = Color(0xFF15130F),
    onSurface = Color(0xFFE9E1D5),
    surfaceVariant = Color(0xFF3A342B),
    onSurfaceVariant = Color(0xFFD1C6B6),
    surfaceContainer = Color(0xFF211E19),
    surfaceContainerHigh = Color(0xFF2B2722),
    surfaceContainerHighest = Color(0xFF36312B),
    outline = Color(0xFF9A9083),
    outlineVariant = Color(0xFF4D463B),
)

val ReadingFont = FontFamily.Serif

@Composable
fun AudiobookTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val base = Typography()
    MaterialTheme(
        colorScheme = if (dark) Dark else Light,
        typography = base.copy(
            bodyLarge = TextStyle(fontFamily = ReadingFont, fontSize = 18.sp, lineHeight = 29.sp),
        ),
        content = content,
    )
}
