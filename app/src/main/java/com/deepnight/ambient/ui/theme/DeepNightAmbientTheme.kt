package com.deepnight.ambient.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.ProvideTextStyle
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import com.deepnight.ambient.R

val NebulaFont = FontFamily(
    Font(R.font.ae_thin, FontWeight.Thin),
    Font(R.font.aed_light, FontWeight.ExtraLight),
    Font(R.font.ae_light, FontWeight.Light),
    Font(R.font.ae_light, FontWeight.Normal),
    Font(R.font.aed_regular, FontWeight.Medium),
    Font(R.font.aed_regular, FontWeight.SemiBold),
    Font(R.font.aed_medium, FontWeight.Bold),
    Font(R.font.aed_bold, FontWeight.ExtraBold),
    Font(R.font.aed_bold, FontWeight.Black)
)

object AmbientPalette {
    val DeepSpaceDark = Color(0xFF0A0D14)
    val GlassSurface = Color(0xCC0D1320)
    val GlassCard = Color(0x99162033)
    val GlassCardFocused = Color(0xE61D2B44)
    val GlassBorder = Color(0x33FFFFFF)
    val NebulaCyan = Color(0xFF00E5FF)
    val NebulaGold = Color(0xFFFFC107)
    val EmberOrange = Color(0xFFFF6D00)
    val StarWhite = Color(0xFFF4F8FF)
    val StarMuted = Color(0xFFA8B7CC)
}

private val AmbientColorScheme = darkColorScheme(
    primary = AmbientPalette.NebulaCyan,
    onPrimary = Color(0xFF06131A),
    secondary = AmbientPalette.NebulaGold,
    onSecondary = Color(0xFF1A1200),
    background = AmbientPalette.DeepSpaceDark,
    onBackground = AmbientPalette.StarWhite,
    surface = AmbientPalette.GlassSurface,
    onSurface = AmbientPalette.StarWhite,
    surfaceVariant = AmbientPalette.GlassCard,
    onSurfaceVariant = AmbientPalette.StarMuted
)

private val AmbientTypography = Typography(
    displayLarge = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Thin, fontSize = 58.sp, lineHeight = 64.sp),
    displayMedium = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.ExtraLight, fontSize = 44.sp, lineHeight = 50.sp),
    headlineLarge = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Light, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Light, fontSize = 24.sp, lineHeight = 30.sp),
    titleLarge = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Light, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Light, fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp),
    labelMedium = TextStyle(fontFamily = NebulaFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)

@Composable
fun DeepNightAmbientTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AmbientColorScheme,
        typography = AmbientTypography
    ) {
        ProvideTextStyle(value = AmbientTypography.bodyLarge) {
            content()
        }
    }
}
