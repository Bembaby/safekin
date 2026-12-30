package dev.safekin.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val LocalPalette = staticCompositionLocalOf { LightPalette }

private fun Palette.scheme(night: Boolean) =
    (if (night) darkColorScheme() else lightColorScheme()).copy(
        primary = pen,
        onPrimary = onPen,
        primaryContainer = band,
        onPrimaryContainer = ink,
        inversePrimary = if (night) LightPalette.pen else DarkPalette.pen,
        secondary = pen,
        onSecondary = onPen,
        secondaryContainer = mark,
        onSecondaryContainer = onMark,
        tertiary = before,
        onTertiary = onPen,
        tertiaryContainer = band,
        onTertiaryContainer = ink,
        background = page,
        onBackground = ink,
        surface = page,
        onSurface = ink,
        surfaceVariant = tray,
        onSurfaceVariant = soft,
        surfaceTint = pen,
        surfaceDim = tray,
        surfaceBright = page,
        surfaceContainerLowest = page,
        surfaceContainerLow = page,
        surfaceContainer = tray,
        surfaceContainerHigh = page,
        surfaceContainerHighest = tray,
        inverseSurface = ink,
        inverseOnSurface = page,
        error = alert,
        onError = onAlert,
        errorContainer = tray,
        onErrorContainer = alert,
        outline = edge,
        outlineVariant = rule
    )

// Material tracks Roboto wider than this typeface needs.
private fun TextStyle.sans() = copy(fontFamily = SafeKinSans, letterSpacing = 0.sp)

private val type =
    with(Typography()) {
        Typography(
            displayLarge.sans(),
            displayMedium.sans(),
            displaySmall.sans(),
            headlineLarge.sans(),
            headlineMedium.sans(),
            headlineSmall.sans(),
            titleLarge.sans(),
            titleMedium.sans(),
            titleSmall.sans(),
            bodyLarge.sans(),
            bodyMedium.sans(),
            bodySmall.sans(),
            labelLarge.sans(),
            labelMedium.sans(),
            labelSmall.sans()
        )
    }

private val corners =
    Shapes(
        extraSmall = RoundedCornerShape(6.dp),
        small = RoundedCornerShape(6.dp),
        medium = RoundedCornerShape(6.dp),
        large = RoundedCornerShape(8.dp),
        extraLarge = RoundedCornerShape(10.dp)
    )

@Composable
fun SafeKinTheme(night: Boolean, content: @Composable () -> Unit) {
    val palette = if (night) DarkPalette else LightPalette
    CompositionLocalProvider(LocalPalette provides palette) {
        MaterialTheme(palette.scheme(night), shapes = corners, typography = type, content = content)
    }
}
