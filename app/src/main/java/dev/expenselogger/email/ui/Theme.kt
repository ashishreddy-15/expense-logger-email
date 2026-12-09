package dev.expenselogger.email.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import dev.expenselogger.email.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Design tokens ("Linear, made obvious"). Rules the colours carry:
 *  - Indigo [accent] means "you can tap this": buttons, links, the selected option, the active tab.
 *    Nothing that is only information is indigo.
 *  - Green / amber / red mean status (fine / close / over), always with a label (see StatusPill).
 *  - Grey ([ink2], [ink3]) is labels and secondary text, never an action.
 */
@Immutable
data class AppColors(
    /** Screen background. */
    val background: Color,
    /** Cards, sheets, the bottom bar. */
    val surface: Color,
    /** Secondary buttons, chips, bar tracks. */
    val surface2: Color,
    /** Card borders and dividers. */
    val line: Color,
    val ink: Color,
    /** Secondary text. */
    val ink2: Color,
    /** Section labels and captions (still 4.5:1 on cards). */
    val ink3: Color,
    /** Fill of primary buttons and selections. */
    val accent: Color,
    val onAccent: Color,
    /** Accent as text (links): lighter in dark mode so it reads on dark cards. */
    val accentText: Color,
    /** Soft accent fill: selected chips, the "to review" badge. */
    val accentSoft: Color,
    val good: Color,
    val goodText: Color,
    val goodSoft: Color,
    val warning: Color,
    val warningText: Color,
    val warningSoft: Color,
    val critical: Color,
    val criticalText: Color,
    val criticalSoft: Color,
)

private val Dark = AppColors(
    background = Color(0xFF0D0E11), surface = Color(0xFF15171B), surface2 = Color(0xFF1F2227), line = Color(0xFF262A31),
    ink = Color(0xFFECEEF2), ink2 = Color(0xFFA1A7B2), ink3 = Color(0xFF8A909B),
    accent = Color(0xFF5E6AD2), onAccent = Color.White, accentText = Color(0xFF9CA4FF), accentSoft = Color(0x295E6AD2),
    good = Color(0xFF3FB950), goodText = Color(0xFF56D364), goodSoft = Color(0x1F3FB950),
    warning = Color(0xFFE3A008), warningText = Color(0xFFF2C14E), warningSoft = Color(0x1FE3A008),
    critical = Color(0xFFF05252), criticalText = Color(0xFFFF7B72), criticalSoft = Color(0x1FF05252),
)

private val Light = AppColors(
    background = Color(0xFFF6F7F9), surface = Color.White, surface2 = Color(0xFFF0F1F4), line = Color(0xFFE3E5EA),
    ink = Color(0xFF16181D), ink2 = Color(0xFF565B67), ink3 = Color(0xFF686D79),
    accent = Color(0xFF5E6AD2), onAccent = Color.White, accentText = Color(0xFF4B56C2), accentSoft = Color(0x1A5E6AD2),
    good = Color(0xFF1F9D4C), goodText = Color(0xFF177A3A), goodSoft = Color(0x171F9D4C),
    warning = Color(0xFFE3A008), warningText = Color(0xFF8F5A00), warningSoft = Color(0x1FE3A008),
    critical = Color(0xFFD93F3F), criticalText = Color(0xFFB42B2B), criticalSoft = Color(0x14D93F3F),
)

/** Material components (switches, fields, sheets, dialogs) take their colours from this. */
private fun scheme(c: AppColors, dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.accent, onPrimary = c.onAccent, primaryContainer = c.accentSoft, onPrimaryContainer = c.ink,
        secondary = c.ink2, onSecondary = c.background, secondaryContainer = c.surface2, onSecondaryContainer = c.ink,
        tertiary = c.accentText, error = c.critical, onError = Color.White, errorContainer = c.criticalSoft, onErrorContainer = c.criticalText,
        background = c.background, onBackground = c.ink, surface = c.background, onSurface = c.ink,
        surfaceVariant = c.surface2, onSurfaceVariant = c.ink2, outline = c.ink3, outlineVariant = c.line,
        surfaceTint = Color.Transparent, surfaceBright = c.surface, surfaceDim = c.background,
        surfaceContainerLowest = c.surface, surfaceContainerLow = c.surface, surfaceContainer = c.surface,
        surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface2,
    )
}

