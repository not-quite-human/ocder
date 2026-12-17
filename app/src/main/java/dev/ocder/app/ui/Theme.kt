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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ocder.app.R

/** Görünüm tercihi. Koyu tema AMOLED ekranlar için saf siyahtır. */
enum class ThemeMode(val label: String) { SYSTEM("Sistem"), LIGHT("Açık"), DARK("Koyu") }

/**
 * "Şerit" paleti. Zemin saf siyah, yazı kâğıt beyazı, tek vurgu sinyal yeşili (eylem ve "çalışıyor").
 * Kırmızı yalnızca hata içindir. Amber ve mavi yalnızca küçük durum işaretlerinde görünür (bkz. [StatusColors]).
 */
object Brand {
    val Black = Color(0xFF000000)
    /** Koyu temada yazı ve logodaki şeritler. Saf beyaz değil; siyah üzerinde gözü yormaz. */
    val Paper = Color(0xFFECEFEA)
    /** Açık temanın zemini. */
    val PaperLight = Color(0xFFF6F7F4)
    /** Açık temada yazı. */
    val Ink = Color(0xFF0B0D0C)
    /** Sinyal yeşili: koyu temada ana renk. */
    val Signal = Color(0xFF3CCB7F)
    /** Açık zeminde metin kontrastı (4.5:1) tutan yeşil. */
    val SignalDeep = Color(0xFF127A44)
    val Error = Color(0xFFF0524A)
    val ErrorDeep = Color(0xFFC4302B)
}

/** Material renk şemasında olmayan durum renkleri. Bunlar yalnızca nokta, çip ve küçük simgelerde görünür. */
@Immutable
data class StatusColors(val success: Color, val warning: Color, val info: Color, val danger: Color)

private val DarkStatus = StatusColors(success = Brand.Signal, warning = Color(0xFFE8A33D), info = Color(0xFF6AA6F0), danger = Brand.Error)
private val LightStatus = StatusColors(success = Brand.SignalDeep, warning = Color(0xFF9A5B00), info = Color(0xFF1F5FB8), danger = Brand.ErrorDeep)

val LocalStatusColors = staticCompositionLocalOf { DarkStatus }

/**
 * Koyu (AMOLED): zemin ve yüzey saf siyah; yükseltilmiş yüzeyler griye çok az yeşil karışmış nötr tonlar.
 * outline kenarlık gereken alanlar içindir (siyaha karşı 3:1); outlineVariant yalnızca ayırıcı çizgi.
 */
private val DarkColors = darkColorScheme(
    primary = Brand.Signal,
    onPrimary = Color(0xFF00230F),
    primaryContainer = Color(0xFF0F2A1C),
    onPrimaryContainer = Color(0xFFBFF2D3),
    inversePrimary = Brand.SignalDeep,
    secondary = Color(0xFFC9CEC9),
    onSecondary = Brand.Black,
    secondaryContainer = Color(0xFF1B1E1D),
    onSecondaryContainer = Brand.Paper,
    tertiary = Brand.Paper,
    onTertiary = Brand.Black,
    tertiaryContainer = Color(0xFF1B1E1D),
    onTertiaryContainer = Brand.Paper,
    background = Brand.Black,
    onBackground = Brand.Paper,
    surface = Brand.Black,
    onSurface = Brand.Paper,
    surfaceVariant = Color(0xFF141716),
    onSurfaceVariant = Color(0xFF8C928D),
    surfaceTint = Color.Transparent,
    surfaceDim = Brand.Black,
    surfaceBright = Color(0xFF222624),
    surfaceContainerLowest = Brand.Black,
    surfaceContainerLow = Color(0xFF080A09),
    surfaceContainer = Color(0xFF0E100F),
    surfaceContainerHigh = Color(0xFF141716),
    surfaceContainerHighest = Color(0xFF1B1E1D),
    outline = Color(0xFF5E6460),
    outlineVariant = Color(0xFF23272A),
    error = Brand.Error,
    onError = Color(0xFF2B0503),
    errorContainer = Color(0xFF2A0E0C),
    onErrorContainer = Color(0xFFFFD9D5),
    inverseSurface = Brand.Paper,
    inverseOnSurface = Brand.Ink,
    scrim = Brand.Black,
)

