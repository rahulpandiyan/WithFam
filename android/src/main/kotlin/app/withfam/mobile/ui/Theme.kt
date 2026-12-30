package app.withfam.mobile.ui

import android.content.Context
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.withfam.mobile.R

// Coral Pop v2 tokens: WithFam_CoralPop_Final/Developer Resources/brand-tokens.json
// Kept fixed (not wallpaper-derived) so color meaning stays predictable for all ages & literacy levels.
val Coral = Color(0xFFFF596A)
val Ink = Color(0xFF150B14)
val PeachAccent = Color(0xFFFFE0BA)

/** Semantic surface, status, and glass roles shared across WithFam UI. */
@Immutable
data class WithFamColors(
    val statusLive: Color,
    val statusCharging: Color,
    val statusWarning: Color,
    val statusStale: Color,
    val statusAlert: Color,
    val statusAlertBg: Color,
    val glassSurface: Color,
    val glassBorder: Color,
    val navBarSurface: Color,
    val sheetSurface: Color,
    val cardSurface: Color,
    val heroStart: Color,
    val placeAccent: Color,
    val selfAccent: Color,
)

private val LightExtendedColors = WithFamColors(
    statusLive = Color(0xFF16804A),
    statusCharging = Color(0xFF16804A),
    statusWarning = Color(0xFFB45309),
    statusStale = Color(0xFF5A4B5C),
    statusAlert = Color(0xFFB91C1C),
    statusAlertBg = Color(0xFFFFF5F5),
    glassSurface = Color(0xF5FFFFFF),
    glassBorder = Color(0x16231725),
    navBarSurface = Color(0xFFFFFFFF),
    sheetSurface = Color(0xFFFFFFFF),
    cardSurface = Color(0xFFFFFFFF),
    heroStart = Color(0xFFFFF2EF),
    placeAccent = Color(0xFFA52B48),
    selfAccent = Color(0xFF46273F),
)

private val DarkExtendedColors = WithFamColors(
    statusLive = Color(0xFF4ADE80),
    statusCharging = Color(0xFF4ADE80),
    statusWarning = Color(0xFFFBBF24),
    statusStale = Color(0xFFA896AA),
    statusAlert = Color(0xFFFF7A88),
    statusAlertBg = Color(0xFF3A161D),
    glassSurface = Color(0xEC2B2030),
    glassBorder = Color(0x28FFFFFF),
    navBarSurface = Color(0xFF1A1420),
    sheetSurface = Color(0xFF15101B),
    cardSurface = Color(0xFF232129),
    heroStart = Color(0xFF492534),
    placeAccent = Color(0xFFFF9EAA),
    selfAccent = Color(0xFF8C527D),
)

enum class ThemeMode(val label: String, val key: String) {
    SYSTEM("System", "system"),
    LIGHT("Light", "light"),
    DARK("Dark", "dark"),
}

object ThemePrefs {
    private const val PREF_FILE = "withfam_appearance"
    private const val KEY_MODE = "theme_mode"

    fun load(context: Context): ThemeMode {
        val raw = context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .getString(KEY_MODE, ThemeMode.SYSTEM.key)
        return ThemeMode.entries.firstOrNull { it.key == raw } ?: ThemeMode.SYSTEM
    }

    fun save(context: Context, mode: ThemeMode) {
        context.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
            .edit().putString(KEY_MODE, mode.key).apply()
    }
}

val LocalWithFamColors = staticCompositionLocalOf { LightExtendedColors }
val LocalWithFamDark = staticCompositionLocalOf { false }

/** Centralized Material 3 Expressive motion physics for WithFam. */
object WithFamMotion {
    fun <T> spatialSpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun <T> quickSpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioMediumBouncy,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> effectsSpring(): SpringSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessHigh,
    )
}

object WithFamTheme {
    val colors: WithFamColors
        @Composable
        @ReadOnlyComposable
        get() = LocalWithFamColors.current

    val isDark: Boolean
        @Composable
        @ReadOnlyComposable
        get() = LocalWithFamDark.current
}

private val LightColors = lightColorScheme(
    primary = Coral,
    onPrimary = Ink,
    primaryContainer = Color(0xFFFFE8E7),
    onPrimaryContainer = Ink,
    secondary = Color(0xFFA52B48),
    onSecondary = Color.White,
    secondaryContainer = PeachAccent,
    onSecondaryContainer = Ink,
    background = Color(0xFFF7F7FA),
    onBackground = Color(0xFF211623),
    surface = Color(0xFFF7F7FA),
    onSurface = Color(0xFF211623),
    surfaceVariant = Color(0xFFEBEBF0),
    onSurfaceVariant = Color(0xFF575361),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFCF9FA),
    surfaceContainer = Color(0xFFEFEFF4),
    surfaceContainerHigh = Color(0xFFFFFFFF),
    surfaceContainerHighest = Color(0xFFEAE2E6),
    error = Color(0xFFB3263E),
    onError = Color.White,
    outline = Color(0xFF7D6A75),
    outlineVariant = Color(0xFFE2E1E7),
)

private val DarkColors = darkColorScheme(
    primary = Coral,
    onPrimary = Ink,
    primaryContainer = Color(0xFF562435),
    onPrimaryContainer = Color(0xFFFFE4DF),
    secondary = PeachAccent,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF503643),
    onSecondaryContainer = PeachAccent,
    background = Color(0xFF121116),
    onBackground = Color(0xFFFFF5F3),
    surface = Color(0xFF121116),
    onSurface = Color(0xFFFFF5F3),
    surfaceVariant = Color(0xFF2E2436),
    onSurfaceVariant = Color(0xFFDED0DC),
    surfaceContainerLowest = Color(0xFF0E0B12),
    surfaceContainerLow = Color(0xFF1D1624),
    surfaceContainer = Color(0xFF232129),
    surfaceContainerHigh = Color(0xFF2A2133),
    surfaceContainerHighest = Color(0xFF352A40),
    error = Color(0xFFFF9EAA),
    onError = Ink,
    outline = Color(0xFFC1ACBC),
    outlineVariant = Color(0xFF564050),
)

val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_bold, FontWeight.Bold),
)

private val WithFamShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun WithFamTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val extended = if (dark) DarkExtendedColors else LightExtendedColors
    val typography = Typography(
        displayLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 52.sp, lineHeight = 58.sp, letterSpacing = (-1.4).sp),
        displayMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 42.sp, lineHeight = 48.sp, letterSpacing = (-1).sp),
        headlineLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 39.sp, letterSpacing = (-0.8).sp),
        titleLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 21.sp, lineHeight = 27.sp, letterSpacing = (-0.4).sp),
        displaySmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.9).sp),
        headlineMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 37.sp, letterSpacing = (-0.7).sp),
        headlineSmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp),
        titleMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.35).sp),
        titleSmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp),
        bodyLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 18.sp, lineHeight = 25.sp),
        bodyMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 22.sp),
        bodySmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 19.sp, fontFeatureSettings = "tnum"),
        labelLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 16.sp, lineHeight = 22.sp, fontFeatureSettings = "tnum"),
        labelMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 13.sp, lineHeight = 17.sp, fontFeatureSettings = "tnum"),
        labelSmall = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 12.sp, lineHeight = 15.sp, fontFeatureSettings = "tnum"),
    )
    val scheme = if (dark) DarkColors else LightColors
    CompositionLocalProvider(
        LocalWithFamColors provides extended,
        LocalWithFamDark provides dark,
        LocalContentColor provides scheme.onSurface,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            shapes = WithFamShapes,
            typography = typography,
            content = content,
        )
    }
}
