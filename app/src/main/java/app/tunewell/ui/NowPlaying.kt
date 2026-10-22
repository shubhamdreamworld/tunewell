package app.tunewell.ui

import android.app.Activity
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import app.tunewell.EXTRA_ALBUM_ID
import app.tunewell.EXTRA_ART_KEY
import app.tunewell.PlaybackService
import app.tunewell.Names
import app.tunewell.PlayerUi
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

private val MediaItem.artKey: Long get() = mediaMetadata.extras?.let { if (it.containsKey(EXTRA_ART_KEY)) it.getLong(EXTRA_ART_KEY) else it.getLong(EXTRA_ALBUM_ID, -1L) } ?: -1L
private val MediaItem.songUri: Uri?
    get() = mediaId.toLongOrNull()?.let { Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it.toString()) }
private val MediaItem.title: String get() = mediaMetadata.title?.toString() ?: "Unknown"
private val MediaItem.artist: String get() = mediaMetadata.artist?.toString() ?: "Unknown artist"
/** Placeholder-art seed: the album, so the colour matches the library lists. */
private val MediaItem.album: String get() = mediaMetadata.albumTitle?.toString() ?: ""

/** Floating card (or docked bar) above the tabs: tap or swipe up to open, swipe sideways to skip. */
@Composable
fun MiniPlayer(state: PlayerUi, onExpand: () -> Unit, modifier: Modifier = Modifier) {
    val vm = LocalVm.current
    val settings = LocalSettings.current
    val item = state.current ?: return
    val docked = settings.miniStyle == "Docked"
    var dragX by remember { mutableFloatStateOf(0f) }
    val progress = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    Surface(
        color = if (docked) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = if (docked) RoundedCornerShape(0.dp) else RoundedCornerShape(22.dp),
        shadowElevation = if (docked) 0.dp else 8.dp,
        modifier = modifier
            .then(if (docked) Modifier else Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
            .fillMaxWidth()
            .offset { IntOffset((dragX / 3).roundToInt(), 0) }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragX < -180) vm.next() else if (dragX > 180) vm.previous()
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
            if (docked) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(2.dp), drawStopIndicator = {}, gapSize = 0.dp)
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(item.artKey, item.songUri, item.album, artShape(0.55f), Modifier.size(48.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(item.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = vm::togglePlay) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", Modifier.size(30.dp))
                }
                IconButton(onClick = vm::next) { Icon(Icons.Rounded.SkipNext, "Next") }
            }
            if (!docked) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(3.dp).padding(horizontal = 18.dp),
                    trackColor = Color.Transparent, drawStopIndicator = {}, gapSize = 0.dp,
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(state: PlayerUi, onCollapse: () -> Unit) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val settings = LocalSettings.current
    val item = state.current ?: return
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val favorites by vm.favorites.collectAsState()
    val library by vm.library.collectAsState()
    val songId = item.mediaId.toLongOrNull()
    val song = songId?.let { library.byId[it] }

    val accent by produceState<Color?>(null, item.artKey) { value = artAccent(context, item.artKey, item.songUri) }
    val tint by animateColorAsState(accent ?: scheme.primary, tween(600), label = "tint")
    var showQueue by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var dragY by remember { mutableFloatStateOf(0f) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = dragY.coerceAtLeast(0f) }
            .background(LocalBaseSurface.current)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { if (dragY > 220) onCollapse(); dragY = 0f },
                    onDragCancel = { dragY = 0f },
                ) { _, d -> dragY += d }
            },
    ) {
        PlayerBackground(settings.playerStyle, item, tint)

        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCollapse) { Icon(Icons.Rounded.KeyboardArrowDown, "Close player", Modifier.size(32.dp)) }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (state.queue.size > 1) "PLAYING ${state.currentIndex + 1} OF ${state.queue.size}" else "NOW PLAYING",
                        style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, letterSpacing = 1.5.sp,
                    )
                    Text(item.album, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        if (song != null) {
                            DropdownMenuItem(text = { Text("Add to playlist") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) }, onClick = { menu = false; nav.addToPlaylist = listOf(song) })
                            if (library.albumOf(song) != null) DropdownMenuItem(text = { Text("Go to album") }, leadingIcon = { Icon(Icons.Rounded.Album, null) }, onClick = { menu = false; nav.push(Route.AlbumPage(library.albumOf(song)!!.id)) })
                            if (library.artists.any { a -> song.artists.any { Names.key(it) == Names.key(a.name) } }) DropdownMenuItem(text = { Text("Go to artist") }, leadingIcon = { Icon(Icons.Rounded.Person, null) }, onClick = { menu = false; nav.push(Route.ArtistPage(song.artists.first())) })
                            DropdownMenuItem(text = { Text("Edit song info") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { menu = false; nav.editTags = song })
                            DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(Icons.Rounded.Share, null) }, onClick = { menu = false; shareSongs(context, listOf(song)) })
                            DropdownMenuItem(text = { Text("Details") }, leadingIcon = { Icon(Icons.Rounded.Info, null) }, onClick = { menu = false; nav.details = song })
                        }
                        DropdownMenuItem(text = { Text("Equalizer") }, leadingIcon = { Icon(Icons.Rounded.Tune, null) }, onClick = { menu = false; nav.push(Route.Equalizer) })
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                AnimatedContent(showLyrics, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(200)) }, label = "art-lyrics") { lyricsOn ->
                    if (lyricsOn) LyricsPane(state, tint) else ArtPane(settings.playerStyle, state, item, tint)
                }
            }

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, modifier = Modifier.basicMarquee())
                    Spacer(Modifier.height(2.dp))
                    Text(item.artist, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (songId != null) {
                    val fav = songId in favorites
                    val scale by animateFloatAsState(if (fav) 1.15f else 1f, label = "fav")
                    IconButton(onClick = { vm.toggleFavorite(songId) }) {
                        Icon(
                            if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Remove from favourites" else "Add to favourites",
                            tint = if (fav) scheme.tertiary else scheme.onSurfaceVariant, modifier = Modifier.size(28.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))

            var scrubbing by remember { mutableStateOf<Float?>(null) }
            val duration = state.durationMs.coerceAtLeast(1)
            val shown = scrubbing ?: (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
            Slider(
                value = shown,
                onValueChange = { scrubbing = it },
                onValueChangeFinished = { scrubbing?.let { vm.seekTo((it * duration).toLong()) }; scrubbing = null },
                colors = SliderDefaults.colors(thumbColor = tint, activeTrackColor = tint),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime((shown * duration).toLong()), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("-" + formatTime(state.durationMs - (shown * duration).toLong()), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))

            val longForm = state.durationMs > 15 * 60_000 ||
                item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE ||
                item.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (longForm) IconButton(onClick = { vm.seekBy(-10_000) }) { Icon(Icons.Rounded.Replay10, "Back 10 seconds") }
                else IconButton(onClick = vm::toggleShuffle) { Icon(Icons.Rounded.Shuffle, "Shuffle", tint = if (state.shuffle) tint else scheme.onSurfaceVariant) }
                IconButton(onClick = vm::previous, modifier = Modifier.size(60.dp)) { Icon(Icons.Rounded.SkipPrevious, "Previous", Modifier.size(40.dp)) }
                val corner by animateDpAsState(if (state.isPlaying && settings.morphingPlayButton) 26.dp else 44.dp, tween(300), label = "corner")
                Box(
                    Modifier.size(88.dp).shadow(12.dp, RoundedCornerShape(corner), ambientColor = tint, spotColor = tint)
                        .clip(RoundedCornerShape(corner)).background(tint).clickable(onClick = vm::togglePlay),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (state.isPlaying) "Pause" else "Play",
                        tint = if (tint.luminance() > 0.5f) Color.Black else Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
                IconButton(onClick = vm::next, modifier = Modifier.size(60.dp)) { Icon(Icons.Rounded.SkipNext, "Next", Modifier.size(40.dp)) }
                if (longForm) IconButton(onClick = { vm.seekBy(10_000) }) { Icon(Icons.Rounded.Forward10, "Forward 10 seconds") }
                else IconButton(onClick = vm::cycleRepeat) {
                    Icon(
                        if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, "Repeat",
                        tint = if (state.repeatMode != Player.REPEAT_MODE_OFF) tint else scheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))

            // Bottom tools: speed, sleep, lyrics, queue.
            Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainerHigh.copy(alpha = 0.7f), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    val speedLabel = if (state.speed != 1f) "%.2f".format(state.speed).trimEnd('0').trimEnd('.') + "×" else "Speed"
                    ToolButton(Icons.Rounded.Speed, speedLabel, state.speed != 1f || state.pitch != 1f, tint) { showSpeed = true }
                    val left = if (state.sleepAt > 0) vm.sleepMinutesLeft() else 0
                    ToolButton(Icons.Rounded.Bedtime, when { state.sleepEndOfSong -> "Song end"; left > 0 -> "$left min"; else -> "Sleep" }, left > 0 || state.sleepEndOfSong, tint) { showSleep = true }
                    ToolButton(Icons.Rounded.Lyrics, "Lyrics", showLyrics, tint) { showLyrics = !showLyrics }
                    ToolButton(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", false, tint) { showQueue = true }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }

    if (showLyrics && settings.keepScreenOnLyrics) {
        val activity = context as? Activity
        DisposableEffect(Unit) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }
    if (showQueue) ModalBottomSheet(onDismissRequest = { showQueue = false }) { QueueList(state) }
    if (showSleep) ModalBottomSheet(onDismissRequest = { showSleep = false }) { SleepSheet(state) { showSleep = false } }
    if (showSpeed) ModalBottomSheet(onDismissRequest = { showSpeed = false }) { SpeedSheet(state) }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, active: Boolean, tint: Color, onClick: () -> Unit) {
    val c = if (active) tint else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = c, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = c, maxLines = 1)
    }
}

/** Background behind the player: tinted gradient, blurred artwork, or a dark vinyl stage. */
@Composable
private fun PlayerBackground(style: String, item: MediaItem, tint: Color) {
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    when {
        style == "Blur" && Build.VERSION.SDK_INT >= 31 -> {
            val bmp by produceState<android.graphics.Bitmap?>(null, item.artKey) { value = loadArt(context, item.artKey, item.songUri, big = false) }
            Box(Modifier.fillMaxSize().background(lerp(LocalBaseSurface.current, tint, 0.35f)))
            bmp?.let {
                Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().blur(60.dp).graphicsLayer { alpha = 0.75f })
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(LocalBaseSurface.current.copy(alpha = 0.35f), LocalBaseSurface.current.copy(alpha = 0.65f), LocalBaseSurface.current.copy(alpha = 0.95f)))))
        }
        style == "Vinyl" -> Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(lerp(LocalBaseSurface.current, tint, 0.35f), LocalBaseSurface.current), radius = 1400f)))
        else -> Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(lerp(LocalBaseSurface.current, tint, 0.45f), LocalBaseSurface.current, LocalBaseSurface.current))))
    }
}

