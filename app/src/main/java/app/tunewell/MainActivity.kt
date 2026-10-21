package app.tunewell

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunewell.ui.CollectionScreen
import app.tunewell.ui.EqualizerScreen
import app.tunewell.ui.FolderArt
import app.tunewell.ui.GlobalSheets
import app.tunewell.ui.HomeScreen
import app.tunewell.ui.LibraryScreen
import app.tunewell.ui.LocalNav
import app.tunewell.ui.LocalSettings
import app.tunewell.ui.LocalVm
import app.tunewell.ui.MiniPlayer
import app.tunewell.ui.MosaicArt
import app.tunewell.ui.Nav
import app.tunewell.ui.NowPlayingScreen
import app.tunewell.ui.PlaylistMenuItems
import app.tunewell.ui.PlaylistsScreen
import app.tunewell.ui.Route
import app.tunewell.ui.SearchScreen
import app.tunewell.ui.SettingsScreen
import app.tunewell.ui.Tab
import app.tunewell.ui.TunewellTheme
import app.tunewell.ui.Artwork
import app.tunewell.ui.artShape
import app.tunewell.ui.GlassBackdrop
import app.tunewell.ui.GlassTabBar
import app.tunewell.ui.LocalHaze
import app.tunewell.ui.OnlineScreen
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import app.tunewell.ui.plural
import androidx.compose.foundation.shape.CircleShape

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            val settings by vm.settings.collectAsState()
            TunewellTheme(settings) {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalVm provides vm,
                    LocalSettings provides settings,
                    LocalDensity provides Density(density.density, density.fontScale * settings.textScale),
                ) { App() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            else -> null
        }
        uri?.let { vm.playUri(it) }
    }
}

@Composable
private fun App() {
    val vm = LocalVm.current
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, audioPermission()) == PackageManager.PERMISSION_GRANTED)
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        granted = result[audioPermission()] == true
    }
    val askPermissions = {
        val perms = buildList {
            add(audioPermission())
            if (Build.VERSION.SDK_INT >= 33) add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }
    LaunchedEffect(Unit) { if (!granted) askPermissions() }
    LaunchedEffect(granted) { if (granted) vm.startLibrary() }

    // Opaque until the library (and, in Liquid Glass mode, its backdrop) is on screen.
    Surface(Modifier.fillMaxSize(), color = if (granted) MaterialTheme.colorScheme.surface else app.tunewell.ui.LocalBaseSurface.current) {
        if (!granted) PermissionScreen(askPermissions) else Main()
    }
}

@Composable
private fun PermissionScreen(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppLogo(Modifier.size(96.dp))
        Spacer(Modifier.height(20.dp))
        Text("Your music, beautifully", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Tunewell plays the songs, voice notes and recordings already on your phone. Allow access to your audio to get started. Nothing leaves your device.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAsk) { Text("Allow music access") }
    }
}

