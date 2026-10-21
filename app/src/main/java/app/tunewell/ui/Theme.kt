package app.tunewell.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.tunewell.SettingsState
import app.tunewell.ThemeMode

val AccentChoices = listOf(
    0xFF6D4AFF, // violet
    0xFFFF5E8A, // rose
    0xFF00A884, // green
    0xFF1E88E5, // blue
    0xFFFF8F00, // amber
    0xFFE53935, // red
    0xFF00ACC1, // cyan
    0xFF8D6E63, // mocha
)

private fun seeded(seed: Color, dark: Boolean): ColorScheme {
    val tertiary = Color(0xFFFF5E8A)
    return if (dark) darkColorScheme(
        primary = lerp(seed, Color.White, 0.55f),
        onPrimary = lerp(seed, Color.Black, 0.7f),
        primaryContainer = lerp(seed, Color.Black, 0.45f),
        onPrimaryContainer = lerp(seed, Color.White, 0.85f),
        secondary = lerp(seed, Color.White, 0.65f),
        secondaryContainer = lerp(lerp(seed, Color(0xFF808080), 0.5f), Color.Black, 0.55f),
        onSecondaryContainer = lerp(seed, Color.White, 0.88f),
        tertiary = lerp(tertiary, Color.White, 0.4f),
        background = Color(0xFF111116),
        surface = Color(0xFF111116),
        surfaceContainerLowest = Color(0xFF0B0B0F),
        surfaceContainerLow = Color(0xFF17171D),
        surfaceContainer = lerp(Color(0xFF1C1B22), seed, 0.04f),
        surfaceContainerHigh = lerp(Color(0xFF26252D), seed, 0.05f),
        surfaceContainerHighest = lerp(Color(0xFF312F38), seed, 0.06f),
        surfaceVariant = Color(0xFF2B2A32),
    ) else lightColorScheme(
        primary = lerp(seed, Color.Black, 0.1f),
        primaryContainer = lerp(seed, Color.White, 0.8f),
        onPrimaryContainer = lerp(seed, Color.Black, 0.7f),
        secondary = lerp(seed, Color(0xFF555555), 0.4f),
        secondaryContainer = lerp(seed, Color.White, 0.86f),
        onSecondaryContainer = lerp(seed, Color.Black, 0.72f),
        tertiary = tertiary,
        surfaceContainer = lerp(Color(0xFFF3F1F6), seed, 0.03f),
        surfaceContainerHigh = lerp(Color(0xFFECEAF0), seed, 0.04f),
        surfaceContainerHighest = lerp(Color(0xFFE6E4EA), seed, 0.05f),
    )
}

private fun ColorScheme.blackened() = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF080808),
    surfaceContainer = Color(0xFF0F0F12),
    surfaceContainerHigh = Color(0xFF17171B),
    surfaceContainerHighest = Color(0xFF202025),
)

private val TunewellType = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    )
}

/** Material You on Android 12+ (or a chosen accent), with light, dark and pure-black modes. */
@Composable
fun TunewellTheme(settings: SettingsState, content: @Composable () -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (settings.theme) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.Black -> true
    }
    val context = LocalContext.current
    var scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> seeded(Color(settings.accent), dark)
    }
    if (settings.theme == ThemeMode.Black) scheme = scheme.blackened()
    val base = scheme.surface
    if (settings.liquidGlass) {
        // Screens become see-through so the glass backdrop shows; sheets, menus and dialogs
        // stay mostly opaque so text over moving content remains readable.
        scheme = scheme.copy(
            background = Color.Transparent,
            surface = Color.Transparent,
            surfaceContainerLowest = scheme.surfaceContainerLowest.copy(alpha = 0.55f),
            surfaceContainerLow = scheme.surfaceContainerLow.copy(alpha = 0.94f),
            surfaceContainer = scheme.surfaceContainer.copy(alpha = 0.9f),
            surfaceContainerHigh = scheme.surfaceContainerHigh.copy(alpha = 0.92f),
            surfaceContainerHighest = scheme.surfaceContainerHighest.copy(alpha = 0.92f),
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalBaseSurface provides base) {
        MaterialTheme(colorScheme = scheme, typography = TunewellType, content = content)
    }
}
