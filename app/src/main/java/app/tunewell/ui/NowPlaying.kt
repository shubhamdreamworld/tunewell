package app.tunewell.ui

import android.net.Uri
import android.provider.MediaStore
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import app.tunewell.EXTRA_ALBUM_ID
import app.tunewell.PlayerUi
import kotlin.math.roundToInt

private val MediaItem.albumId: Long get() = mediaMetadata.extras?.getLong(EXTRA_ALBUM_ID) ?: -1L
private val MediaItem.songUri: Uri get() = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId)
private val MediaItem.title: String get() = mediaMetadata.title?.toString() ?: "Unknown"
/** Placeholder-art seed: the album, so the colour matches the library lists. */
private val MediaItem.album: String get() = mediaMetadata.albumTitle?.toString() ?: ""
private val MediaItem.artist: String get() = mediaMetadata.artist?.toString() ?: "Unknown artist"

class PlayerActions(
    val togglePlay: () -> Unit,
    val next: () -> Unit,
    val previous: () -> Unit,
    val seekTo: (Long) -> Unit,
    val toggleShuffle: () -> Unit,
    val cycleRepeat: () -> Unit,
    val skipTo: (Int) -> Unit,
    val remove: (Int) -> Unit,
    val move: (Int, Int) -> Unit,
    val sleep: (Int) -> Unit,
)

