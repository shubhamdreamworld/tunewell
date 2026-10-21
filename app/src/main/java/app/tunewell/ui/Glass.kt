package app.tunewell.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.cos
import kotlin.math.sin

/** Shared blur source for floating glass (tab bar, mini player); null when glass is off. */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

/** The opaque surface colour, for screens that must cover what is underneath (Now Playing). */
val LocalBaseSurface = staticCompositionLocalOf { Color(0xFF111116) }

/**
 * Liquid Glass: content floats over a slowly drifting field of soft colour; panels are
 * frosted, translucent, with a bright rim on the lit edge. Floating chrome blurs whatever
 * scrolls underneath it (real backdrop blur via Haze on Android 12+, a tint below).
 */
@Composable
fun GlassBackdrop(accent: Color? = null) {
    val scheme = MaterialTheme.colorScheme
    val base = LocalBaseSurface.current
    val dark = base.luminance() < 0.5f
    val a by animateColorAsState(accent ?: scheme.primary, tween(1200), label = "glassA")
    val t = rememberInfiniteTransition(label = "glass")
    val phase by t.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Restart), label = "phase")
    val blobs = remember(a, scheme.tertiary, scheme.secondary) {
        listOf(a, scheme.tertiary, lerp(scheme.secondary, a, 0.3f), lerp(scheme.tertiary, Color(0xFF00C2FF), 0.5f))
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(base)
        blobs.forEachIndexed { i, c ->
            val ang = phase + i * 1.7f
            val cx = size.width * (0.5f + 0.38f * cos(ang * (0.6f + i * 0.15f)))
            val cy = size.height * (0.15f + 0.23f * i + 0.08f * sin(ang))
            val r = size.width * (0.75f + 0.1f * i)
            drawCircle(
                Brush.radialGradient(listOf(c.copy(alpha = if (dark) 0.42f else 0.35f), Color.Transparent), center = Offset(cx, cy), radius = r),
                radius = r, center = Offset(cx, cy),
            )
        }
        // A light veil keeps text readable over bright colour.
        drawRect(base.copy(alpha = if (dark) 0.35f else 0.25f))
    }
}

/** Frosted pane: translucent fill, specular rim, optional real backdrop blur. */
@Composable
fun Modifier.glass(shape: Shape, blur: Boolean = false, strength: Float = 1f): Modifier {
    val base = LocalBaseSurface.current
    val dark = base.luminance() < 0.5f
    val haze = LocalHaze.current
    val fill = if (dark) Color.White.copy(alpha = 0.07f * strength) else Color.White.copy(alpha = 0.45f * strength)
    val rim = Brush.linearGradient(
        listOf(Color.White.copy(alpha = if (dark) 0.45f else 0.9f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = if (dark) 0.18f else 0.5f)),
    )
    var m = this.clip(shape)
    if (blur && haze != null) {
        m = m.hazeEffect(
            state = haze,
            style = HazeStyle(
                backgroundColor = base,
                tint = HazeTint(if (dark) base.copy(alpha = 0.45f) else Color.White.copy(alpha = 0.55f)),
                blurRadius = 28.dp,
                noiseFactor = 0.04f,
            ),
        )
    }
    return m
        .background(fill, shape)
        .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = if (dark) 0.08f else 0.25f), Color.Transparent)), shape)
        .border(1.dp, rim, shape)
}

/** Floating capsule tab bar used by the Liquid Glass style. */
@Composable
fun GlassTabBar(nav: Nav) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(66.dp)
            .glass(RoundedCornerShape(33.dp), blur = true),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            val selected = nav.tab == t
            Column(
                Modifier
                    .clip(RoundedCornerShape(24.dp))
                    .then(if (selected) Modifier.background(scheme.primary.copy(alpha = 0.22f)) else Modifier)
                    .clickable(remember { MutableInteractionSource() }, indication = null) { nav.select(t) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(if (selected) t.selectedIcon else t.icon, t.label, tint = if (selected) scheme.primary else scheme.onSurface.copy(alpha = 0.8f), modifier = Modifier.size(24.dp))
                Text(t.label, style = MaterialTheme.typography.labelSmall, color = if (selected) scheme.primary else scheme.onSurface.copy(alpha = 0.8f), maxLines = 1)
            }
        }
    }
}

@Composable
fun GlassBox(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(24.dp), content: @Composable () -> Unit) {
    Box(modifier.glass(shape)) { content() }
}

/** Container colour that turns clear in Liquid Glass mode (pair with [glassIf]). */
@Composable
fun glassOr(color: Color): Color = if (LocalSettings.current.liquidGlass) Color.Transparent else color

@Composable
fun Modifier.glassIf(shape: Shape, blur: Boolean = false): Modifier = if (LocalSettings.current.liquidGlass) this.glass(shape, blur) else this
