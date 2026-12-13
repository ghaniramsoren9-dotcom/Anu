package com.ghaniram.zoya.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.ghaniram.zoya.AnuSettingsStore

/** Runtime-observable design tokens used by the existing UI. */
var AnuPrimary by mutableStateOf(Color(0xFF6C38FF))
var AnuSecondary by mutableStateOf(Color(0xFF9D5CFF))
var AnuAccent by mutableStateOf(Color(0xFFC084FC))
var AnuSoft by mutableStateOf(Color(0xFFE9D5FF))
var AnuLavenderBg by mutableStateOf(Color(0xFFF3F0FF))
var AnuBackground by mutableStateOf(Color(0xFFF8F7FC))
var AnuCardSurface by mutableStateOf(Color(0xFFFFFFFF))
var AnuTextDark by mutableStateOf(Color(0xFF1A1230))
var AnuTextMuted by mutableStateOf(Color(0xFF8B82A0))
var AnuBorder by mutableStateOf(Color(0xFFEBE6FA))
var AnuStatusGreen by mutableStateOf(Color(0xFF22C55E))
var AnuDarkPrimary by mutableStateOf(Color(0xFF9D5CFF))
var AnuDarkBackground by mutableStateOf(Color(0xFF0F172A))
var AnuDarkCardSurface by mutableStateOf(Color(0xFF1E293B))
var AnuDarkBorder by mutableStateOf(Color(0xFF334155))
var AnuDarkTextPrimary by mutableStateOf(Color(0xFFF8FAFC))
var AnuDarkTextMuted by mutableStateOf(Color(0xFF94A3B8))
var AnuDarkInputBg by mutableStateOf(Color(0xFF0F172A))

data class AnuCustomColors(
    val isDark: Boolean,
    val background: Color,
    val cardBackground: Color,
    val cardBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val inputBackground: Color,
    val chipBackground: Color,
    val accentPrimary: Color,
    val accentSecondary: Color,
    val topBarTint: Color,
    val cardCornerDp: Float = 16f,
    val cardElevationDp: Float = 1f,
    val cardBorderWidthDp: Float = 1f,
    val surfaceStyle: String = "Glass",
    val fontFamily: FontFamily = FontFamily.SansSerif,
    val textScale: Float = 1.0f
)

val LocalAnuColors = staticCompositionLocalOf {
    AnuCustomColors(false, AnuBackground, AnuCardSurface, AnuBorder, AnuTextDark, AnuTextMuted, AnuLavenderBg, AnuLavenderBg, AnuPrimary, AnuSecondary, AnuTextDark)
}

private data class RuntimePalette(
    val accent: Color,
    val secondary: Color,
    val background: Color,
    val card: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val soft: Color,
    val lavender: Color
)

