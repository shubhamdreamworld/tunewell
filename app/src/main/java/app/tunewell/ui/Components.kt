package app.tunewell.ui

import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlaylistRemove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateFloat
import app.tunewell.Song
import app.tunewell.Names
import app.tunewell.SongKind

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun formatTotal(ms: Long): String {
    val min = ms / 60_000
    return if (min >= 60) "${min / 60} h ${min % 60} min" else "$min min"
}

fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

/** One song in any list. Tap plays the list from here; ⋮ or long-press opens actions. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song,
    list: List<Song>,
    index: Int,
    modifier: Modifier = Modifier,
    leadingNumber: Int? = null,
    sheet: SongSheet = SongSheet(song),
    trailing: (@Composable () -> Unit)? = null,
) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val player by vm.player.collectAsState()
    val isCurrent = player.current?.mediaId == song.id.toString()
    val accent = MaterialTheme.colorScheme.primary
    Row(
        modifier
            .fillMaxWidth()
            .combinedClickable(onClick = { vm.play(list, index) }, onLongClick = { nav.songSheet = sheet })
            .background(if (isCurrent) accent.copy(alpha = 0.08f) else Color.Transparent)
            .padding(start = 16.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingNumber != null) {
            Box(Modifier.width(36.dp), contentAlignment = Alignment.CenterStart) {
                if (isCurrent) PlayingBars(player.isPlaying, accent, Modifier.size(18.dp))
                else Text("$leadingNumber", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                Artwork(song.artKey, song.uri, song.album, RoundedCornerShape(12.dp), Modifier.size(52.dp))
                if (isCurrent) {
                    Box(Modifier.size(52.dp).background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        PlayingBars(player.isPlaying, Color.White, Modifier.size(22.dp))
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
            )
            val sub = buildString {
                append(if (song.kind == SongKind.Recording) song.folderName else song.artist)
                if (song.durationMs > 0) append(" · ").append(formatTime(song.durationMs))
                if (song.needsVlc || song.extension in setOf("flac", "alac", "wav", "dsf", "ape", "wv")) append(" · ").append(song.extension.uppercase())
            }
            Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (trailing != null) trailing()
        IconButton(onClick = { nav.songSheet = sheet }) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** Three bouncing bars for the playing song. */
@Composable
fun PlayingBars(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "bars")
    val phases = listOf(0, 180, 360).map { delay ->
        t.animateFloat(
            initialValue = 0.3f, targetValue = 1f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(520, delayMillis = delay),
                androidx.compose.animation.core.RepeatMode.Reverse,
            ),
            label = "bar",
        )
    }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
        phases.forEach { p ->
            val h = if (playing) p.value else 0.35f
            Box(Modifier.weight(1f).fillMaxSize(h).clip(RoundedCornerShape(2.dp)).background(color))
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
fun EmptyState(icon: ImageVector, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(80.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            action()
        }
    }
}

/** 2x2 grid of album covers for a playlist, or a tinted icon when it is empty. */
@Composable
fun MosaicArt(songs: List<Song>, title: String, modifier: Modifier = Modifier, corner: Int = 20) {
    val albums = songs.distinctBy { it.artKey }.take(4)
    val shape = RoundedCornerShape(corner.dp)
    when {
        albums.size >= 4 -> Column(modifier.clip(shape)) {
            for (r in 0..1) Row(Modifier.weight(1f)) {
                for (c in 0..1) {
                    val s = albums[r * 2 + c]
                    Artwork(s.artKey, s.uri, s.album, RoundedCornerShape(0.dp), Modifier.weight(1f).fillMaxSize())
                }
            }
        }
        albums.isNotEmpty() -> Artwork(albums[0].artKey, albums[0].uri, albums[0].album, shape, modifier)
        else -> Artwork(-title.hashCode().toLong() - 1000, null, title, shape, modifier)
    }
}

