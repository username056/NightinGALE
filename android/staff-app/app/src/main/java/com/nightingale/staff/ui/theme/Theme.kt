package com.nightingale.staff.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

// 항상 밝은 테마. 기기 색(다이내믹 컬러)은 쓰지 않아 어느 폰에서나 같은 모양이다
private val LightColorScheme = lightColorScheme(
    primary = Blue, onPrimary = White,
    primaryContainer = BlueLight, onPrimaryContainer = Blue,
    secondary = Gray700, onSecondary = White,
    secondaryContainer = Gray100, onSecondaryContainer = Gray900,
    background = PageBackground, onBackground = Gray900,
    surface = White, onSurface = Gray900,
    surfaceVariant = Gray100, onSurfaceVariant = Gray700,
    surfaceContainer = Gray50, surfaceContainerLow = Gray50, surfaceContainerHigh = Gray100,
    outline = Gray200, outlineVariant = Gray100,
    error = Red, onError = White, errorContainer = RedLight, onErrorContainer = Red,
)

@Composable
fun NightinGALEStaffTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LightColorScheme, typography = Typography, content = content)
}
