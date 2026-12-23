package com.personal.timestation.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val AppTypography = Typography(
    headlineSmall = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp),
    titleSmall = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Normal, lineHeight = 15.sp),
)

@Composable
fun TimestationTheme(preset: ThemePreset, content: @Composable () -> Unit) {
    val primary = preset.primary
    val tint = primary.copy(alpha = 0.12f).compositeOver(Palette.Background)
    val scheme = lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = tint,
        onPrimaryContainer = primary,
        secondary = Palette.Sub,
        onSecondary = Color.White,
        background = Palette.Background,
        onBackground = Palette.Ink,
        surface = Palette.Surface,
        onSurface = Palette.Ink,
        surfaceVariant = Palette.Background,
        onSurfaceVariant = Palette.Sub,
        outline = Palette.Divider,
        outlineVariant = Palette.Divider,
        error = Palette.Overdue,
        onError = Color.White,
    )
    MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
}

/** 任务色：未指定颜色时按顺序自动分配，避免同屏撞色。 */
fun autoTaskColor(index: Int): Color = Palette.AutoTaskColors[index % Palette.AutoTaskColors.size]

/** 任务底色：用任务色做浅底，保证深色文字可读。 */
fun taskTint(color: Color): Color = color.copy(alpha = 0.16f).compositeOver(Palette.Surface)