@Composable
private fun ArtPane(style: String, state: PlayerUi, item: MediaItem, tint: Color) {
    val vm = LocalVm.current
    val swipe = Modifier.pointerInput(Unit) {
        var dx = 0f
        detectHorizontalDragGestures(onDragEnd = {
            if (dx < -150) vm.next() else if (dx > 150) vm.previous(); dx = 0f
        }) { _, d -> dx += d }
    }
    if (style == "Vinyl") {
        // A record that spins while playing; the art is the label.
        var angle by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(state.isPlaying) {
            while (state.isPlaying) {
                delay(16)
                angle = (angle + 0.6f) % 360f
            }
        }
        Box(Modifier.fillMaxWidth(0.92f).aspectRatio(1f).then(swipe), contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxSize().shadow(24.dp, CircleShape, ambientColor = tint, spotColor = tint).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(Color(0xFF2A2A2E), Color(0xFF0E0E10), Color(0xFF1C1C20), Color(0xFF0A0A0C)))),
            )
            Artwork(item.artKey, item.songUri, item.album, CircleShape, Modifier.fillMaxSize(0.62f).rotate(angle), big = true)
            Box(Modifier.size(18.dp).clip(CircleShape).background(LocalBaseSurface.current))
        }
    } else {
        // Art breathes: full size while playing, a little smaller when paused.
        val artScale by animateFloatAsState(if (state.isPlaying) 1f else 0.88f, tween(450), label = "art")
        Box(Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer { scaleX = artScale; scaleY = artScale }.then(swipe)) {
            Artwork(
                item.artKey, item.songUri, item.album, artShape(1.3f),
                Modifier.fillMaxSize().shadow(28.dp, artShape(1.3f), ambientColor = tint, spotColor = tint),
                big = true,
            )
        }
    }
}

