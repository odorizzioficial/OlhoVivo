package com.odorizzi.olhovivo.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.odorizzi.olhovivo.data.ThemeMode

// Cores fixas usadas nos selos das câmeras
val LiveRed = Color(0xFFDC2626)
val SuccessGreen = Color(0xFF15803D)
val WarningAmber = Color(0xFFD97707)

private val Light = lightColorScheme(
    primary = Color(0xFF0040A8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF2B59C3),
    onPrimaryContainer = Color(0xFFD0DAFF),
    secondary = Color(0xFF4F5D87),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFC0CDFE),
    onSecondaryContainer = Color(0xFF495780),
    tertiary = Color(0xFF703A00),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFF934E00),
    onTertiaryContainer = Color(0xFFFFD2B1),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A),
    background = Color(0xFFFAF8FF),
    onBackground = Color(0xFF1A1B22),
    surface = Color(0xFFFAF8FF),
    onSurface = Color(0xFF1A1B22),
    surfaceVariant = Color(0xFFE0E2F1),
    onSurfaceVariant = Color(0xFF434653),
    outline = Color(0xFF747684),
    outlineVariant = Color(0xFFC3C6D5),
    inverseSurface = Color(0xFF2E3037),
    inverseOnSurface = Color(0xFFF0F0F9),
    inversePrimary = Color(0xFFB3C5FF),
    surfaceDim = Color(0xFFD9D9E3),
    surfaceBright = Color(0xFFFAF8FF),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F3FC),
    surfaceContainer = Color(0xFFEDEDF7),
    surfaceContainerHigh = Color(0xFFE8E7F1),
    surfaceContainerHighest = Color(0xFFE2E2EB)
)

private val Dark = darkColorScheme(
    primary = Color(0xFFB3C5FF),
    onPrimary = Color(0xFF002A76),
    primaryContainer = Color(0xFF2B59C3),
    onPrimaryContainer = Color(0xFFD0DAFF),
    secondary = Color(0xFFB7C5F5),
    onSecondary = Color(0xFF212F56),
    secondaryContainer = Color(0xFF3A4870),
    onSecondaryContainer = Color(0xFFA9B7E6),
    tertiary = Color(0xFFFFB77D),
    onTertiary = Color(0xFF4D2600),
    tertiaryContainer = Color(0xFF934E00),
    onTertiaryContainer = Color(0xFFFFD2B1),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF11131A),
    onBackground = Color(0xFFE2E2EB),
    surface = Color(0xFF11131A),
    onSurface = Color(0xFFE2E2EB),
    surfaceVariant = Color(0xFF434653),
    onSurfaceVariant = Color(0xFFC3C6D5),
    outline = Color(0xFF8D909E),
    outlineVariant = Color(0xFF434653),
    inverseSurface = Color(0xFFE2E2EB),
    inverseOnSurface = Color(0xFF2E3037),
    inversePrimary = Color(0xFF2958C2),
    surfaceDim = Color(0xFF11131A),
    surfaceBright = Color(0xFF373940),
    surfaceContainerLowest = Color(0xFF0C0E14),
    surfaceContainerLow = Color(0xFF1A1B22),
    surfaceContainer = Color(0xFF1E1F26),
    surfaceContainerHigh = Color(0xFF282A31),
    surfaceContainerHighest = Color(0xFF33343C)
)

private val base = Typography()

/** Tipografia do protótipo: títulos mais pesados, rótulos em semibold, IPs em monoespaçada. */
private val AppTypography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, letterSpacing = (-0.25).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall.copy(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)

val MonoSmall = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)

@Composable
fun OlhoVivoTheme(mode: ThemeMode, dynamicColor: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
}
