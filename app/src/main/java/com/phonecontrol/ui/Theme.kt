package com.phonecontrol.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Bg = Color(0xFF1E2030)
val Surface = Color(0xFF2C2F3E)
val Accent = Color(0xFF2FD5FD)
val RobotCyan = Color(0xFF00E0E0)
val Muted = Color(0xFF9AA3B2)
val Ok = Color(0xFF3DDC84)
val Bad = Color(0xFFFF6B6B)

private val scheme = darkColorScheme(
    primary = Accent, onPrimary = Color(0xFF00232C), secondary = RobotCyan, background = Bg, surface = Surface,
    onBackground = Color.White, onSurface = Color.White, surfaceVariant = Surface, onSurfaceVariant = Muted, error = Bad,
)

@Composable
fun PcTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, content = content)