@Composable
private fun LyricsPane(state: PlayerUi, tint: Color) {
    val vm = LocalVm.current
    val lyrics by vm.lyrics.collectAsState()
    val loading by vm.lyricsLoading.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val l = lyrics?.takeIf { it.songKey == state.current?.mediaId }
    if (l == null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.Lyrics, null, Modifier.size(48.dp), tint = scheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Text("No lyrics for this song", style = MaterialTheme.typography.titleMedium)
            Text(
                "Tunewell reads lyrics stored in the file and matching .lrc files.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
            )
            if (loading) CircularProgressIndicator(Modifier.padding(8.dp))
            else Button(onClick = vm::findLyricsOnline) { Text("Search online (lrclib.net)") }
        }
        return
    }
    val listState = rememberLazyListState()
    val active = if (l.synced) l.lines.indexOfLast { it.timeMs <= state.positionMs + 300 }.coerceAtLeast(0) else -1
    LaunchedEffect(active) {
        if (active >= 0) listState.animateScrollToItem((active - 2).coerceAtLeast(0))
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 24.dp)) {
        itemsIndexed(l.lines) { i, line ->
            val isActive = i == active
            val alpha by animateFloatAsState(if (!l.synced || isActive) 1f else if (i < active) 0.35f else 0.55f, label = "lyric")
            Text(
                line.text.ifBlank { "♪" },
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = if (l.synced) 24.sp else 19.sp, lineHeight = if (l.synced) 32.sp else 27.sp),
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                color = (if (isActive) tint else scheme.onSurface).copy(alpha = alpha),
                modifier = Modifier.fillMaxWidth()
                    .then(if (l.synced) Modifier.clickable { vm.seekTo(line.timeMs) } else Modifier)
                    .padding(vertical = 6.dp),
            )
        }
        item {
            Text("Lyrics: ${l.source}", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun SleepSheet(state: PlayerUi, close: () -> Unit) {
    val vm = LocalVm.current
    Column(Modifier.padding(bottom = 24.dp).navigationBarsPadding()) {
        Text("Pause music after…", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(5, 15, 30, 45).forEach { m -> FilterChip(false, { vm.setSleepTimer(m); close() }, label = { Text("$m min") }) }
        }
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(60 to "1 h", 90 to "1.5 h", 120 to "2 h").forEach { (m, label) -> FilterChip(false, { vm.setSleepTimer(m); close() }, label = { Text(label) }) }
        }
        Text(
            "At the end of this song", style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().clickable { vm.setSleepTimer(PlaybackService.SLEEP_END_OF_SONG); close() }.padding(horizontal = 24.dp, vertical = 14.dp),
        )
        if (state.sleepAt > 0 || state.sleepEndOfSong) {
            Text(
                "Turn off timer", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth().clickable { vm.setSleepTimer(0); close() }.padding(horizontal = 24.dp, vertical = 14.dp),
            )
        }
    }
}

@Composable
private fun SpeedSheet(state: PlayerUi) {
    val vm = LocalVm.current
    var speed by remember { mutableFloatStateOf(state.speed) }
    var pitch by remember { mutableFloatStateOf(state.pitch) }
    Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
        Text("Playback speed", style = MaterialTheme.typography.titleMedium)
        Text("Great for voice notes, podcasts and audiobooks.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { v ->
                FilterChip(abs(speed - v) < 0.01f, { speed = v; vm.setSpeed(speed, pitch) }, label = { Text("%.2f".format(v).trimEnd('0').trimEnd('.') + "×") })
            }
        }
        Text("Speed  ${"%.2f".format(speed)}×", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
        Slider(speed, { speed = (it * 20).roundToInt() / 20f }, onValueChangeFinished = { vm.setSpeed(speed, pitch) }, valueRange = 0.5f..3f)
        Text("Pitch  ${"%.2f".format(pitch)}", style = MaterialTheme.typography.labelLarge)
        Slider(pitch, { pitch = (it * 20).roundToInt() / 20f }, onValueChangeFinished = { vm.setSpeed(speed, pitch) }, valueRange = 0.5f..2f)
        OutlinedButton(onClick = { speed = 1f; pitch = 1f; vm.setSpeed(1f, 1f) }) { Text("Reset") }
    }
}

