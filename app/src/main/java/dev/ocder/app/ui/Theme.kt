package dev.ocder.app.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Görünüm tercihi. Koyu tema AMOLED ekranlar için saf siyahtır. */
enum class ThemeMode(val label: String) { SYSTEM("Sistem"), LIGHT("Açık"), DARK("Koyu") }

/** Marka renkleri: mor yörünge, camgöbeği/turuncu/pembe ajanlar (logoyla aynı). */
object Brand {
    val Violet = Color(0xFF6C4CF5)
    val VioletLight = Color(0xFFB3A2FF)
    val Cyan = Color(0xFF0FB5D6)
    val Amber = Color(0xFFFF9F1C)
    val Pink = Color(0xFFE0457B)
    val Ink = Color(0xFF16133A)
}

/** Material renk şemasında olmayan durum renkleri. */
@Immutable
data class StatusColors(val success: Color, val warning: Color, val info: Color, val danger: Color)

val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(Color(0xFF3DDC97), Color(0xFFFFB547), Color(0xFF4FC3F7), Color(0xFFFF6B81))
}

private val DarkStatus = StatusColors(success = Color(0xFF3DDC97), warning = Color(0xFFFFB547), info = Color(0xFF4FC3F7), danger = Color(0xFFFF6B81))
private val LightStatus = StatusColors(success = Color(0xFF13894F), warning = Color(0xFFB26A00), info = Color(0xFF0277BD), danger = Color(0xFFC62842))

/** AMOLED: arka plan ve yüzey saf siyah; kartlar çok koyu gri, yazılar yüksek kontrastlı. */
private val AmoledColors = darkColorScheme(
    primary = Brand.VioletLight,
    onPrimary = Color(0xFF1E0F6B),
    primaryContainer = Color(0xFF2D1F7A),
    onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = Color(0xFF6FD8F0),
    onSecondary = Color(0xFF00363F),
    secondaryContainer = Color(0xFF0D3440),
    onSecondaryContainer = Color(0xFFBDEFFB),
    tertiary = Color(0xFFFFC266),
    onTertiary = Color(0xFF3F2500),
    tertiaryContainer = Color(0xFF3D2A0A),
    onTertiaryContainer = Color(0xFFFFE1B5),
    background = Color.Black,
    onBackground = Color(0xFFEDEDF2),
    surface = Color.Black,
    onSurface = Color(0xFFEDEDF2),
    surfaceVariant = Color(0xFF1B1B22),
    onSurfaceVariant = Color(0xFFB9B9C6),
    surfaceTint = Brand.VioletLight,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF26262E),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF09090C),
    surfaceContainer = Color(0xFF0E0E12),
    surfaceContainerHigh = Color(0xFF141419),
    surfaceContainerHighest = Color(0xFF1A1A21),
    outline = Color(0xFF4A4A58),
    outlineVariant = Color(0xFF26262F),
    error = Color(0xFFFF8A9B),
    onError = Color(0xFF5C0014),
    errorContainer = Color(0xFF3B0A14),
    onErrorContainer = Color(0xFFFFD9DE),
    inverseSurface = Color(0xFFEDEDF2),
    inverseOnSurface = Color(0xFF111114),
    scrim = Color.Black,
)

private val LightColors = lightColorScheme(
    primary = Brand.Violet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E0FF),
    onPrimaryContainer = Color(0xFF21106B),
    secondary = Color(0xFF00788F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDF3FB),
    onSecondaryContainer = Color(0xFF00313A),
    tertiary = Color(0xFF9A5B00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE3BF),
    onTertiaryContainer = Color(0xFF301A00),
    background = Color(0xFFF8F7FC),
    onBackground = Color(0xFF16151D),
    surface = Color(0xFFF8F7FC),
    onSurface = Color(0xFF16151D),
    surfaceVariant = Color(0xFFE7E5F0),
    onSurfaceVariant = Color(0xFF4A4858),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F1F9),
    surfaceContainer = Color(0xFFEEECF5),
    surfaceContainerHigh = Color(0xFFE9E7F1),
    surfaceContainerHighest = Color(0xFFE3E1EC),
    outline = Color(0xFF7A7889),
    outlineVariant = Color(0xFFCBC8D7),
    error = Color(0xFFBA1A3A),
)

/** Dinamik (Material You) renklerde de koyu tema saf siyah kalır. */
private fun ColorScheme.amoled() = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF09090C), surfaceContainer = Color(0xFF0E0E12),
    surfaceContainerHigh = Color(0xFF141419), surfaceContainerHighest = Color(0xFF1A1A21),
)

private val OcderShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val OcderTypography = Typography().let { t ->
    t.copy(
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun isDark(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun OcderTheme(mode: ThemeMode = ThemeMode.DARK, dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val dark = isDark(mode)
    val ctx = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx).amoled() else dynamicLightColorScheme(ctx)
        dark -> AmoledColors
        else -> LightColors
    }
    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = colors, shapes = OcderShapes, typography = OcderTypography, content = content)
    }
}
