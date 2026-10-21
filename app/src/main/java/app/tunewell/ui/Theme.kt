package app.tunewell.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Violet = Color(0xFF6D4AFF)
private val Rose = Color(0xFFFF5E8A)

private val DarkFallback = darkColorScheme(
    primary = Color(0xFFC9BEFF),
    onPrimary = Color(0xFF2A1478),
    primaryContainer = Color(0xFF4B2FD6),
    onPrimaryContainer = Color(0xFFE6DEFF),
    secondary = Color(0xFFFFB1C4),
    secondaryContainer = Color(0xFF6E2440),
    tertiary = Rose,
    background = Color(0xFF101014),
    surface = Color(0xFF101014),
    surfaceContainer = Color(0xFF1C1B22),
    surfaceContainerHigh = Color(0xFF26252D),
    surfaceContainerHighest = Color(0xFF312F38),
)

private val LightFallback = lightColorScheme(
    primary = Violet,
    primaryContainer = Color(0xFFE6DEFF),
    onPrimaryContainer = Color(0xFF1D0761),
    secondary = Color(0xFFB0285A),
    secondaryContainer = Color(0xFFFFD9E1),
    tertiary = Rose,
)

private val TunewellType = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    )
}

/** Material You: follows the wallpaper on Android 12+, a violet/rose brand palette before that. */
@Composable
fun TunewellTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkFallback
        else -> LightFallback
    }
    MaterialTheme(colorScheme = scheme, typography = TunewellType, content = content)
}
