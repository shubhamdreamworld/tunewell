package app.tunewell

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tunewell.ui.CollectionScreen
import app.tunewell.ui.LibraryScreen
import app.tunewell.ui.MiniPlayer
import app.tunewell.ui.NowPlayingScreen
import app.tunewell.ui.PlayerActions
import app.tunewell.ui.SongActions
import app.tunewell.ui.TunewellTheme

/** Library sub-pages; kept tiny instead of pulling in Navigation. */
private sealed interface Page {
    data object Home : Page
    data class AlbumPage(val albumId: Long) : Page
    data class ArtistPage(val name: String) : Page
}

class MainActivity : ComponentActivity() {
    private val vm: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { TunewellTheme { App(vm) } }
    }
}

@Composable
private fun App(vm: PlayerViewModel) {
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
    LaunchedEffect(granted) { if (granted) vm.loadLibrary() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        if (!granted) PermissionScreen(askPermissions) else Player(vm)
    }
}

@Composable
private fun PermissionScreen(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Rounded.LibraryMusic, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(20.dp))
        Text("Your music, beautifully", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(
            "Tunewell plays the songs already on your phone. Allow access to your music to get started. Nothing leaves your device.",
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onAsk) { Text("Allow music access") }
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun Player(vm: PlayerViewModel) {
    val context = LocalContext.current
    val library by vm.library.collectAsStateWithLifecycle()
    val state by vm.player.collectAsStateWithLifecycle()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var page by remember { mutableStateOf<Page>(Page.Home) }

    val prefs = remember { context.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE) }
    val power = remember { context.getSystemService(PowerManager::class.java) }
    var batteryTip by remember {
        mutableStateOf(!prefs.getBoolean("battery_tip_dismissed", false) && !power.isIgnoringBatteryOptimizations(context.packageName))
    }

    val songActions = remember {
        SongActions(
            play = { songs, i -> vm.play(songs, i) },
            shuffle = { songs -> vm.play(songs, shuffle = true) },
            playNext = vm::playNext,
            addToQueue = vm::addToQueue,
        )
    }
    val playerActions = remember {
        PlayerActions(
            togglePlay = vm::togglePlay, next = vm::next, previous = vm::previous, seekTo = vm::seekTo,
            toggleShuffle = vm::toggleShuffle, cycleRepeat = vm::cycleRepeat, skipTo = vm::skipToQueueItem,
            remove = vm::removeFromQueue, move = vm::moveInQueue, sleep = vm::setSleepTimer,
        )
    }
    val currentId = state.current?.mediaId
    val bottom = PaddingValues(bottom = if (state.current != null) 104.dp else 24.dp)

    BackHandler(enabled = expanded) { expanded = false }
    BackHandler(enabled = !expanded && page != Page.Home) { page = Page.Home }

    Box(Modifier.fillMaxSize()) {
        AnimatedContent(page, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) }, label = "page") { p ->
            when (p) {
                Page.Home -> LibraryScreen(
                    library = library,
                    currentId = currentId,
                    actions = songActions,
                    bottomPadding = bottom,
                    showBatteryTip = batteryTip,
                    onBatteryTip = {
                        batteryTip = false
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")),
                            )
                        }
                    },
                    onDismissBatteryTip = {
                        batteryTip = false
                        prefs.edit { putBoolean("battery_tip_dismissed", true) }
                    },
                    onOpenAlbum = { page = Page.AlbumPage(it.id) },
                    onOpenArtist = { page = Page.ArtistPage(it.name) },
                )
                is Page.AlbumPage -> library.albums.firstOrNull { it.id == p.albumId }?.let { a ->
                    CollectionScreen(a.title, a.artist, a.songs, a.id, false, true, currentId, songActions, bottom) { page = Page.Home }
                }
                is Page.ArtistPage -> library.artists.firstOrNull { it.name == p.name }?.let { ar ->
                    CollectionScreen(
                        ar.name, "${ar.albumCount} album${if (ar.albumCount == 1) "" else "s"}", ar.songs,
                        ar.songs.first().albumId, true, false, currentId, songActions, bottom,
                    ) { page = Page.Home }
                }
            }
        }

        AnimatedVisibility(
            visible = state.current != null && !expanded,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
        ) {
            MiniPlayer(state, playerActions, onExpand = { expanded = true })
        }

        AnimatedVisibility(
            visible = expanded && state.current != null,
            enter = slideInVertically(tween(320)) { it },
            exit = slideOutVertically(tween(260)) { it },
        ) {
            NowPlayingScreen(state, playerActions, vm::sleepMinutesLeft, onCollapse = { expanded = false })
        }
    }
}
