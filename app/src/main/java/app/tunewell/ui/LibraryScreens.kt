package app.tunewell.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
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
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.VisibilityOff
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
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tunewell.Album
import app.tunewell.Artist
import app.tunewell.Folder
import app.tunewell.PlaylistUi
import app.tunewell.Song
import kotlinx.coroutines.launch

@Composable
private fun TopTitle(title: String, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        actions()
    }
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(bottomPadding: PaddingValues) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val library by vm.library.collectAsState()
    val tabs = listOf("Songs", "Albums", "Artists", "Folders", "Voice")
    val pager = rememberPagerState { tabs.size }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        TopTitle("Library") {
            IconButton(onClick = { nav.push(Route.Search) }) { Icon(Icons.Rounded.Search, "Search") }
        }
        if (library.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return
        }
        PrimaryScrollableTabRow(selectedTabIndex = pager.currentPage, containerColor = Color.Transparent, edgePadding = 12.dp) {
            tabs.forEachIndexed { i, t ->
                Tab(selected = pager.currentPage == i, onClick = { scope.launch { pager.animateScrollToPage(i) } }, text = { Text(t, style = MaterialTheme.typography.labelLarge) })
            }
        }
        val refreshing by vm.refreshing.collectAsState()
        // Pull down to re-read the phone's music (new or deleted files).
        androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::rescan, modifier = Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            when (page) {
                0 -> SongsTab(library.music, bottomPadding, showTip = true)
                1 -> AlbumsTab(library.albums, bottomPadding)
                2 -> ArtistsTab(library.artists, bottomPadding)
                3 -> FoldersTab(library.folders, bottomPadding)
                else -> SongsTab(library.voice.sortedByDescending { it.dateAdded }, bottomPadding, showTip = false, voice = true)
            }
        }
        }
    }
}

private enum class SongSort(val label: String) { Title("A–Z"), Recent("Recently added"), Artist("Artist"), Album("Album"), Length("Longest") }

@Composable
private fun SongsTab(songs: List<Song>, bottomPadding: PaddingValues, showTip: Boolean, voice: Boolean = false) {
    val vm = LocalVm.current
    val settings = LocalSettings.current
    val context = LocalContext.current
    var sort by rememberSaveable(voice) { mutableStateOf(if (voice) SongSort.Recent else SongSort.Title) }
    var sortMenu by remember { mutableStateOf(false) }
    val sorted = remember(songs, sort) {
        when (sort) {
            SongSort.Title -> songs.sortedWith(app.tunewell.Names.comparator { it.title })
            SongSort.Recent -> songs.sortedByDescending { it.dateAdded }
            SongSort.Artist -> songs.sortedWith(app.tunewell.Names.comparator<Song> { it.artist }.thenBy { it.album.lowercase() }.thenBy { it.track })
            SongSort.Album -> songs.sortedWith(app.tunewell.Names.comparator<Song> { it.album }.thenBy { it.track })
            SongSort.Length -> songs.sortedByDescending { it.durationMs }
        }
    }
    val power = remember { context.getSystemService(android.os.PowerManager::class.java) }
    var tipVisible by remember { mutableStateOf(showTip && settings.showBatteryTip && !power.isIgnoringBatteryOptimizations(context.packageName)) }

    if (songs.isEmpty()) {
        EmptyState(
            if (voice) Icons.Rounded.Mic else Icons.AutoMirrored.Rounded.QueueMusic,
            if (voice) "No recordings" else "No songs",
            if (voice) "Voice notes, call and voice recordings, podcasts and audiobooks show up here." else "Songs on your phone will appear here.",
        )
        return
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = bottomPadding) {
        if (tipVisible) item(key = "tip") {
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
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Row {
                            TextButton(onClick = {
                                tipVisible = false
                                runCatching {
                                    context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
                                }
                            }) { Text("Allow") }
                            TextButton(onClick = { tipVisible = false; vm.updateSettings { it.copy(showBatteryTip = false) } }) { Text("Not now") }
                        }
                    }
                }
            }
        }
        if (!voice) item(key = "artists") { MissingArtistsCard(songs) }
        item(key = "header") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.play(sorted, shuffle = true) }) {
                    Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Shuffle")
                }
                Spacer(Modifier.width(8.dp))
                FilledTonalButton(onClick = { vm.play(sorted, 0) }) {
                    Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Play")
                }
                Spacer(Modifier.weight(1f))
                Box {
                    TextButton(onClick = { sortMenu = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(sort.label)
                    }
                    DropdownMenu(sortMenu, { sortMenu = false }) {
                        SongSort.entries.forEach { s -> DropdownMenuItem(text = { Text(s.label) }, onClick = { sort = s; sortMenu = false }) }
                    }
                }
            }
            Text(
                "${plural(songs.size, "song")} · ${formatTotal(songs.sumOf { it.durationMs })}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, bottom = 4.dp),
            )
        }
        itemsIndexed(sorted, key = { _, s -> s.id }) { i, s -> SongRow(s, sorted, i) }
    }
    FastScrollbar(listState, Modifier.align(Alignment.TopEnd).padding(top = 8.dp, bottom = bottomPadding.calculateBottomPadding()).fillMaxHeight())
    }
}

