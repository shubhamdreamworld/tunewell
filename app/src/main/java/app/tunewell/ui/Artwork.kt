package app.tunewell.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Album art keyed by album id; `null` entries remember albums without art. */
private object ArtCache {
    private val small = LruCache<Long, Holder>(400)
    private val large = LruCache<Long, Holder>(12)
    class Holder(val bitmap: Bitmap?)

    fun get(albumId: Long, big: Boolean) = (if (big) large else small).get(albumId)
    fun put(albumId: Long, big: Boolean, bmp: Bitmap?) = (if (big) large else small).put(albumId, Holder(bmp))
}

/**
 * [artKey] is [app.tunewell.Song.artKey]: an album id (shared cover), a negative per-file key
 * (that file's own embedded picture only) or [app.tunewell.NO_ART] (recordings: placeholder).
 */
suspend fun loadArt(context: Context, artKey: Long, songUri: Uri?, big: Boolean): Bitmap? {
    if (artKey == app.tunewell.NO_ART) return null
    ArtCache.get(artKey, big)?.let { return it.bitmap }
    val px = if (big) 1024 else 256
    val bmp = withContext(Dispatchers.IO) {
        runCatching {
            when {
                // Reads the picture embedded in the file itself.
                Build.VERSION.SDK_INT >= 29 && songUri != null -> context.contentResolver.loadThumbnail(songUri, Size(px, px), null)
                artKey >= 0 -> context.contentResolver.openInputStream(app.tunewell.albumArtUri(artKey))?.use { BitmapFactory.decodeStream(it) }
                else -> null
            }
        }.getOrNull()
    }
    ArtCache.put(artKey, big, bmp)
    return bmp
}

/** Square-ish art with a tinted placeholder (a mic for recordings) when there is none. */
@Composable
fun Artwork(
    artKey: Long,
    songUri: Uri?,
    title: String,
    shape: Shape,
    modifier: Modifier = Modifier,
    big: Boolean = false,
) {
    val context = LocalContext.current
    val image: ImageBitmap? by produceState(ArtCache.get(artKey, big)?.bitmap?.asImageBitmap(), artKey, big) {
        value = loadArt(context, artKey, songUri, big)?.asImageBitmap()
    }
    Box(modifier.clip(shape), contentAlignment = Alignment.Center) {
        val img = image
        if (img != null) {
            Image(img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            val recording = artKey == app.tunewell.NO_ART
            val (a, b) = if (recording) Color(0xFFFF8F00) to Color(0xFFE5376B) else placeholderColors(title)
            Box(
                Modifier.fillMaxSize().background(Brush.linearGradient(listOf(a, b))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (recording) Icons.Rounded.Mic else Icons.Rounded.MusicNote, null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxSize(0.38f),
                )
            }
        }
    }
}

private val placeholderPairs = listOf(
    Color(0xFF6D4AFF) to Color(0xFFFF5E8A),
    Color(0xFF0F9D8F) to Color(0xFF4A7BFF),
    Color(0xFFFF8A3D) to Color(0xFFE5376B),
    Color(0xFF3D5AFE) to Color(0xFF00B8D4),
    Color(0xFF8E24AA) to Color(0xFF3949AB),
    Color(0xFF2E7D32) to Color(0xFFC0CA33),
)

fun placeholderColors(seed: String) = placeholderPairs[(seed.hashCode() and 0x7fffffff) % placeholderPairs.size]

/** Dominant colour of the art, used to tint the Now Playing screen. */
suspend fun artAccent(context: Context, artKey: Long, songUri: Uri?): Color? {
    val bmp = loadArt(context, artKey, songUri, big = true) ?: return null
    return withContext(Dispatchers.Default) {
        val soft = if (Build.VERSION.SDK_INT >= 26 && bmp.config == Bitmap.Config.HARDWARE) bmp.copy(Bitmap.Config.ARGB_8888, false) else bmp
        val p = Palette.from(soft).maximumColorCount(16).generate()
        val swatch = p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch
        swatch?.let { Color(it.rgb) }
    }
}
