package com.granvia536.oddly.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.granvia536.oddly.data.prefs.ThemeMode

val Vermilion = Color(0xFFD94E28)
val VermilionDark = Color(0xFFF06A43)
val ForestJade = Color(0xFF2B5B4E)
val ForestJadeLight = Color(0xFF5FA995)
val CreamPaper = Color(0xFFFAF7F2)
val CreamSurface = Color(0xFFFFFFFF)
val CreamMuted = Color(0xFFF0EAE0)
val InkDark = Color(0xFF1A1816)
val InkMuted = Color(0xFF5D574F)

val ObsidianBg = Color(0xFF111110)
val ObsidianSurface = Color(0xFF1C1B19)
val ObsidianElevated = Color(0xFF272522)
val IvoryInk = Color(0xFFF4EFE6)
val IvoryMuted = Color(0xFFA9A297)

val LikeGreen = Color(0xFF247A5B)
val DislikeCrimson = Color(0xFFB83B3B)
val AmberGold = Color(0xFFD48B1B)

private val LightColors = lightColorScheme(
    primary = Vermilion,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFCE2D9),
    onPrimaryContainer = Color(0xFF4A1405),
    secondary = ForestJade,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD7EAE4),
    onSecondaryContainer = Color(0xFF0E2B23),
    background = CreamPaper,
    onBackground = InkDark,
    surface = CreamSurface,
    onSurface = InkDark,
    surfaceVariant = CreamMuted,
    onSurfaceVariant = InkMuted,
    outline = Color(0xFFD9D0C3),
    error = DislikeCrimson,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = VermilionDark,
    onPrimary = Color(0xFF240902),
    primaryContainer = Color(0xFF5B2212),
    onPrimaryContainer = Color(0xFFFFDAD0),
    secondary = ForestJadeLight,
    onSecondary = Color(0xFF07221B),
    secondaryContainer = Color(0xFF1D4037),
    onSecondaryContainer = Color(0xFFD7EAE4),
    background = ObsidianBg,
    onBackground = IvoryInk,
    surface = ObsidianSurface,
    onSurface = IvoryInk,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = IvoryMuted,
    outline = Color(0xFF3A3732),
    error = Color(0xFFE56B6B),
    onError = Color(0xFF2D0707)
)

private val SquareShapes = Shapes(
    extraSmall = RoundedCornerShape(1.dp),
    small = RoundedCornerShape(1.dp),
    medium = RoundedCornerShape(1.dp),
    large = RoundedCornerShape(1.dp),
    extraLarge = RoundedCornerShape(1.dp)
)

private val EditorialTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 30.sp,
        lineHeight = 36.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.25).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun OddlyTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (useDark) DarkColors else LightColors,
        typography = EditorialTypography,
        shapes = SquareShapes,
        content = content
    )
}