@Composable
private fun AlbumsTab(albums: List<Album>, bottomPadding: PaddingValues) {
    val nav = LocalNav.current
    val settings = LocalSettings.current
    if (!settings.albumGrid) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
            items(albums, key = { it.id }) { a ->
                Row(Modifier.fillMaxWidth().clickable { nav.push(Route.AlbumPage(a.id)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Artwork(a.id, a.songs.first().uri, a.title, artShape(0.5f), Modifier.size(60.dp))
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(a.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${a.artist} · ${plural(a.songs.size, "song")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(settings.gridColumns.coerceIn(2, 4)),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.id }) { a ->
            AlbumCard(a.title, a.artist, onClick = { nav.push(Route.AlbumPage(a.id)) }) { m ->
                Artwork(a.id, a.songs.first().uri, a.title, artShape(), m)
            }
        }
    }
}

@Composable
private fun ArtistsTab(artists: List<Artist>, bottomPadding: PaddingValues) {
    val nav = LocalNav.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        items(artists, key = { it.name }) { ar -> ArtistRow(ar) { nav.push(Route.ArtistPage(ar.name)) } }
    }
}

@Composable
private fun ArtistRow(artist: Artist, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        val first = artist.songs.first()
        Artwork(first.artKey, first.uri, artist.name, CircleShape, Modifier.size(56.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(artist.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${plural(artist.albumCount, "album")} · ${plural(artist.songs.size, "song")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FoldersTab(folders: List<Folder>, bottomPadding: PaddingValues) {
    val nav = LocalNav.current
    val vm = LocalVm.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        items(folders, key = { it.path }) { f ->
            var menu by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clickable { nav.push(Route.FolderPage(f.path)) }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Rounded.Folder, MaterialTheme.colorScheme.primary, Modifier.size(52.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(f.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${plural(f.songs.size, "file")} · ${f.path.removePrefix("/storage/emulated/0")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Play") }, leadingIcon = { Icon(Icons.Rounded.PlayArrow, null) }, onClick = { vm.play(f.songs); menu = false })
                        DropdownMenuItem(text = { Text("Add to playlist") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) }, onClick = { nav.addToPlaylist = f.songs; menu = false })
                        DropdownMenuItem(text = { Text("Hide folder") }, leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) }, onClick = { vm.blockFolder(f.path); menu = false })
                    }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(bottomPadding: PaddingValues) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val library by vm.library.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val q = query.trim()
    val songs = remember(library, q) { if (q.isEmpty()) emptyList() else library.songs.filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) || it.folderName.contains(q, true) } }
    val albums = remember(library, q) { if (q.isEmpty()) emptyList() else library.albums.filter { it.title.contains(q, true) || it.artist.contains(q, true) }.take(10) }
    val artists = remember(library, q) { if (q.isEmpty()) emptyList() else library.artists.filter { it.name.contains(q, true) }.take(6) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            TextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("Songs, albums, artists, folders") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                shape = RoundedCornerShape(28.dp),
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
            if (q.isNotEmpty() && songs.isEmpty() && albums.isEmpty() && artists.isEmpty()) {
                item { EmptyState(Icons.Rounded.SearchOff, "Nothing found", "No songs, albums or artists match “$q”.") }
            }
            if (artists.isNotEmpty()) {
                item { SectionHeader("Artists") }
                items(artists, key = { "ar" + it.name }) { ArtistRow(it) { nav.push(Route.ArtistPage(it.name)) } }
            }
            if (albums.isNotEmpty()) {
                item { SectionHeader("Albums") }
                items(albums, key = { "al" + it.id }) { a ->
                    Row(Modifier.fillMaxWidth().clickable { nav.push(Route.AlbumPage(a.id)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Artwork(a.id, a.songs.first().uri, a.title, artShape(0.5f), Modifier.size(52.dp))
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(a.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(a.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (songs.isNotEmpty()) {
                item { SectionHeader("Songs") }
                itemsIndexed(songs, key = { _, s -> "s" + s.id }) { i, s -> SongRow(s, songs, i) }
            }
        }
    }
}

/** Album, artist, folder, playlist or smart-list page: big art, title, play/shuffle, then songs. */
@Composable
fun CollectionScreen(
    title: String,
    subtitle: String,
    songs: List<Song>,
    bottomPadding: PaddingValues,
    art: @Composable (Modifier) -> Unit,
    numbered: Boolean = false,
    playlist: PlaylistUi? = null,
    menu: (@Composable (close: () -> Unit) -> Unit)? = null,
) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        item {
            Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                    Spacer(Modifier.weight(1f))
                    if (songs.isNotEmpty()) IconButton(onClick = { nav.addToPlaylist = songs }) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add all to playlist") }
                    if (songs.isNotEmpty()) IconButton(onClick = { shareSongs(context, songs) }) { Icon(Icons.Rounded.Share, "Share all") }
                    if (menu != null) Box {
                        IconButton(onClick = { showMenu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                        DropdownMenu(showMenu, { showMenu = false }) { menu { showMenu = false } }
                    }
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    art(Modifier.fillMaxWidth(0.66f).aspectRatio(1f))
                    Spacer(Modifier.height(20.dp))
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        listOfNotNull(subtitle.ifEmpty { null }, plural(songs.size, "song"), formatTotal(songs.sumOf { it.durationMs })).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { vm.play(songs, 0) }, enabled = songs.isNotEmpty(), modifier = Modifier.width(140.dp)) {
                            Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Play")
                        }
                        FilledTonalButton(onClick = { vm.play(songs, shuffle = true) }, enabled = songs.isNotEmpty(), modifier = Modifier.width(140.dp)) {
                            Icon(Icons.Rounded.Shuffle, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Shuffle")
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
        if (songs.isEmpty()) {
            item { EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "Nothing here yet", if (playlist != null) "Use “Add to playlist” on any song to fill this playlist." else "No songs to show.") }
        }
        itemsIndexed(songs, key = { i, s -> "$i-${s.id}" }) { i, s ->
            SongRow(
                s, songs, i,
                leadingNumber = if (numbered) (s.track % 1000).takeIf { it > 0 } ?: (i + 1) else null,
                sheet = SongSheet(s, playlist, if (playlist != null) i else -1),
                trailing = if (playlist != null) {
                    { ReorderButtons(i > 0, i < songs.lastIndex, { vm.movePlaylistSong(playlist, i, i - 1) }, { vm.movePlaylistSong(playlist, i, i + 1) }) }
                } else null,
            )
        }
    }
}

@Composable
fun PlaylistMenuItems(playlist: PlaylistUi, close: () -> Unit) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri -> uri?.let { vm.exportM3u(playlist, it) } }
    DropdownMenuItem(text = { Text("Rename") }, leadingIcon = { Icon(Icons.Rounded.Edit, null) }, onClick = { rename = true })
    DropdownMenuItem(text = { Text("Export as M3U") }, leadingIcon = { Icon(Icons.Rounded.Upload, null) }, onClick = { export.launch("${playlist.name}.m3u8"); close() })
    DropdownMenuItem(text = { Text("Delete playlist") }, leadingIcon = { Icon(Icons.Rounded.Delete, null) }, onClick = { confirmDelete = true })
    if (rename) TextInputDialog("Rename playlist", "Name", playlist.name, "Save", { rename = false; close() }) { vm.renamePlaylist(playlist.id, it); rename = false; close() }
    if (confirmDelete) androidx.compose.material3.AlertDialog(
        onDismissRequest = { confirmDelete = false; close() },
        title = { Text("Delete “${playlist.name}”?") },
        text = { Text("The songs stay on your phone; only the playlist is removed.") },
        confirmButton = { TextButton(onClick = { vm.deletePlaylist(playlist.id); confirmDelete = false; close(); nav.pop() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false; close() }) { Text("Cancel") } },
    )
}

@Composable
fun FolderArt(modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Folder, null, Modifier.fillMaxSize(0.4f), tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}

/** Offers to look up names for songs whose files carry no artist tag. */
@Composable
fun MissingArtistsCard(songs: List<Song>) {
    val vm = LocalVm.current
    val fix by vm.tagFix.collectAsState()
    val missing = remember(songs) { songs.count { it.artist == "Unknown artist" } }
    var hidden by rememberSaveable { mutableStateOf(false) }
    if ((missing == 0 && !fix.running) || hidden) return
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                if (fix.running) "Finding artist names… ${fix.done}/${fix.total}" else if (missing == 1) "1 song has no artist name" else "$missing songs have no artist name",
                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(4.dp))
            if (fix.running) {
                androidx.compose.material3.LinearProgressIndicator(progress = { if (fix.total > 0) fix.done / fix.total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth())
                Text("${fix.found} found so far · about ${(fix.total - fix.done) * 2 / 60 + 1} min left", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                TextButton(onClick = vm::stopFindingArtists) { Text("Stop") }
            } else {
                Text(
                    "Their files only contain a title. Tunewell can look the names up in MusicBrainz, the free music database (needs internet; your files aren't changed).",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Row {
                    TextButton(onClick = vm::findMissingArtists) { Text("Find names") }
                    TextButton(onClick = { hidden = true }) { Text("Not now") }
                }
            }
        }
    }
}
