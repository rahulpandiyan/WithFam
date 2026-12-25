package app.withfam.mobile.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.withfam.mobile.R

// Coral Pop v2 tokens: WithFam_CoralPop_Final/Developer Resources/brand-tokens.json
val Coral = Color(0xFFFF596A)
val Ink = Color(0xFF150B14)
val PeachAccent = Color(0xFFFFE0BA)

private val LightColors = lightColorScheme(
    primary = Coral,
    onPrimary = Ink,
    background = Color(0xFFFFF5F3),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF231725),
    onSurface = Color(0xFF231725),
    onSurfaceVariant = Color(0xFF685765),
    error = Color(0xFFA1263B),
    outline = Color(0xFF231725),
)

private val DarkColors = darkColorScheme(
    primary = Coral,
    onPrimary = Ink,
    background = Color(0xFF17111D),
    surface = Color(0xFF2C202E),
    onBackground = Color(0xFFFFF5F3),
    onSurface = Color(0xFFFFF5F3),
    onSurfaceVariant = Color(0xFFDBCCD8),
    error = Color(0xFFFF9EAA),
    outline = Coral,
)

val Manrope = FontFamily(
    Font(R.font.manrope_regular, FontWeight.Normal),
    Font(R.font.manrope_bold, FontWeight.Bold),
)

@Composable
fun WithFamTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val typography = Typography(
        headlineMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 28.sp),
        titleMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 20.sp),
        bodyLarge = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 18.sp),
        bodyMedium = TextStyle(fontFamily = Manrope, fontWeight = FontWeight.Normal, fontSize = 16.sp),
    )
    MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = typography, content = content)
}