/** Floating card above the tabs: tap or swipe up to open, swipe sideways to skip. */
@Composable
fun MiniPlayer(state: PlayerUi, actions: PlayerActions, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val item = state.current ?: return
    var dragX by remember { mutableFloatStateOf(0f) }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 6.dp,
        modifier = modifier
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .fillMaxWidth()
            .offset { IntOffset((dragX / 3).roundToInt(), 0) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragX < -180) actions.next() else if (dragX > 180) actions.previous()
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                ) { _, d -> dragX += d }
            }
            .pointerInput(Unit) {
                var dy = 0f
                detectVerticalDragGestures(onDragEnd = { if (dy < -60) onExpand(); dy = 0f }) { _, d -> dy += d }
            }
            .clickable(onClick = onExpand),
    ) {
        Column {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(item.albumId, item.songUri, item.album, RoundedCornerShape(14.dp), Modifier.size(48.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = actions.togglePlay) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", Modifier.size(30.dp))
                }
                IconButton(onClick = actions.next) { Icon(Icons.Rounded.SkipNext, "Next") }
            }
            val progress = if (state.durationMs > 0) state.positionMs.toFloat() / state.durationMs else 0f
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(3.dp).padding(horizontal = 18.dp),
                trackColor = Color.Transparent,
                drawStopIndicator = {},
                gapSize = 0.dp,
            )
            Spacer(Modifier.height(4.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    state: PlayerUi,
    actions: PlayerActions,
    sleepMinutesLeft: () -> Int,
    onCollapse: () -> Unit,
) {
    val item = state.current ?: return
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val accent by produceState<Color?>(null, item.albumId) { value = artAccent(context, item.albumId, item.songUri) }
    val tint by animateColorAsState(accent ?: scheme.primary, tween(600), label = "tint")
    val top = lerp(scheme.surface, tint, 0.45f)
    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = dragY.coerceAtLeast(0f) }
            .background(Brush.verticalGradient(listOf(top, scheme.surface, scheme.surface)))
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { if (dragY > 220) onCollapse(); dragY = 0f },
                    onDragCancel = { dragY = 0f },
                ) { _, d -> dragY += d }
            },
    ) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, "Close player", Modifier.size(32.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("NOW PLAYING", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                    Text(
                        item.mediaMetadata.albumTitle?.toString().orEmpty(), style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { showQueue = true }) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Queue") }
            }

            Spacer(Modifier.weight(0.6f))
            // Art breathes: full size while playing, a little smaller when paused.
            val artScale by animateFloatAsState(if (state.isPlaying) 1f else 0.88f, tween(450), label = "art")
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer { scaleX = artScale; scaleY = artScale }
                    .pointerInput(Unit) {
                        var dx = 0f
                        detectHorizontalDragGestures(onDragEnd = {
                            if (dx < -150) actions.next() else if (dx > 150) actions.previous(); dx = 0f
                        }) { _, d -> dx += d }
                    },
            ) {
                Artwork(
                    item.albumId, item.songUri, item.album, RoundedCornerShape(32.dp),
                    Modifier.fillMaxSize().shadow(24.dp, RoundedCornerShape(32.dp), ambientColor = tint, spotColor = tint),
                    big = true,
                )
            }
            Spacer(Modifier.weight(0.6f))

            Column(Modifier.fillMaxWidth()) {
                Text(item.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = Modifier.basicMarquee())
                Spacer(Modifier.height(2.dp))
                Text(item.artist, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(16.dp))

            var scrubbing by remember { mutableStateOf<Float?>(null) }
            val duration = state.durationMs.coerceAtLeast(1)
            val shown = scrubbing ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
            Slider(
                value = shown,
                onValueChange = { scrubbing = it },
                onValueChangeFinished = { scrubbing?.let { actions.seekTo((it * duration).toLong()) }; scrubbing = null },
                colors = SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime((shown * duration).toLong()), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions.toggleShuffle) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (state.shuffle) tint else scheme.onSurfaceVariant)
                }
                IconButton(onClick = actions.previous, modifier = Modifier.size(60.dp)) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(40.dp)) }
                // Expressive play button: a circle while paused that squares off while playing.
                val corner by animateDpAsState(if (state.isPlaying) 26.dp else 44.dp, tween(300), label = "corner")
                Box(
                    Modifier.size(88.dp).clip(RoundedCornerShape(corner)).background(tint).clickable(onClick = actions.togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.isPlaying) "Pause" else "Play",
                        tint = if (tint.luminance() > 0.5f) Color.Black else Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
                IconButton(onClick = actions.next, modifier = Modifier.size(60.dp)) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(40.dp)) }
                IconButton(onClick = actions.cycleRepeat) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
                        tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) tint else scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(16.dp))

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                val left = if (state.sleepAt > 0) sleepMinutesLeft() else 0
                TextButton(onClick = { showSleep = true }) {
                    Icon(Icons.Rounded.Bedtime, null, Modifier.size(18.dp), tint = if (left > 0) tint else scheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(if (left > 0) "$left min" else "Sleep timer", color = if (left > 0) tint else scheme.onSurfaceVariant)
                }
                TextButton(onClick = { showQueue = true }) {
                    Text("Up next", color = scheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Rounded.KeyboardArrowUp, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showQueue) {
        ModalBottomSheet(onDismissRequest = { showQueue = false }) { QueueList(state, actions) }
    }
    if (showSleep) {
        ModalBottomSheet(onDismissRequest = { showSleep = false }) {
            Column(Modifier.padding(bottom = 24.dp)) {
                Text("Pause music after…", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                listOf(5, 15, 30, 45, 60, 90).forEach { m ->
                    Text(
                        "$m minutes", style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { actions.sleep(m); showSleep = false }.padding(horizontal = 24.dp, vertical = 14.dp),
                    )
                }
                if (state.sleepAt > 0) {
                    Text(
                        "Turn off timer", style = MaterialTheme.typography.bodyLarge, color = scheme.error,
                        modifier = Modifier.fillMaxWidth().clickable { actions.sleep(0); showSleep = false }.padding(horizontal = 24.dp, vertical = 14.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueList(state: PlayerUi, actions: PlayerActions) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (state.currentIndex - 1).coerceAtLeast(0))
    Text(
        "Queue · ${state.queue.size} songs", style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
    )
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().height(480.dp)) {
        itemsIndexed(state.queue, key = { i, it -> "$i-${it.mediaId}" }) { i, item ->
            val current = i == state.currentIndex
            Row(
                Modifier.fillMaxWidth()
                    .background(if (current) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else Color.Transparent)
                    .clickable { actions.skipTo(i) }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(item.albumId, item.songUri, item.album, RoundedCornerShape(10.dp), Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(item.artist, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (i > 0) IconButton(onClick = { actions.move(i, i - 1) }) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up") }
                if (!current) IconButton(onClick = { actions.remove(i) }) { Icon(Icons.Rounded.Close, "Remove") }
            }
        }
    }
}