@Composable
fun SheetAction(icon: ImageVector, label: String, tint: Color = MaterialTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint)
        Spacer(Modifier.width(20.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

/** The app-wide sheets and dialogs driven by [Nav]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalSheets() {
    val nav = LocalNav.current
    val vm = LocalVm.current
    val context = LocalContext.current
    val favorites by vm.favorites.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val library by vm.library.collectAsState()

    nav.songSheet?.let { req ->
        val song = req.song
        ModalBottomSheet(onDismissRequest = { nav.songSheet = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Row(Modifier.padding(horizontal = 24.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(song.artKey, song.uri, song.album, RoundedCornerShape(14.dp), Modifier.size(60.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(song.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${song.artist} · ${song.album}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { vm.toggleFavorite(song.id) }) {
                    val fav = song.id in favorites
                    Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favourite", tint = if (fav) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider()
            Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
                fun close() { nav.songSheet = null }
                SheetAction(Icons.AutoMirrored.Rounded.QueueMusic, "Play next") { vm.playNext(listOf(song)); close() }
                SheetAction(Icons.Rounded.Add, "Add to queue") { vm.addToQueue(listOf(song)); close() }
                SheetAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to playlist") { nav.addToPlaylist = listOf(song); close() }
                if (req.playlist != null && req.index >= 0) {
                    SheetAction(Icons.Rounded.PlaylistRemove, "Remove from “${req.playlist.name}”") { vm.removeFromPlaylist(req.playlist, req.index); close() }
                }
                if (library.albumOf(song) != null) SheetAction(Icons.Rounded.Album, "Go to album") { close(); nav.push(Route.AlbumPage(library.albumOf(song)!!.id)) }
                if (library.artists.any { a -> song.artists.any { Names.key(it) == Names.key(a.name) } }) SheetAction(Icons.Rounded.Person, "Go to artist") { close(); nav.push(Route.ArtistPage(song.artists.first())) }
                SheetAction(Icons.Rounded.Folder, "Open folder") { close(); nav.push(Route.FolderPage(song.folderPath)) }
                SheetAction(Icons.Rounded.Edit, "Edit song info") { nav.editTags = song; close() }
                SheetAction(Icons.Rounded.Share, "Share (Bluetooth, Quick Share, WhatsApp…)") {
                    close()
                    shareSongs(context, listOf(song))
                }
                SheetAction(Icons.Rounded.Info, "Details") { nav.details = song; close() }
                SheetAction(Icons.Rounded.VisibilityOff, "Hide this folder", MaterialTheme.colorScheme.error) { vm.blockFolder(song.folderPath); close() }
            }
        }
    }

    nav.addToPlaylist?.let { songs ->
        ModalBottomSheet(onDismissRequest = { nav.addToPlaylist = null }) {
            Text(
                if (songs.size == 1) "Add “${songs[0].title}” to…" else "Add ${songs.size} songs to…",
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            LazyColumn(Modifier.heightIn(max = 460.dp).navigationBarsPadding(), contentPadding = PaddingValues(bottom = 16.dp)) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.newPlaylist = songs; nav.addToPlaylist = null }.padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        Spacer(Modifier.width(16.dp))
                        Text("New playlist", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { songs.forEach { if (it.id !in favorites) vm.toggleFavorite(it.id) }; nav.addToPlaylist = null }
                            .padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.tertiary)
                        }
                        Spacer(Modifier.width(16.dp))
                        Text("Favourites", style = MaterialTheme.typography.bodyLarge)
                    }
                }
                items(playlists, key = { it.id }) { p ->
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.addToPlaylist(p, songs); nav.addToPlaylist = null }.padding(horizontal = 24.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MosaicArt(p.songs, p.name, Modifier.size(48.dp), corner = 12)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(p.name, style = MaterialTheme.typography.bodyLarge)
                            Text(plural(p.songs.size, "song"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    nav.newPlaylist?.let { songs ->
        TextInputDialog("New playlist", "Name", "", "Create", onDismiss = { nav.newPlaylist = null }) { name ->
            vm.createPlaylist(name, songs)
            nav.newPlaylist = null
        }
    }

    nav.editTags?.let { song -> EditTagsDialog(song) { nav.editTags = null } }

    nav.details?.let { song ->
        AlertDialog(
            onDismissRequest = { nav.details = null },
            confirmButton = { TextButton(onClick = { nav.details = null }) { Text("Close") } },
            title = { Text(song.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    DetailLine("Artist", song.artist)
                    DetailLine("Album", song.album)
                    DetailLine("Length", if (song.durationMs > 0) formatTime(song.durationMs) else "Unknown")
                    DetailLine("Format", "${song.extension.uppercase()} (${song.mimeType.ifEmpty { "unknown" }})${if (song.needsVlc) " · played by LibVLC" else ""}")
                    DetailLine("Size", "%.1f MB".format(song.size / 1_048_576f))
                    if (song.durationMs > 0 && song.size > 0) DetailLine("Bitrate", "≈ ${song.size * 8 / song.durationMs} kbps")
                    DetailLine("Type", song.kind.name)
                    DetailLine("File", song.path)
                }
            },
        )
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun TextInputDialog(title: String, label: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EditTagsDialog(song: Song, onDone: () -> Unit) {
    val vm = LocalVm.current
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist) }
    var album by remember { mutableStateOf(song.album) }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Edit song info") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(album, { album = it }, label = { Text("Album") }, singleLine = true)
                Text(
                    "Changes are saved in Tunewell and kept in backups; the music file itself is not modified.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { vm.editTags(song, title, artist, album); onDone() }) { Text("Save") } },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.resetTags(song); onDone() }) { Text("Reset") }
                TextButton(onClick = onDone) { Text("Cancel") }
            }
        },
    )
}

/** Up/down buttons used to reorder playlist songs. */
@Composable
fun ReorderButtons(canUp: Boolean, canDown: Boolean, onUp: () -> Unit, onDown: () -> Unit) {
    Column {
        IconButton(onClick = onUp, enabled = canUp, modifier = Modifier.size(28.dp)) { Icon(Icons.Rounded.KeyboardArrowUp, "Move up") }
        IconButton(onClick = onDown, enabled = canDown, modifier = Modifier.size(28.dp)) { Icon(Icons.Rounded.KeyboardArrowDown, "Move down") }
    }
}

@Composable
fun AlbumCard(title: String, subtitle: String, modifier: Modifier = Modifier, onClick: () -> Unit, art: @Composable (Modifier) -> Unit) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick).padding(4.dp)) {
        art(Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(8.dp))
        Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
        Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
    }
}

