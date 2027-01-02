package com.intercom.phone.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * "Walkie" theme: true black, one warm yellow, big type, no outlined boxes.
 *
 * Yellow ([live]) always means the same thing: connected, someone talking, or your voice going out.
 * Red ([stop]) is mute and leave. Everything else is black, white and greys.
 * Only things you can tap get a fill ([SignalColors.control]); sections are separated by space, not borders.
 */
@Immutable
data class SignalColors(
    val live: Color,
    val onLive: Color,
    /** Yellow used as text or an icon on the background (darker in light mode, for contrast). */
    val liveText: Color,
    val liveSoft: Color,
    val waiting: Color,
    val stop: Color,
    val stopSoft: Color,
    /** Fill for tappable controls: fields, segmented buttons, chips, round buttons. */
    val control: Color,
    val controlHigh: Color,
    val muted: Color,
)

private val Yellow = Color(0xFFFFD426)

private val DarkSignals = SignalColors(
    live = Yellow,
    onLive = Color(0xFF111111),
    liveText = Yellow,
    liveSoft = Color(0xFF2B2406),
    waiting = Color(0xFFB9B9BF),
    stop = Color(0xFFFF5147),
    stopSoft = Color(0xFF2E1210),
    control = Color(0xFF1B1B1D),
    controlHigh = Color(0xFF2A2A2D),
    muted = Color(0xFF8D8D93),
)

private val LightSignals = SignalColors(
    live = Yellow,
    onLive = Color(0xFF111111),
    liveText = Color(0xFF8A6A00),
    liveSoft = Color(0xFFFFF3C4),
    waiting = Color(0xFF6E6E73),
    stop = Color(0xFFE5342B),
    stopSoft = Color(0xFFFDE3E1),
    control = Color(0xFFEDEDEA),
    controlHigh = Color(0xFFE0E0DC),
    muted = Color(0xFF6E6E73),
)

private val DarkScheme: ColorScheme = darkColorScheme(
    primary = Yellow,
    onPrimary = Color(0xFF111111),
    primaryContainer = Color(0xFF2B2406),
    onPrimaryContainer = Yellow,
    secondary = Color(0xFFB9B9BF),
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF2A2A2D),
    onSecondaryContainer = Color.White,
    tertiary = Yellow,
    background = Color.Black,
    onBackground = Color(0xFFF5F5F7),
    surface = Color.Black,
    onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF1B1B1D),
    onSurfaceVariant = Color(0xFF8D8D93),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0E0E0F),
    surfaceContainer = Color(0xFF141415),
    surfaceContainerHigh = Color(0xFF1B1B1D),
    surfaceContainerHighest = Color(0xFF2A2A2D),
    outline = Color(0xFF3A3A3C),
    outlineVariant = Color(0xFF1F1F21),
    error = Color(0xFFFF5147),
    onError = Color.Black,
)

private val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF111111),
    onPrimary = Yellow,
    primaryContainer = Color(0xFFFFF3C4),
    onPrimaryContainer = Color(0xFF3D2F00),
    secondary = Color(0xFF6E6E73),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E0DC),
    onSecondaryContainer = Color(0xFF111111),
    tertiary = Color(0xFF8A6A00),
    background = Color(0xFFFAFAF7),
    onBackground = Color(0xFF111111),
    surface = Color(0xFFFAFAF7),
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFEDEDEA),
    onSurfaceVariant = Color(0xFF6E6E73),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F4F1),
    surfaceContainer = Color(0xFFEDEDEA),
    surfaceContainerHigh = Color(0xFFE6E6E2),
    surfaceContainerHighest = Color(0xFFDADAD6),
    outline = Color(0xFFC7C7CC),
    outlineVariant = Color(0xFFE5E5EA),
    error = Color(0xFFE5342B),
    onError = Color.White,
)

private val AppTypography = Typography().run {
    copy(
        displayMedium = displayMedium.copy(fontWeight = FontWeight.Black, fontSize = 40.sp, lineHeight = 44.sp, letterSpacing = (-1).sp),
        displaySmall = displaySmall.copy(fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.8).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.ExtraBold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp, letterSpacing = 0.sp),
        labelMedium = labelMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 0.sp),
        labelSmall = labelSmall.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 0.8.sp),
        bodyLarge = bodyLarge.copy(fontSize = 17.sp, lineHeight = 23.sp),
        bodyMedium = bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
        bodySmall = bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp),
    )
}

/** Small uppercase label above a group. */
val SectionLabel: TextStyle
    @Composable get() = MaterialTheme.typography.labelSmall

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(34.dp),
)

private val LocalSignals = staticCompositionLocalOf { DarkSignals }

object AppTheme {
    val signals: SignalColors
        @Composable get() = LocalSignals.current
}

@Composable
fun IntercomTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSignals provides if (dark) DarkSignals else LightSignals) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
