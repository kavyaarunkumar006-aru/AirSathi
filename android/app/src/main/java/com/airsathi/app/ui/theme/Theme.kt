package com.airsathi.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.airsathi.app.R

/*
 * AirSathi design system (from the December 2026 product audit, section 7). Evolves the old look rather than replacing it:
 * same teal, page and card colours, with stronger contrast, one heading typeface for all three scripts and fixed rules.
 *   Spacing steps: 4, 8, 12, 16, 24, 32, 48 dp. 20 inside cards, 24 between sections.
 *   Corners: 8 inputs, 12 tiles, 20 cards, full for badges.
 *   Touch targets: at least 48 x 48 dp (Material's default minimum).
 */

// ---------- colours ----------
val Teal = Color(0xFF0B6665)            // primary, 6.8:1 with white
val TealLight = Color(0xFF7FD0CA)       // primary in dark mode
val Leaf = Color(0xFF7BC86C)
val InputBorder = Color(0xFF7C8B88)     // 3.6:1 on white, so fields are visible; also outlines light AQI markers

private val Light = lightColorScheme(
    primary = Teal, onPrimary = Color.White, secondary = Leaf,
    background = Color(0xFFF4F7F5), onBackground = Color(0xFF17211F),
    surface = Color.White, onSurface = Color(0xFF17211F),
    surfaceVariant = Color(0xFFE6EFEC), onSurfaceVariant = Color(0xFF4A5856),
    outline = InputBorder, outlineVariant = Color(0xFFDFE7E4),
    error = Color(0xFFB3261E), onError = Color.White,
)
private val Dark = darkColorScheme(
    primary = TealLight, onPrimary = Color(0xFF00201F), secondary = Leaf,
    background = Color(0xFF0F1716), onBackground = Color(0xFFE6EEEC),
    surface = Color(0xFF172120), onSurface = Color(0xFFE6EEEC),
    surfaceVariant = Color(0xFF23302E), onSurfaceVariant = Color(0xFFB4C1BE),
    outline = InputBorder, outlineVariant = Color(0xFF2A3634),
    error = Color(0xFFF2B8B5), onError = Color(0xFF601410),
)

/** Official CPCB category colours (from the backend), with a safe default. Use as a fill only, never as text. */
fun aqiColor(hex: String?): Color = try {
    if (hex == null) Color(0xFF9E9E9E) else Color(android.graphics.Color.parseColor(hex))
} catch (e: IllegalArgumentException) {
    Color(0xFF9E9E9E)
}

/** Readable text colour on top of a category colour (dark text on light yellow/green, white on red). */
fun onAqiColor(index: Int?): Color = if ((index ?: 0) in 0..3) Color(0xFF1B1B1B) else Color.White

/** Category colour for TEXT on a light card (the official fills are too pale as text: yellow on white is 1.1:1). */
fun aqiTextColor(index: Int?): Color = when (index) {
    0 -> Color(0xFF007A52); 1 -> Color(0xFF5E7A12); 2 -> Color(0xFF8A6D00)
    3 -> Color(0xFFA85B00); 4 -> Color(0xFFC62828); 5 -> Color(0xFF8C1D18); else -> Color(0xFF4A5856)
}

/** Light fills (Satisfactory light green, Moderate yellow) need a thin outline to show on white. */
fun aqiNeedsOutline(hex: String?): Boolean = hex?.uppercase() in setOf("#A3C853", "#FFF833")

// ---------- type ----------
// Headings and AQI numbers: Anek, one open-source family (SIL OFL, see android/FONTS_OFL_LICENSE.txt) in Latin,
// Kannada and Devanagari, so all three languages share a personality. Each file also has Latin letters and digits.
// Body text uses the phone's own font, which on Android is Roboto with Noto Sans Kannada and Devanagari.
private fun anek(lang: String) = when (lang) {
    "kn" -> FontFamily(Font(R.font.anek_kannada_semibold, FontWeight.SemiBold), Font(R.font.anek_kannada_bold, FontWeight.Bold))
    "hi" -> FontFamily(Font(R.font.anek_devanagari_semibold, FontWeight.SemiBold), Font(R.font.anek_devanagari_bold, FontWeight.Bold))
    else -> FontFamily(Font(R.font.anek_latin_semibold, FontWeight.SemiBold), Font(R.font.anek_latin_bold, FontWeight.Bold))
}

/** Line height 1.5 for English, 1.65 for Kannada and Hindi, whose marks need more room. */
private fun typography(lang: String): Typography {
    val h = anek(lang)
    val lh = if (lang == "kn" || lang == "hi") 1.65f else 1.5f
    fun body(size: Int, w: FontWeight = FontWeight.Normal) = TextStyle(fontSize = size.sp, lineHeight = (size * lh).sp, fontWeight = w)
    return Typography(
        displayLarge = TextStyle(fontFamily = h, fontSize = 64.sp, lineHeight = 72.sp, fontWeight = FontWeight.Bold),
        headlineMedium = TextStyle(fontFamily = h, fontSize = 28.sp, lineHeight = (28 * lh).sp, fontWeight = FontWeight.SemiBold),
        titleLarge = TextStyle(fontFamily = h, fontSize = 20.sp, lineHeight = (20 * lh).sp, fontWeight = FontWeight.SemiBold),
        titleMedium = TextStyle(fontFamily = h, fontSize = 18.sp, lineHeight = (18 * lh).sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = body(16),
        bodyMedium = body(15),
        bodySmall = body(14),                         // supporting text: 14 minimum
        labelLarge = body(15, FontWeight.Medium),
        labelMedium = body(14, FontWeight.Medium),
        labelSmall = body(12, FontWeight.Medium),     // chart axis labels only
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),            // inputs, menus
    small = RoundedCornerShape(8.dp),                 // chips, small buttons
    medium = RoundedCornerShape(12.dp),               // tiles
    large = RoundedCornerShape(20.dp),                // cards
    extraLarge = RoundedCornerShape(20.dp),           // dialogs, sheets
)

/** elder = true makes every text 30 % bigger (on top of the phone's own font-size setting). */
@Composable
fun AirSathiTheme(dark: Boolean, elder: Boolean, lang: String = "en", content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val density = if (elder) Density(d.density, d.fontScale * 1.3f) else d
    val colors = if (dark) Dark else Light
    // status bar matches the page, with dark icons on the light theme and light icons on the dark one
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            @Suppress("DEPRECATION")
            window.statusBarColor = colors.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
        }
    }
    CompositionLocalProvider(LocalDensity provides density) {
        MaterialTheme(colorScheme = colors, typography = typography(lang), shapes = AppShapes, content = content)
    }
}