@Composable
fun IconTile(icon: ImageVector, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = color)
    }
}

@Composable
fun EqIcon() = Icon(Icons.Rounded.Equalizer, null)

/**
 * Draggable scroll thumb for long lists (1000 downloads, a big library): drag it to jump
 * anywhere. Only the thumb takes touches, so row buttons underneath keep working.
 */
@Composable
fun FastScrollbar(state: androidx.compose.foundation.lazy.LazyListState, modifier: Modifier = Modifier) {
    val info = state.layoutInfo
    val total = info.totalItemsCount
    val visible = info.visibleItemsInfo.size
    if (total < 40 || visible == 0) return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableStateOf(0f) }
    val scrolling = state.isScrollInProgress || dragging
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        if (scrolling) 1f else 0.35f,
        androidx.compose.animation.core.tween(if (scrolling) 120 else 1500),
        label = "thumb",
    )
    val frac = if (dragging) dragFrac else (state.firstVisibleItemIndex.toFloat() / (total - visible).coerceAtLeast(1)).coerceIn(0f, 1f)
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.width(30.dp)) {
        val thumbH = 64.dp
        val trackPx = with(androidx.compose.ui.platform.LocalDensity.current) { (maxHeight - thumbH).toPx() }.coerceAtLeast(1f)
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { androidx.compose.ui.unit.IntOffset(0, (frac * trackPx).toInt()) }
                .size(30.dp, thumbH)
                .pointerInput(total) {
                    detectVerticalDragGestures(
                        onDragStart = { dragFrac = frac; dragging = true },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                    ) { change, dy ->
                        change.consume()
                        dragFrac = (dragFrac + dy / trackPx).coerceIn(0f, 1f)
                        val target = (dragFrac * (total - 1)).toInt()
                        scope.launch { state.scrollToItem(target) }
                    }
                },
            contentAlignment = Alignment.CenterEnd,
        ) {
            Box(
                Modifier
                    .padding(end = 3.dp)
                    .size(if (dragging) 10.dp else 6.dp, thumbH)
                    .graphicsLayer { this.alpha = alpha }
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

/**
 * Share songs as audio files: Bluetooth, Quick Share / Nearby Share, WhatsApp, email...
 * The read grant travels with ClipData so the receiving app (even through the system
 * chooser) can open MediaStore files.
 */
fun shareSongs(context: android.content.Context, songs: List<Song>) {
    if (songs.isEmpty()) return
    val uris = ArrayList(songs.map { it.uri })
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    }
    send.type = songs.map { it.mimeType }.distinct().singleOrNull()?.takeIf { it.isNotBlank() } ?: "audio/*"
    send.clipData = android.content.ClipData.newRawUri(songs[0].title, uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
    send.putExtra(Intent.EXTRA_SUBJECT, if (songs.size == 1) songs[0].title else "${songs.size} songs")
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val chooser = Intent.createChooser(send, if (songs.size == 1) "Share “${songs[0].title}”" else "Share ${songs.size} songs")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(chooser) }
}
