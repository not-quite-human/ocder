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

/**
 * Marka renkleri: AMOLED siyah üzerinde kırmızı, yeşil ve beyaz.
 * Sarı/turuncu, mavi ve mor yalnızca küçük durum işaretlerinde kullanılır (bkz. [StatusColors]).
 */
object Brand {
    val Red = Color(0xFFFF4D4D)
    val RedDeep = Color(0xFFD92B2B)
    val Green = Color(0xFF3DE38A)
    val GreenDeep = Color(0xFF0F8F4C)
    val White = Color(0xFFF7F7F7)
    val Black = Color.Black
    /** Logodaki "O" (beyaz zeminde). */
    val Ink = Color(0xFF0A0A0A)
    /** Logodaki imleç: beyaz zeminde okunan yeşil (res/values/colors.xml logo_green ile aynı). */
    val LogoGreen = Color(0xFF14B866)
}

/** Material renk şemasında olmayan durum renkleri. Bunlar yalnızca nokta, çip ve küçük simgelerde görünür. */
@Immutable
data class StatusColors(val success: Color, val warning: Color, val info: Color, val danger: Color)

val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(Brand.Green, Color(0xFFFFB020), Color(0xFF5AA9FF), Brand.Red)
}

private val DarkStatus = StatusColors(success = Brand.Green, warning = Color(0xFFFFB020), info = Color(0xFF5AA9FF), danger = Brand.Red)
private val LightStatus = StatusColors(success = Brand.GreenDeep, warning = Color(0xFFB26A00), info = Color(0xFF1565C0), danger = Brand.RedDeep)

/**
 * AMOLED: zemin saf siyah, kartlar çok koyu nötr gri, yazılar beyaz.
 * Ana renk yeşil (düğmeler, anahtarlar, seçimler); kırmızı marka ve uyarı rengi.
 * Mor/mavi tonlu kaplar yok: her şey siyah-gri, renk yalnızca vurguda.
 */
private val AmoledColors = darkColorScheme(
    primary = Brand.Green,
    onPrimary = Color(0xFF00210F),
    primaryContainer = Color(0xFF0C2418),
    onPrimaryContainer = Color(0xFFC4F7DA),
    inversePrimary = Brand.GreenDeep,
    secondary = Brand.Red,
    onSecondary = Color(0xFF2B0000),
    secondaryContainer = Color(0xFF1C1C1C),
    onSecondaryContainer = Brand.White,
    tertiary = Brand.White,
    onTertiary = Color.Black,
    tertiaryContainer = Color(0xFF1C1C1C),
    onTertiaryContainer = Brand.White,
    background = Color.Black,
    onBackground = Brand.White,
    surface = Color.Black,
    onSurface = Brand.White,
    surfaceVariant = Color(0xFF161616),
    onSurfaceVariant = Color(0xFF9E9E9E),
    surfaceTint = Color.Transparent,
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF222222),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF070707),
    surfaceContainer = Color(0xFF0B0B0B),
    surfaceContainerHigh = Color(0xFF101010),
    surfaceContainerHighest = Color(0xFF171717),
    outline = Color(0xFF3A3A3A),
    outlineVariant = Color(0xFF1F1F1F),
    error = Brand.Red,
    onError = Color(0xFF2B0000),
    errorContainer = Color(0xFF240808),
    onErrorContainer = Color(0xFFFFD6D6),
    inverseSurface = Brand.White,
    inverseOnSurface = Color(0xFF111111),
    scrim = Color.Black,
)

private val LightColors = lightColorScheme(
    primary = Brand.GreenDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDF7E8),
    onPrimaryContainer = Color(0xFF002912),
    secondary = Brand.RedDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDEDED),
    onSecondaryContainer = Color(0xFF111111),
    tertiary = Color(0xFF111111),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFEDEDED),
    onTertiaryContainer = Color(0xFF111111),
    background = Color.White,
    onBackground = Color(0xFF111111),
    surface = Color.White,
    onSurface = Color(0xFF111111),
    surfaceVariant = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFF5C5C5C),
    surfaceTint = Color.Transparent,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F7F7),
    surfaceContainer = Color(0xFFF2F2F2),
    surfaceContainerHigh = Color(0xFFF5F5F5),
    surfaceContainerHighest = Color(0xFFEAEAEA),
    outline = Color(0xFF9A9A9A),
    outlineVariant = Color(0xFFE2E2E2),
    error = Brand.RedDeep,
    errorContainer = Color(0xFFFFE3E3),
    onErrorContainer = Color(0xFF410000),
)

/** Dinamik (Material You) renklerde de koyu tema saf siyah kalır. */
private fun ColorScheme.amoled() = copy(
    background = Color.Black, surface = Color.Black, surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF070707), surfaceContainer = Color(0xFF0B0B0B),
    surfaceContainerHigh = Color(0xFF101010), surfaceContainerHighest = Color(0xFF171717),
)

private val OcderShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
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