@Composable
private fun QueueList(state: PlayerUi) {
    val vm = LocalVm.current
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (state.currentIndex - 1).coerceAtLeast(0))
    Row(Modifier.padding(horizontal = 24.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Up next", style = MaterialTheme.typography.titleMedium)
            val remaining = state.queue.drop(state.currentIndex + 1).sumOf { it.mediaMetadata.durationMs ?: 0 }
            Text("${plural(state.queue.size, "song")} · ${formatTotal(remaining)} left", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = vm::clearQueueAfterCurrent) { Text("Clear") }
    }
    LazyColumn(state = list, modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)) {
        itemsIndexed(state.queue, key = { i, it -> "$i-${it.mediaId}" }) { i, item ->
            val current = i == state.currentIndex
            Row(
                Modifier.fillMaxWidth()
                    .background(if (current) MaterialTheme.colorScheme.primary.copy(alpha = 0.1f) else Color.Transparent)
                    .clickable { vm.skipToQueueItem(i) }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(item.artKey, item.songUri, item.album, artShape(0.45f), Modifier.size(44.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(item.artist, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (i > 0) IconButton(onClick = { vm.moveInQueue(i, i - 1) }) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up") }
                if (!current) IconButton(onClick = { vm.removeFromQueue(i) }) { Icon(Icons.Rounded.Close, "Remove") }
            }
        }
    }
}
