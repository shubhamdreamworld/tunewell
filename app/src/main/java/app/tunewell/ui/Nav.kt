package app.tunewell.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import app.tunewell.MainViewModel
import app.tunewell.PlaylistUi
import app.tunewell.SmartList
import app.tunewell.Song

enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Home("Home", Icons.Outlined.Home, Icons.Rounded.Home),
    Library("Library", Icons.Outlined.LibraryMusic, Icons.Rounded.LibraryMusic),
    Discover("Discover", Icons.Outlined.CloudDownload, Icons.Rounded.CloudDownload),
    Playlists("Playlists", Icons.AutoMirrored.Rounded.QueueMusic, Icons.AutoMirrored.Rounded.QueueMusic),
    Settings("Settings", Icons.Outlined.Settings, Icons.Rounded.Settings),
}

sealed interface Route {
    data class AlbumPage(val id: Long) : Route
    data class ArtistPage(val name: String) : Route
    data class FolderPage(val path: String) : Route
    data class PlaylistPage(val id: Long) : Route
    data class SmartPage(val kind: SmartList) : Route
    data object Search : Route
    data object Equalizer : Route
}

/** What a song's ⋮ sheet was opened for; playlist info enables "remove from playlist". */
data class SongSheet(val song: Song, val playlist: PlaylistUi? = null, val index: Int = -1)

/** Tiny navigator: a tab plus a back stack of pages, and the app-wide sheets/dialogs. */
class Nav {
    var tab by mutableStateOf(Tab.Home)
    val stack = mutableStateListOf<Route>()
    var playerOpen by mutableStateOf(false)
    var songSheet by mutableStateOf<SongSheet?>(null)
    var addToPlaylist by mutableStateOf<List<Song>?>(null)
    var editTags by mutableStateOf<Song?>(null)
    var details by mutableStateOf<Song?>(null)
    var newPlaylist by mutableStateOf<List<Song>?>(null)

    val top: Route? get() = stack.lastOrNull()

    fun push(r: Route) {
        playerOpen = false
        stack.add(r)
    }

    fun pop(): Boolean {
        if (stack.isEmpty()) return false
        stack.removeAt(stack.lastIndex)
        return true
    }

    fun select(t: Tab) {
        if (tab == t) stack.clear()
        tab = t
        stack.clear()
    }
}

val LocalNav = staticCompositionLocalOf<Nav> { error("No Nav") }
val LocalSettings = androidx.compose.runtime.compositionLocalOf { app.tunewell.SettingsState() }

/** Artwork corner chosen in Settings → Appearance (0 = square). */
@androidx.compose.runtime.Composable
fun artShape(scale: Float = 1f) = androidx.compose.foundation.shape.RoundedCornerShape(androidx.compose.ui.unit.Dp(LocalSettings.current.artCorner * scale))
val LocalVm = staticCompositionLocalOf<MainViewModel> { error("No ViewModel") }
