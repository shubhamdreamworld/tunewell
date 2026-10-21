package app.tunewell.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tunewell.Album
import app.tunewell.Artist
import app.tunewell.LibraryUi
import app.tunewell.Song
import kotlinx.coroutines.launch

/** Song-level actions every list shares. */
class SongActions(
    val play: (List<Song>, Int) -> Unit,
    val shuffle: (List<Song>) -> Unit,
    val playNext: (Song) -> Unit,
    val addToQueue: (Song) -> Unit,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    library: LibraryUi,
    currentId: String?,
    actions: SongActions,
    bottomPadding: PaddingValues,
    showBatteryTip: Boolean,
    onBatteryTip: () -> Unit,
    onDismissBatteryTip: () -> Unit,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val tabs = listOf("Songs", "Albums", "Artists")
    val pager = rememberPagerState { tabs.size }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AnimatedContent(searching, label = "header") { isSearching ->
            if (isSearching) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Songs, albums, artists") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        shape = RoundedCornerShape(28.dp),
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { searching = false; query = "" }) { Icon(Icons.Rounded.Close, "Close search") }
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Tunewell", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { searching = true }) { Icon(Icons.Rounded.Search, "Search") }
                }
            }
        }

        when {
            library.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            library.songs.isEmpty() -> EmptyLibrary()
            searching && query.isNotBlank() -> SearchResults(library, query.trim(), currentId, actions, bottomPadding, onOpenAlbum, onOpenArtist)
            else -> {
                SecondaryTabRow(selectedTabIndex = pager.currentPage, containerColor = Color.Transparent) {
                    tabs.forEachIndexed { i, t ->
                        Tab(
                            selected = pager.currentPage == i,
                            onClick = { scope.launch { pager.animateScrollToPage(i) } },
                            text = { Text(t, style = MaterialTheme.typography.labelLarge) },
                        )
                    }
                }
                HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
                    when (page) {
                        0 -> SongsTab(library.songs, currentId, actions, bottomPadding, showBatteryTip, onBatteryTip, onDismissBatteryTip)
                        1 -> AlbumsGrid(library.albums, bottomPadding, onOpenAlbum)
                        else -> ArtistsList(library.artists, bottomPadding, onOpenArtist)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary() {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text("No music found", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Copy songs into your phone's Music or Download folder and they'll show up here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private enum class SongSort(val label: String) { Title("A–Z"), Recent("Recently added"), Artist("Artist") }

@Composable
private fun SongsTab(
    songs: List<Song>,
    currentId: String?,
    actions: SongActions,
    bottomPadding: PaddingValues,
    showBatteryTip: Boolean,
    onBatteryTip: () -> Unit,
    onDismissBatteryTip: () -> Unit,
) {
    var sort by rememberSaveable { mutableStateOf(SongSort.Title) }
    var sortMenu by remember { mutableStateOf(false) }
    val sorted = remember(songs, sort) {
        when (sort) {
            SongSort.Title -> songs
            SongSort.Recent -> songs.sortedByDescending { it.dateAdded }
            SongSort.Artist -> songs.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.track }))
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        if (showBatteryTip) item(key = "tip") { BatteryTip(onBatteryTip, onDismissBatteryTip) }
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { actions.shuffle(sorted) }) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Shuffle")
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = { actions.play(sorted, 0) }) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Play")
                }
                Spacer(Modifier.weight(1f))
                Box {
                    TextButton(onClick = { sortMenu = true }) {
                        Icon(Icons.Rounded.Sort, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(sort.label)
                    }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        SongSort.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, onClick = { sort = s; sortMenu = false }) }
                    }
                }
            }
            Text(
                "${songs.size} songs",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, bottom = 4.dp),
            )
        }
        itemsIndexed(sorted, key = { _, s -> s.id }) { i, s ->
            SongRow(s, s.id.toString() == currentId, onClick = { actions.play(sorted, i) }, actions = actions)
        }
    }
}

@Composable
private fun BatteryTip(onFix: () -> Unit, onDismiss: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Rounded.BatteryAlert, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Keep music playing with the screen off", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Some phones stop background apps to save battery. Let Tunewell run unrestricted so songs don't cut out.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Row {
                    TextButton(onClick = onFix) { Text("Allow") }
                    TextButton(onClick = onDismiss) { Text("Not now") }
                }
            }
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    isCurrent: Boolean,
    onClick: () -> Unit,
    actions: SongActions,
    showArt: Boolean = true,
    leadingNumber: Int? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArt) {
            Box(contentAlignment = Alignment.Center) {
                Artwork(song.albumId, song.uri, song.album, RoundedCornerShape(12.dp), Modifier.size(52.dp))
                if (isCurrent) {
                    Box(Modifier.size(52.dp).background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Equalizer, null, tint = Color.White)
                    }
                }
            }
        } else if (leadingNumber != null) {
            Text(
                if (isCurrent) "▶" else "$leadingNumber",
                style = MaterialTheme.typography.titleSmall,
                color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(32.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isCurrent) accent else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "${song.artist} · ${formatTime(song.durationMs)}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Play next") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null) },
                    onClick = { actions.playNext(song); menu = false },
                )
                DropdownMenuItem(
                    text = { Text("Add to queue") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = { actions.addToQueue(song); menu = false },
                )
            }
        }
    }
}

