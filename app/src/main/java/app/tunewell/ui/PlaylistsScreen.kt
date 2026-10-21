package app.tunewell.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.tunewell.SmartList

@Composable
fun PlaylistsScreen(bottomPadding: PaddingValues) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val playlists by vm.playlists.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importM3u(it) } }
    val scheme = MaterialTheme.colorScheme

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = bottomPadding.calculateBottomPadding() + 72.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Playlists", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                    IconButton(onClick = { import.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "application/x-mpegurl", "text/plain", "*/*")) }) {
                        Icon(Icons.Rounded.Download, "Import M3U playlist")
                    }
                }
            }
            item { SmartTile("Favourites", "${favorites.size} songs", Icons.Rounded.Favorite, scheme.tertiary) { nav.push(Route.SmartPage(SmartList.Favorites)) } }
            item { SmartTile("Most played", "Your top 100", Icons.Rounded.TrendingUp, scheme.primary) { nav.push(Route.SmartPage(SmartList.MostPlayed)) } }
            item { SmartTile("Recently played", "History", Icons.Rounded.History, Color(0xFF1E88E5)) { nav.push(Route.SmartPage(SmartList.RecentlyPlayed)) } }
            item { SmartTile("Recently added", "Newest first", Icons.Rounded.NewReleases, Color(0xFF00A884)) { nav.push(Route.SmartPage(SmartList.RecentlyAdded)) } }
            item(span = { GridItemSpan(maxLineSpan) }) { SmartTileWide("Voice & recordings", "Voice notes, podcasts, audiobooks", Icons.Rounded.Mic, Color(0xFFFF8F00)) { nav.push(Route.SmartPage(SmartList.Voice)) } }

            item(span = { GridItemSpan(maxLineSpan) }) { SectionHeader("Your playlists", Modifier.padding(start = 0.dp)) }
            if (playlists.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(Icons.AutoMirrored.Rounded.QueueMusic, "No playlists yet", "Create one with the button below, or tap ⋮ on any song → Add to playlist. You can also import .m3u files.")
                }
            }
            items(playlists, key = { it.id }) { p ->
                AlbumCard(p.name, plural(p.songs.size, "song"), onClick = { nav.push(Route.PlaylistPage(p.id)) }) { m -> MosaicArt(p.songs, p.name, m, corner = LocalSettings.current.artCorner) }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { nav.newPlaylist = emptyList() },
            icon = { Icon(Icons.Rounded.Add, null) },
            text = { Text("New playlist") },
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomPadding.calculateBottomPadding() + 8.dp),
        )
    }
}

@Composable
private fun SmartTile(title: String, subtitle: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), color = color.copy(alpha = 0.14f), modifier = Modifier.glassIf(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Icon(icon, null, tint = color, modifier = Modifier.size(30.dp))
            Spacer(Modifier.size(18.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmartTileWide(title: String, subtitle: String, icon: ImageVector, color: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp), color = color.copy(alpha = 0.14f), modifier = Modifier.glassIf(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(16.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
