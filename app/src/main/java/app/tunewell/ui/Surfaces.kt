package app.tunewell.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** The opaque surface colour, for screens that must cover what is underneath (Now Playing). */
val LocalBaseSurface = staticCompositionLocalOf { Color(0xFF111116) }
