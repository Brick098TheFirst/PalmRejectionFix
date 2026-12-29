package dev.brick.opensung.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.brick.opensung.core.MenuLook
import dev.brick.opensung.core.ThemeMode

/**
 * Opensung's Material 3 Expressive theme.
 *
 * Android 12+ uses Material You dynamic colour unless the user asked the manager to
 * follow the selected menu colour theme. The expressive motion scheme gives every
 * control springier spatial motion, and the shape scale is deliberately round and
 * generous for pen targets. Falls back to a full teal/blue Material palette on older
 * devices.
 */
private val OpensungLight = lightColorScheme(
    primary = Color(0xFF006A6A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF9CF1F0),
    onPrimaryContainer = Color(0xFF002020),
    secondary = Color(0xFF4A6363),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCCE8E7),
    onSecondaryContainer = Color(0xFF051F1F),
    tertiary = Color(0xFF4B607C),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD3E4FF),
    onTertiaryContainer = Color(0xFF041C35),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FAF9),
    onBackground = Color(0xFF171D1D),
    surface = Color(0xFFF5FAF9),
    onSurface = Color(0xFF171D1D),
    surfaceVariant = Color(0xFFDAE5E4),
    onSurfaceVariant = Color(0xFF3F4948),
    outline = Color(0xFF6F7979),
    outlineVariant = Color(0xFFBEC9C8),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF2B3232),
    inverseOnSurface = Color(0xFFECF2F1),
    inversePrimary = Color(0xFF80D5D4),
    surfaceDim = Color(0xFFD5DBDA),
    surfaceBright = Color(0xFFF5FAF9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF5F4),
    surfaceContainer = Color(0xFFE9EFEE),
    surfaceContainerHigh = Color(0xFFE3E9E8),
    surfaceContainerHighest = Color(0xFFDDE4E3),
)

private val OpensungDark = darkColorScheme(
    primary = Color(0xFF80D5D4),
    onPrimary = Color(0xFF003737),
    primaryContainer = Color(0xFF004F4F),
    onPrimaryContainer = Color(0xFF9CF1F0),
    secondary = Color(0xFFB1CCCB),
    onSecondary = Color(0xFF1C3535),
    secondaryContainer = Color(0xFF334B4B),
    onSecondaryContainer = Color(0xFFCCE8E7),
    tertiary = Color(0xFFB3C8E8),
    onTertiary = Color(0xFF1C314B),
    tertiaryContainer = Color(0xFF334863),
    onTertiaryContainer = Color(0xFFD3E4FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0E1514),
    onBackground = Color(0xFFDDE4E3),
    surface = Color(0xFF0E1514),
    onSurface = Color(0xFFDDE4E3),
    surfaceVariant = Color(0xFF3F4948),
    onSurfaceVariant = Color(0xFFBEC9C8),
    outline = Color(0xFF899392),
    outlineVariant = Color(0xFF3F4948),
    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFFDDE4E3),
    inverseOnSurface = Color(0xFF2B3232),
    inversePrimary = Color(0xFF006A6A),
    surfaceDim = Color(0xFF0E1514),
    surfaceBright = Color(0xFF343A3A),
    surfaceContainerLowest = Color(0xFF090F0F),
    surfaceContainerLow = Color(0xFF171D1D),
    surfaceContainer = Color(0xFF1B2121),
    surfaceContainerHigh = Color(0xFF252B2B),
    surfaceContainerHighest = Color(0xFF303636),
)

private val DefaultTypography = Typography()

private fun TextStyle.strong(weight: FontWeight = FontWeight.SemiBold, tracking: Float = 0f) =
    copy(fontWeight = weight, letterSpacing = tracking.sp)

val OpensungTypography = Typography(
    displaySmall = DefaultTypography.displaySmall.strong(FontWeight.Bold, tracking = -0.6f),
    headlineLarge = DefaultTypography.headlineLarge.strong(FontWeight.Bold, tracking = -0.5f),
    headlineMedium = DefaultTypography.headlineMedium.strong(FontWeight.Bold, tracking = -0.4f),
    headlineSmall = DefaultTypography.headlineSmall.strong(FontWeight.SemiBold, tracking = -0.2f),
    titleLarge = DefaultTypography.titleLarge.strong(FontWeight.SemiBold),
    titleMedium = DefaultTypography.titleMedium.strong(FontWeight.SemiBold),
    titleSmall = DefaultTypography.titleSmall.strong(FontWeight.Medium),
    bodyLarge = DefaultTypography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = DefaultTypography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = DefaultTypography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = DefaultTypography.labelLarge.strong(FontWeight.SemiBold),
    labelMedium = DefaultTypography.labelMedium.strong(FontWeight.Medium),
    labelSmall = DefaultTypography.labelSmall.strong(FontWeight.Medium),
)

val OpensungShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