private val LightColors = lightColorScheme(
    primary = Brand.SignalDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5F2E1),
    onPrimaryContainer = Color(0xFF00290F),
    inversePrimary = Brand.Signal,
    secondary = Color(0xFF3B413E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3E6E1),
    onSecondaryContainer = Brand.Ink,
    tertiary = Brand.Ink,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE3E6E1),
    onTertiaryContainer = Brand.Ink,
    background = Brand.PaperLight,
    onBackground = Brand.Ink,
    surface = Brand.PaperLight,
    onSurface = Brand.Ink,
    surfaceVariant = Color(0xFFE6E9E4),
    onSurfaceVariant = Color(0xFF5A605C),
    surfaceTint = Color.Transparent,
    surfaceDim = Color(0xFFE6E9E4),
    surfaceBright = Color.White,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF0F2EE),
    surfaceContainer = Color(0xFFEBEDE9),
    surfaceContainerHigh = Color(0xFFE6E9E4),
    surfaceContainerHighest = Color(0xFFDFE2DD),
    outline = Color(0xFF7E8480),
    outlineVariant = Color(0xFFDDE0DB),
    error = Brand.ErrorDeep,
    onError = Color.White,
    errorContainer = Color(0xFFFCE3E0),
    onErrorContainer = Color(0xFF410603),
    inverseSurface = Brand.Ink,
    inverseOnSurface = Brand.Paper,
    scrim = Brand.Black,
)

/** Dinamik (Material You) renklerde de koyu tema saf siyah kalır. */
private fun ColorScheme.amoled() = copy(
    background = Brand.Black, surface = Brand.Black, surfaceDim = Brand.Black,
    surfaceContainerLowest = Brand.Black, surfaceContainerLow = Color(0xFF080A09), surfaceContainer = Color(0xFF0E100F),
    surfaceContainerHigh = Color(0xFF141716), surfaceContainerHighest = Color(0xFF1B1E1D),
)

/**
 * Köşeler hiyerarşiye göre: çip ve rozet 6, alan ve düğme 10, yüzey 14, pencere 20.
 * Her şeye aynı yarıçapı vermiyoruz; küçük öğe küçük köşe alır.
 */
private val OcderShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

// Yazı: arayüzün tamamı Instrument Sans (değişken yazı tipi; başlıklarda dar genişlik),
// terminal ve log metni JetBrains Mono. İkisi de OFL lisanslı, res/font altında gömülü.
private fun sans(weight: Int, width: Float = 100f) = Font(
    R.font.instrument_sans, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width)),
)

private fun mono(weight: Int) = Font(
    R.font.jetbrains_mono, FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val OcderSans = FontFamily(sans(400), sans(500), sans(600), sans(700))

/** Büyük başlıklar ve sayılar: aynı aile, %84 genişlik. Kimliğin tipografik imzası. */
val OcderDisplay = FontFamily(sans(600, 84f), sans(700, 84f))

/** Yalnızca terminal çıktısı, komutlar ve kayıtlar için. */
val OcderMono = FontFamily(mono(400), mono(500), mono(700))

private fun style(family: FontFamily, weight: Int, size: Float, line: Float, tracking: Float = 0f) = TextStyle(
    fontFamily = family, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.sp,
)

/** Ölçek 1.2 oranlı (12 · 14 · 16 · 20 · 24 · 28 · 34 · 40); gövde satır aralığı 1.5. */
private val OcderTypography = Typography(
    displayLarge = style(OcderDisplay, 700, 48f, 52f, -0.8f),
    displayMedium = style(OcderDisplay, 700, 40f, 44f, -0.6f),
    displaySmall = style(OcderDisplay, 700, 34f, 38f, -0.5f),
    headlineLarge = style(OcderDisplay, 700, 32f, 36f, -0.4f),
    headlineMedium = style(OcderDisplay, 700, 28f, 32f, -0.3f),
    headlineSmall = style(OcderDisplay, 600, 24f, 28f, -0.2f),
    titleLarge = style(OcderSans, 600, 20f, 26f, -0.1f),
    titleMedium = style(OcderSans, 600, 16f, 22f),
    titleSmall = style(OcderSans, 600, 14f, 20f),
    bodyLarge = style(OcderSans, 400, 16f, 24f),
    bodyMedium = style(OcderSans, 400, 14f, 21f),
    bodySmall = style(OcderSans, 400, 12.5f, 18f, 0.1f),
    labelLarge = style(OcderSans, 600, 14f, 20f, 0.1f),
    labelMedium = style(OcderSans, 500, 12f, 16f, 0.2f),
    labelSmall = style(OcderSans, 500, 11f, 16f, 0.2f),
)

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
        dark -> DarkColors
        else -> LightColors
    }
    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = colors, shapes = OcderShapes, typography = OcderTypography, content = content)
    }
}