@Composable
private fun AlbumsGrid(albums: List<Album>, bottomPadding: PaddingValues, onOpen: (Album) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(156.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.id }) { a ->
            Column(Modifier.clip(RoundedCornerShape(20.dp)).clickable { onOpen(a) }.padding(4.dp)) {
                Artwork(a.id, a.songs.first().uri, a.title, RoundedCornerShape(20.dp), Modifier.fillMaxWidth().aspectRatio(1f))
                Spacer(Modifier.height(8.dp))
                Text(a.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                Text(
                    a.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ArtistsList(artists: List<Artist>, bottomPadding: PaddingValues, onOpen: (Artist) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        items(artists, key = { it.name }) { ar -> ArtistRow(ar) { onOpen(ar) } }
    }
}

@Composable
private fun ArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val first = artist.songs.first()
        Artwork(first.albumId, first.uri, artist.name, CircleShape, Modifier.size(56.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(artist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${artist.albumCount} album${if (artist.albumCount == 1) "" else "s"} · ${artist.songs.size} song${if (artist.songs.size == 1) "" else "s"}",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SearchResults(
    library: LibraryUi,
    q: String,
    currentId: String?,
    actions: SongActions,
    bottomPadding: PaddingValues,
    onOpenAlbum: (Album) -> Unit,
    onOpenArtist: (Artist) -> Unit,
) {
    val songs = remember(library, q) { library.songs.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) } }
    val albums = remember(library, q) { library.albums.filter { it.title.contains(q, true) }.take(6) }
    val artists = remember(library, q) { library.artists.filter { it.name.contains(q, true) }.take(4) }
    LazyVerticalGrid(GridCells.Fixed(1), Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        if (artists.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Artists") }
            items(artists, key = { "ar" + it.name }) { ArtistRow(it) { onOpenArtist(it) } }
        }
        if (albums.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Albums") }
            items(albums, key = { "al" + it.id }) { a ->
                Row(Modifier.fillMaxWidth().clickable { onOpenAlbum(a) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(a.id, a.songs.first().uri, a.title, RoundedCornerShape(12.dp), Modifier.size(52.dp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(a.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(a.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel(if (songs.isEmpty()) "No songs match “$q”" else "Songs") }
        items(songs.size, key = { "s" + songs[it].id }) { i ->
            SongRow(songs[i], songs[i].id.toString() == currentId, { actions.play(songs, i) }, actions)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
    )
}

/** Album or artist page: big art, name, play + shuffle, then the tracks. */
@Composable
fun CollectionScreen(
    title: String,
    subtitle: String,
    songs: List<Song>,
    artAlbumId: Long,
    circleArt: Boolean,
    numbered: Boolean,
    currentId: String?,
    actions: SongActions,
    bottomPadding: PaddingValues,
    onBack: () -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        item {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                IconButton(onClick = onBack, modifier = Modifier.padding(4.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Artwork(
                        artAlbumId, songs.first().uri, title,
                        if (circleArt) CircleShape else RoundedCornerShape(28.dp),
                        Modifier.fillMaxWidth(if (circleArt) 0.55f else 0.72f).aspectRatio(1f),
                        big = true,
                    )
                    Spacer(Modifier.height(20.dp))
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    val total = songs.sumOf { it.durationMs }
                    Text(
                        "$subtitle · ${songs.size} song${if (songs.size == 1) "" else "s"} · ${formatTime(total)}",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { actions.play(songs, 0) }, modifier = Modifier.width(140.dp)) {
                            Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play")
                        }
                        FilledTonalButton(onClick = { actions.shuffle(songs) }, modifier = Modifier.width(140.dp)) {
                            Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Shuffle")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        itemsIndexed(songs, key = { _, s -> s.id }) { i, s ->
            SongRow(
                s, s.id.toString() == currentId, { actions.play(songs, i) }, actions,
                showArt = !numbered, leadingNumber = if (numbered) (s.track % 1000).takeIf { it > 0 } ?: (i + 1) else null,
            )
        }
    }
}

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