/** Build a complete Material scheme from one of the menu colour themes. */
private fun paletteScheme(look: MenuLook, dark: Boolean): ColorScheme {
    var accent = Color(look.accent.toInt())
    // Keep the accent readable against the surfaces it will sit on.
    if (dark && accent.luminance() < 0.32f) accent = lerp(accent, Color.White, 0.42f)
    if (!dark && accent.luminance() > 0.68f) accent = lerp(accent, Color.Black, 0.32f)

    val primary = if (dark) lerp(accent, Color.White, 0.18f) else lerp(accent, Color.Black, 0.12f)
    val onPrimary = if (primary.luminance() > 0.52f) Color(0xFF101418) else Color.White
    val primaryContainer = if (dark) lerp(accent, Color(0xFF101318), 0.68f) else lerp(accent, Color.White, 0.78f)
    val onPrimaryContainer = if (dark) lerp(accent, Color.White, 0.82f) else lerp(accent, Color.Black, 0.62f)

    val secondary = lerp(accent, if (dark) Color(0xFFB7C4D8) else Color(0xFF536278), 0.55f)
    val secondaryContainer = if (dark) lerp(secondary, Color(0xFF12151A), 0.66f) else lerp(secondary, Color.White, 0.76f)
    val onSecondaryContainer = if (dark) lerp(secondary, Color.White, 0.8f) else lerp(secondary, Color.Black, 0.6f)

    val tertiary = if (dark) lerp(accent, Color(0xFFFFD6A8), 0.48f) else lerp(accent, Color(0xFF7A4E12), 0.45f)
    val tertiaryContainer = if (dark) lerp(tertiary, Color(0xFF17130E), 0.68f) else lerp(tertiary, Color.White, 0.8f)
    val onTertiaryContainer = if (dark) lerp(tertiary, Color.White, 0.82f) else lerp(tertiary, Color.Black, 0.64f)

    val plateTint = Color((look.plate.toInt() and 0x00FFFFFF) or 0xFF000000.toInt())
    val base = if (dark) {
        lerp(Color(0xFF0D1015), plateTint, 0.16f)
    } else {
        lerp(Color(0xFFF7F8FB), accent, 0.035f)
    }
    val onBase = if (dark) Color(0xFFE8EAF0) else Color(0xFF14171C)
    val onBaseVariant = if (dark) Color(0xFFC1C7D2) else Color(0xFF454B55)
    val outline = if (dark) Color(0xFF8A919D) else Color(0xFF6E7683)
    val outlineVariant = if (dark) Color(0xFF3A404B) else Color(0xFFC5CBD5)
    val surfaceLowest = if (dark) lerp(base, Color.Black, 0.25f) else Color.White
    val surfaceLow = if (dark) lerp(base, Color.White, 0.035f) else lerp(base, Color.Black, 0.025f)
    val surfaceContainer = if (dark) lerp(base, Color.White, 0.065f) else lerp(base, Color.Black, 0.045f)
    val surfaceHigh = if (dark) lerp(base, Color.White, 0.10f) else lerp(base, Color.Black, 0.075f)
    val surfaceHighest = if (dark) lerp(base, Color.White, 0.14f) else lerp(base, Color.Black, 0.11f)
    val surfaceBright = if (dark) lerp(base, Color.White, 0.22f) else base
    val surfaceDim = if (dark) lerp(base, Color.Black, 0.12f) else lerp(base, Color.Black, 0.12f)

    return if (dark) {
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = if (secondary.luminance() > 0.52f) Color(0xFF101418) else Color.White,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = if (tertiary.luminance() > 0.52f) Color(0xFF101418) else Color.White,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = base,
            onBackground = onBase,
            surface = base,
            onSurface = onBase,
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = onBaseVariant,
            outline = outline,
            outlineVariant = outlineVariant,
            surfaceDim = surfaceDim,
            surfaceBright = surfaceBright,
            surfaceContainerLowest = surfaceLowest,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
            inverseSurface = onBase,
            inverseOnSurface = base,
            inversePrimary = lerp(primary, Color.Black, 0.25f),
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = onPrimaryContainer,
            secondary = secondary,
            onSecondary = if (secondary.luminance() > 0.52f) Color(0xFF101418) else Color.White,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = onSecondaryContainer,
            tertiary = tertiary,
            onTertiary = if (tertiary.luminance() > 0.52f) Color(0xFF101418) else Color.White,
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = onTertiaryContainer,
            background = base,
            onBackground = onBase,
            surface = base,
            onSurface = onBase,
            surfaceVariant = surfaceHigh,
            onSurfaceVariant = onBaseVariant,
            outline = outline,
            outlineVariant = outlineVariant,
            surfaceDim = surfaceDim,
            surfaceBright = surfaceBright,
            surfaceContainerLowest = surfaceLowest,
            surfaceContainerLow = surfaceLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceHigh,
            surfaceContainerHighest = surfaceHighest,
            inverseSurface = onBase,
            inverseOnSurface = base,
            inversePrimary = lerp(primary, Color.White, 0.45f),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OpensungTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    palette: MenuLook? = null,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (mode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = when {
        palette != null -> paletteScheme(palette, dark)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> OpensungDark
        else -> OpensungLight
    }
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        shapes = OpensungShapes,
        typography = OpensungTypography,
        content = content,
    )
}
