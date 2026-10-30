package app.tunewell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tunewell.R
import app.tunewell.SmartList
import app.tunewell.Song
import java.util.Calendar

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(bottomPadding: PaddingValues) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val settings = LocalSettings.current
    val library by vm.library.collectAsState()
    val plays by vm.plays.collectAsState()
    val favorites by vm.favorites.collectAsState()
    val recentAll = remember(plays, library) { vm.smartList(SmartList.RecentlyPlayed) }
    val mostAll = remember(plays, library) { vm.smartList(SmartList.MostPlayed) }
    val addedAll = remember(library) { vm.smartList(SmartList.RecentlyAdded) }
    val recent = recentAll.take(15)
    val most = mostAll.take(15)
    val added = addedAll.take(15)
    val albumsForYou = remember(library) { library.albums.shuffled().take(10) }
    val scheme = MaterialTheme.colorScheme
    val refreshing by vm.refreshing.collectAsState()

    // Pull down to pick up songs added since the app opened.
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing = refreshing, onRefresh = vm::rescan, modifier = Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        item {
            Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 16.dp)) {
                val hour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
                Text(
                    when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; in 17..21 -> "Good evening"; else -> "Late-night listening" },
                    style = MaterialTheme.typography.headlineMedium,
                )
                Text(
                    "${plural(library.music.size, "song")} · ${plural(library.albums.size, "album")}",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(16.dp))
                Surface(
                    onClick = { nav.push(Route.Search) },
                    shape = RoundedCornerShape(28.dp),
                    color = scheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search, null, tint = scheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(R.string.search_hint), color = scheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            // Hero: one tap to start listening.
            Box(
                Modifier.padding(horizontal = 16.dp, vertical = 16.dp).fillMaxWidth().height(132.dp)
                    .clip(RoundedCornerShape(28.dp))
                    .background(Brush.linearGradient(listOf(scheme.primary, scheme.tertiary)))
                    .clickable { vm.play(library.music, shuffle = true) }
                    .padding(22.dp),
            ) {
                Column(Modifier.align(Alignment.CenterStart)) {
                    Text("Shuffle everything", style = MaterialTheme.typography.titleLarge, color = scheme.onPrimary)
                    Text("${plural(library.music.size, "song")}, mixed for you", style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimary.copy(alpha = 0.85f))
                }
                Box(Modifier.align(Alignment.CenterEnd).size(60.dp).clip(RoundedCornerShape(20.dp)).background(scheme.onPrimary), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Shuffle, "Shuffle all", tint = scheme.primary, modifier = Modifier.size(30.dp))
                }
            }
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile("Favourites", "${favorites.size}", Icons.Rounded.Favorite, scheme.tertiary, Modifier.weight(1f)) { nav.push(Route.SmartPage(SmartList.Favorites)) }
                    QuickTile("Most played", "${mostAll.size}", Icons.Rounded.TrendingUp, scheme.primary, Modifier.weight(1f)) { nav.push(Route.SmartPage(SmartList.MostPlayed)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile("Recently added", "${addedAll.size}", Icons.Rounded.NewReleases, Color(0xFF00A884), Modifier.weight(1f)) { nav.push(Route.SmartPage(SmartList.RecentlyAdded)) }
                    QuickTile("Voice & recordings", "${library.voice.size}", Icons.Rounded.Mic, Color(0xFFFF8F00), Modifier.weight(1f)) { nav.push(Route.SmartPage(SmartList.Voice)) }
                }
            }
        }

        if (settings.showHomeCarousels) {
            if (recent.isNotEmpty()) {
                item { SectionHeader("Jump back in", action = "See all") { nav.push(Route.SmartPage(SmartList.RecentlyPlayed)) } }
                item { SongCarousel(recent) }
            }
            if (added.isNotEmpty()) {
                item { SectionHeader("Recently added", action = "See all") { nav.push(Route.SmartPage(SmartList.RecentlyAdded)) } }
                item { SongCarousel(added) }
            }
            if (most.isNotEmpty()) {
                item { SectionHeader("Your top songs", action = "See all") { nav.push(Route.SmartPage(SmartList.MostPlayed)) } }
                item { SongCarousel(most) }
            }
            if (albumsForYou.size > 1) {
                item { SectionHeader("Albums to revisit", action = "All albums") { nav.select(Tab.Library) } }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(albumsForYou, key = { it.id }) { a ->
                            AlbumCard(a.title, a.artist, Modifier.width(156.dp), onClick = { nav.push(Route.AlbumPage(a.id)) }) { m ->
                                Artwork(a.id, a.songs.first().uri, a.title, artShape(), m)
                            }
                        }
                    }
                }
            }
        }
        if (library.songs.isEmpty() && !library.loading) {
            item {
                EmptyState(Icons.Rounded.LibraryMusic, "No music yet", "Copy songs into your phone's Music or Download folder and they'll appear here automatically.")
            }
        }
    }
    }
}

@Composable
private fun QuickTile(title: String, count: String, icon: androidx.compose.ui.graphics.vector.ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = modifier.height(64.dp)) {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, color, Modifier.size(40.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(count, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SongCarousel(songs: List<Song>) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items(songs.size, key = { songs[it].id }) { i ->
            val s = songs[i]
            Column(
                Modifier.width(136.dp).clip(RoundedCornerShape(18.dp))
                    .clickable { vm.play(songs, i) }
                    .padding(4.dp),
            ) {
                Box {
                    Artwork(s.artKey, s.uri, s.album, artShape(0.8f), Modifier.size(128.dp))
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp).size(34.dp).clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.PlayArrow, stringResource(R.string.cd_play), tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp)) }
                }
                Spacer(Modifier.height(6.dp))
                Text(s.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable { nav.songSheet = SongSheet(s) })
                Text(s.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