val LocalAppColors = staticCompositionLocalOf { Light }

/** Shorthand inside composables: `C.ink`, `C.accent`… */
val C: AppColors
    @Composable get() = LocalAppColors.current

/** True inside a dark [AppTheme]. */
val LocalDark = staticCompositionLocalOf { false }

/**
 * Inter (bundled variable font, res/font/inter.ttf, SIL OFL: docs/licenses), the font Linear
 * uses. One file serves every weight.
 */
@OptIn(ExperimentalTextApi::class)
private val Inter = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { w ->
        Font(R.font.inter, w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
    },
)

/** Inter everywhere; disciplined scale, numbers semibold with tight tracking, headings semibold. */
private val AppTypography = Typography().withFont(Inter).let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontSize = 38.sp, lineHeight = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.0).sp),
        headlineLarge = t.headlineLarge.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp),
        headlineMedium = t.headlineMedium.copy(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        headlineSmall = t.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        titleLarge = t.titleLarge.copy(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleMedium = t.titleMedium.copy(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = t.titleSmall.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
        bodySmall = t.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Normal, letterSpacing = 0.sp),
        labelLarge = t.labelLarge.copy(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelMedium = t.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        labelSmall = t.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    )
}

private fun Typography.withFont(f: FontFamily) = Typography(
    displayLarge = displayLarge.copy(fontFamily = f), displayMedium = displayMedium.copy(fontFamily = f), displaySmall = displaySmall.copy(fontFamily = f),
    headlineLarge = headlineLarge.copy(fontFamily = f), headlineMedium = headlineMedium.copy(fontFamily = f), headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f), titleMedium = titleMedium.copy(fontFamily = f), titleSmall = titleSmall.copy(fontFamily = f),
    bodyLarge = bodyLarge.copy(fontFamily = f), bodyMedium = bodyMedium.copy(fontFamily = f), bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f), labelMedium = labelMedium.copy(fontFamily = f), labelSmall = labelSmall.copy(fontFamily = f),
)

/** Small corners: cards 12dp, buttons and fields 10dp, chips 8dp, pills 6dp. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(12.dp), extraLarge = RoundedCornerShape(16.dp),
)

/** Tabular figures for amounts, so columns of numbers line up. */
val Tnum = TextStyle(fontFeatureSettings = "tnum")

// Every category has its own hue, so lists and the "Where it went" bar read by colour. Fixed per
// category (never by rank). Red, amber and green are left out: they mean status. Only "Other"
// is grey; categories you add get a hue from the spare set, picked by their id.
private val CategoryHues = mapOf(
    "food" to Color(0xFFF47230), // orange
    "groceries" to Color(0xFF00B894), // teal
    "transport" to Color(0xFF257DE0), // blue
    "shopping" to Color(0xFFEE7FAC), // pink
    "bills" to Color(0xFF8B5CF6), // violet
    "home" to Color(0xFFA0704F), // brown
    "health" to Color(0xFF06B6D4), // cyan
    "fun" to Color(0xFFD946EF), // fuchsia
    "travel" to Color(0xFF0EA5E9), // sky
    "family" to Color(0xFFE05D8B), // raspberry
    "education" to Color(0xFF6D7FD9), // periwinkle
)
private val SpareHues = listOf(Color(0xFF14B8A6), Color(0xFFC084FC), Color(0xFFFB923C), Color(0xFF60A5FA), Color(0xFFF472B6))

/** Colour of a category; grey for "Other", a soft fill for uncategorised. */
@Composable
fun categoryColor(id: String?): Color = when (id) {
    null -> C.surface2
    "other" -> C.ink3
    else -> CategoryHues[id] ?: SpareHues[Math.floorMod(id.hashCode(), SpareHues.size)]
}

/** The app theme, light or dark (follows the phone). */
@Composable
fun AppTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) Dark else Light
    CompositionLocalProvider(LocalAppColors provides c, LocalDark provides dark) {
        MaterialTheme(colorScheme = scheme(c, dark), typography = AppTypography, shapes = AppShapes, content = content)
    }
}