@Composable
private fun Main() {
    val vm = LocalVm.current
    val settings = LocalSettings.current
    val nav = remember { Nav().apply { tab = Tab.entries.firstOrNull { it.name == settings.startTab } ?: Tab.Home } }
    val state by vm.player.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(it) } }

    BackHandler(enabled = nav.playerOpen) { nav.playerOpen = false }
    BackHandler(enabled = !nav.playerOpen && nav.stack.isNotEmpty()) { nav.pop() }
    BackHandler(enabled = !nav.playerOpen && nav.stack.isEmpty() && nav.tab != Tab.Home) { nav.select(Tab.Home) }

    val hasPlayer = state.current != null
    // Room for the mini player (and the nav bar, which the Scaffold-less layout overlays).
    // Tab bar (~80 dp) + the phone's own navigation bar, which is taller with 3-button navigation.
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottom = PaddingValues(bottom = (if (hasPlayer) 84.dp else 0.dp) + 88.dp + navInset)
    val hazeState = remember { HazeState() }
    val glass = settings.liquidGlass

    CompositionLocalProvider(LocalNav provides nav, LocalHaze provides if (glass) hazeState else null) {
        Box(Modifier.fillMaxSize()) {
            if (glass) GlassBackdrop()
            AnimatedContent(
                targetState = nav.top ?: nav.tab,
                transitionSpec = { (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 12 }) togetherWith fadeOut(tween(140)) },
                label = "page",
                modifier = if (glass) Modifier.hazeSource(hazeState) else Modifier,
            ) { page ->
                when (page) {
                    Tab.Home -> HomeScreen(bottom)
                    Tab.Library -> LibraryScreen(bottom)
                    Tab.Discover -> OnlineScreen(bottom)
                    Tab.Playlists -> PlaylistsScreen(bottom)
                    Tab.Settings -> SettingsScreen(bottom)
                    is Route.Search -> SearchScreen(bottom)
                    is Route.Equalizer -> EqualizerScreen(bottom)
                    is Route.AlbumPage -> library.albums.firstOrNull { it.id == page.id }?.let { a ->
                        CollectionScreen(a.title, a.artist, a.songs, bottom, art = { m -> Artwork(a.songs.first().artKey, a.songs.first().uri, a.title, artShape(1.2f), m, big = true) }, numbered = true)
                    }
                    is Route.ArtistPage -> library.artists.firstOrNull { it.name == page.name }?.let { ar ->
                        CollectionScreen(ar.name, plural(ar.albumCount, "album"), ar.songs, bottom, art = { m ->
                            Artwork(ar.songs.first().artKey, ar.songs.first().uri, ar.name, CircleShape, m, big = true)
                        })
                    }
                    is Route.FolderPage -> library.folders.firstOrNull { it.path == page.path }?.let { f ->
                        CollectionScreen(f.name, f.path.removePrefix("/storage/emulated/0"), f.songs, bottom, art = { m -> FolderArt(m) })
                    }
                    is Route.PlaylistPage -> playlists.firstOrNull { it.id == page.id }?.let { p ->
                        CollectionScreen(p.name, "Playlist", p.songs, bottom, art = { m -> MosaicArt(p.songs, p.name, m, corner = settings.artCorner + 4) }, playlist = p, menu = { close -> PlaylistMenuItems(p, close) })
                    }
                    is Route.SmartPage -> {
                        val songs = remember(page.kind, library, vm.plays.collectAsState().value, vm.favorites.collectAsState().value) { vm.smartList(page.kind) }
                        CollectionScreen(page.kind.title, "Auto playlist", songs, bottom, art = { m -> MosaicArt(songs, page.kind.title, m, corner = settings.artCorner + 4) })
                    }
                    else -> Unit
                }
            }

            Column(Modifier.align(Alignment.BottomCenter)) {
                AnimatedVisibility(
                    visible = hasPlayer && !nav.playerOpen,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    MiniPlayer(state, onExpand = { nav.playerOpen = true })
                }
                if (glass) GlassTabBar(nav) else NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Tab.entries.forEach { t ->
                        val selected = nav.tab == t && nav.stack.isEmpty()
                        NavigationBarItem(
                            selected = nav.tab == t,
                            onClick = { nav.select(t) },
                            icon = { Icon(if (selected) t.selectedIcon else t.icon, null) },
                            label = { Text(t.label, maxLines = 1) },
                        )
                    }
                }
            }

            SnackbarHost(
                snackbar,
                Modifier.align(Alignment.BottomCenter).padding(bottom = (if (hasPlayer) 168.dp else 88.dp) + navInset),
            ) { Snackbar(it, shape = RoundedCornerShape(16.dp)) }

            AnimatedVisibility(
                visible = nav.playerOpen && hasPlayer,
                enter = slideInVertically(tween(320)) { it } + scaleIn(initialScale = 0.96f),
                exit = slideOutVertically(tween(260)) { it },
            ) {
                NowPlayingScreen(state, onCollapse = { nav.playerOpen = false })
            }

            GlobalSheets()
        }
    }
}

/** The launcher icon (drop + sound wave on a sunset gradient), drawn in-app. */
@Composable
fun AppLogo(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(28)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_bg), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ic_launcher_fg), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
    }
}