private fun paletteFor(name: String, dark: Boolean): RuntimePalette {
    if (!dark) {
        val accent = when (name) {
            "Ember" -> Color(0xFFD97706)
            "Abyss" -> Color(0xFF0891B2)
            "Rosewood" -> Color(0xFFE11D48)
            "Obsidian" -> Color(0xFF52525B)
            "Nocturne" -> Color(0xFF6366F1)
            else -> Color(0xFF6C38FF)
        }
        return RuntimePalette(accent, accent.copy(alpha = 0.82f), Color(0xFFF8FAFC), Color.White, Color(0xFFE2E8F0), Color(0xFF0F172A), Color(0xFF64748B), accent.copy(alpha = 0.12f), accent.copy(alpha = 0.08f))
    }
    return when (name) {
        "Obsidian" -> RuntimePalette(Color(0xFF94A3B8), Color(0xFFCBD5E1), Color(0xFF000000), Color(0xFF0A0A0C), Color(0xFF1F1F26), Color(0xFFFAFAFA), Color(0xFFA1A1AA), Color(0xFF1A1A22), Color(0xFF111116))
        "Nocturne" -> RuntimePalette(Color(0xFF818CF8), Color(0xFFA5B4FC), Color(0xFF000000), Color(0xFF080812), Color(0xFF1E1E36), Color(0xFFF1F5FF), Color(0xFFA5B4FC), Color(0xFF17172E), Color(0xFF101022))
        "Ember" -> RuntimePalette(Color(0xFFF59E0B), Color(0xFFFBBF24), Color(0xFF000000), Color(0xFF0C0906), Color(0xFF281F15), Color(0xFFFFF8EE), Color(0xFFD6C7B5), Color(0xFF211608), Color(0xFF14100B))
        "Abyss" -> RuntimePalette(Color(0xFF06B6D4), Color(0xFF22D3EE), Color(0xFF000000), Color(0xFF050B0D), Color(0xFF12282D), Color(0xFFECFEFF), Color(0xFF81C7D0), Color(0xFF0A2024), Color(0xFF081417))
        "Rosewood" -> RuntimePalette(Color(0xFFF43F5E), Color(0xFFFB7185), Color(0xFF000000), Color(0xFF0D0609), Color(0xFF2B121D), Color(0xFFFFF1F4), Color(0xFFE5A1B0), Color(0xFF220B15), Color(0xFF16090F))
        else -> RuntimePalette(Color(0xFF9D5CFF), Color(0xFFC084FC), Color(0xFF000000), Color(0xFF09090D), Color(0xFF1E1E2A), Color(0xFFF8FAFC), Color(0xFF94A3B8), Color(0xFF19122E), Color(0xFF110E1D))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun applyRuntimePalette(p: RuntimePalette) {
    AnuPrimary = p.accent
    AnuSecondary = p.secondary
    AnuAccent = p.secondary
    AnuSoft = p.soft
    AnuLavenderBg = p.lavender
    AnuBackground = p.background
    AnuCardSurface = p.card
    AnuTextDark = p.text
    AnuTextMuted = p.muted
    AnuBorder = p.border
    AnuDarkPrimary = p.accent
    AnuDarkBackground = p.background
    AnuDarkCardSurface = p.card
    AnuDarkBorder = p.border
    AnuDarkTextPrimary = p.text
    AnuDarkTextMuted = p.muted
    AnuDarkInputBg = p.background
    AnuStatusGreen = Color(0xFF22C55E)
}

private fun buildLightScheme(p: RuntimePalette) = lightColorScheme(
    primary = p.accent, onPrimary = Color.White, primaryContainer = p.soft, onPrimaryContainer = p.accent,
    secondary = p.secondary, onSecondary = Color.White, secondaryContainer = p.lavender, onSecondaryContainer = p.text,
    tertiary = p.secondary, onTertiary = Color.White, background = p.background, onBackground = p.text,
    surface = p.card, onSurface = p.text, surfaceVariant = p.lavender, onSurfaceVariant = p.muted,
    outline = p.border, outlineVariant = p.border, error = Color(0xFFEF4444)
)

private fun buildDarkScheme(p: RuntimePalette) = darkColorScheme(
    primary = p.accent, onPrimary = Color.White, primaryContainer = p.soft, onPrimaryContainer = p.secondary,
    secondary = p.secondary, onSecondary = Color.White, secondaryContainer = p.card, onSecondaryContainer = p.text,
    tertiary = p.secondary, onTertiary = p.background, background = p.background, onBackground = p.text,
    surface = p.card, onSurface = p.text, surfaceVariant = p.card, onSurfaceVariant = p.muted,
    outline = p.border, outlineVariant = p.border, error = Color(0xFFEF4444)
)

private fun fontFamilyFor(choice: String): FontFamily = when (choice) {
    "System" -> FontFamily.Default
    "Serif" -> FontFamily.Serif
    "Monospace" -> FontFamily.Monospace
    "Handwritten" -> FontFamily.Cursive
    else -> FontFamily.SansSerif
}

private fun textScaleFor(choice: String): Float = when (choice) {
    "Compact" -> 0.90f
    "Large" -> 1.12f
    "Larger" -> 1.24f
    else -> 1.0f
}

private fun cornerDpFor(choice: String): Float = when (choice) {
    "Sharp" -> 4f
    "Soft" -> 10f
    "Pillowy" -> 26f
    else -> 16f
}

private fun buildTypography(fontFamily: FontFamily) = Typography(
    displayLarge = TextStyle(fontFamily = fontFamily, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = TextStyle(fontFamily = fontFamily, fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontFamily = fontFamily, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = fontFamily, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = fontFamily, fontSize = 13.sp, lineHeight = 18.sp),
    bodySmall = TextStyle(fontFamily = fontFamily, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = fontFamily, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelMedium = TextStyle(fontFamily = fontFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun ZoyaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val store = androidx.compose.runtime.remember(context.applicationContext) { AnuSettingsStore.getInstance(context.applicationContext) }
    val settingsVersion by store.stateVersion.collectAsState()
    val effectiveDark = when (store.themeMode) {
        "Dark" -> true
        "Light" -> false
        else -> isSystemInDarkTheme()
    }
    val preset = store.themePreset
    val palette = paletteFor(preset, effectiveDark)
    val fontFamily = fontFamilyFor(store.typeface)
    val textScale = textScaleFor(store.textSize)
    val cornerDp = cornerDpFor(store.surfaceCorners)
    val surfaceStyle = store.surfaceStyle

    val styledCardBackground = when (surfaceStyle) {
        "Glass" -> palette.card.copy(alpha = if (effectiveDark) 0.90f else 0.93f)
        "Soft" -> if (effectiveDark) lerp(palette.card, Color(0xFF161620), 0.35f) else Color(0xFFFDFDFF)
        "Clay" -> if (effectiveDark) lerp(palette.card, Color(0xFF1C1C28), 0.45f) else Color(0xFFF9FAFC)
        else -> palette.card // "Flat" (clean, crisp default)
    }
    val styledCardBorder = when (surfaceStyle) {
        "Glass" -> if (effectiveDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.90f)
        "Clay" -> if (effectiveDark) Color.White.copy(alpha = 0.10f) else palette.border.copy(alpha = 0.85f)
        "Soft" -> palette.border.copy(alpha = if (effectiveDark) 0.65f else 0.45f)
        else -> palette.border
    }
    val cardElevationDp = when (surfaceStyle) {
        "Flat" -> 0f
        "Glass" -> if (effectiveDark) 2f else 3f
        "Soft" -> if (effectiveDark) 1f else 4f
        "Clay" -> if (effectiveDark) 4f else 7f
        else -> 0f
    }
    val cardBorderWidthDp = when (surfaceStyle) {
        "Clay" -> 1.2f
        "Soft" -> 0.6f
        "Glass" -> 1.0f
        else -> 1f
    }

    val view = LocalView.current
    // SideEffect publishes the selected palette and keeps status/navigation bars matched to AMOLED dark vs light.
    SideEffect {
        applyRuntimePalette(palette)
        val activity = context.findActivity()
        if (activity != null && !view.isInEditMode) {
            val window = activity.window
            window.decorView.setBackgroundColor(
                if (effectiveDark) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            )
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !effectiveDark
                isAppearanceLightNavigationBars = !effectiveDark
            }
        }
    }

    val colorScheme = if (effectiveDark) buildDarkScheme(palette) else buildLightScheme(palette)
    val customColors = AnuCustomColors(
        isDark = effectiveDark,
        background = palette.background,
        cardBackground = styledCardBackground,
        cardBorder = styledCardBorder,
        textPrimary = palette.text,
        textSecondary = palette.muted,
        inputBackground = palette.background,
        chipBackground = palette.lavender,
        accentPrimary = palette.accent,
        accentSecondary = palette.secondary,
        topBarTint = palette.text,
        cardCornerDp = cornerDp,
        cardElevationDp = cardElevationDp,
        cardBorderWidthDp = cardBorderWidthDp,
        surfaceStyle = surfaceStyle,
        fontFamily = fontFamily,
        textScale = textScale
    )

    // Read settingsVersion intentionally: it makes the root theme composition
    // observe every settings write, including changes made by the theme screen.
    if (settingsVersion < 0) Unit

    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density,
        fontScale = baseDensity.fontScale * textScale
    )

    CompositionLocalProvider(
        LocalAnuColors provides customColors,
        LocalDensity provides scaledDensity
    ) {
        MaterialTheme(colorScheme = colorScheme, typography = buildTypography(fontFamily)) {
            ProvideTextStyle(value = TextStyle(fontFamily = fontFamily)) {
                content()
            }
        }
    }
}
