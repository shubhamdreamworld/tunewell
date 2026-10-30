package app.tunewell.ui

import android.Manifest
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import app.tunewell.R
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import app.tunewell.DownloadEntity
import app.tunewell.online.DownloadProgress
import app.tunewell.online.Downloader
import app.tunewell.online.Genres
import app.tunewell.online.OnlineTrack
import app.tunewell.online.OnlineViewModel
import app.tunewell.online.SourceId
import app.tunewell.online.USER_AGENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private object NetImageCache {
    val cache = LruCache<String, Bitmap>(120)
}

/** Small network image loader for cover art from online sources. */
@Composable
fun NetImage(url: String?, seed: String, shape: Shape, modifier: Modifier) {
    val bmp by produceState<Bitmap?>(url?.let { NetImageCache.cache.get(it) }, url) {
        if (url == null || value != null) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.setRequestProperty("User-Agent", USER_AGENT)
                c.instanceFollowRedirects = true
                c.inputStream.use { s ->
                    val bytes = s.readBytes()
                    val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }
            }.getOrNull()?.let { b ->
                val scaled = if (b.width > 300) Bitmap.createScaledBitmap(b, 300, 300 * b.height / b.width, true) else b
                NetImageCache.cache.put(url, scaled)
                scaled
            }
        }
    }
    val b = bmp
    if (b != null) {
        Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = modifier.clip(shape))
    } else {
        Artwork(-seed.hashCode().toLong() - 5000, null, seed, shape, modifier)
    }
}

@Composable
fun OnlineScreen(bottomPadding: PaddingValues) {
    val ovm: OnlineViewModel = viewModel()
    val vm = LocalVm.current
    val ui by ovm.ui.collectAsState()
    val downloads by ovm.downloads.collectAsState()
    val downloaded by ovm.downloadedKeys.collectAsState()
    val progress by ovm.progress.collectAsState()
    val context = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var pending by remember { mutableStateOf<List<OnlineTrack>?>(null) }
    var confirmMany by remember { mutableStateOf<List<OnlineTrack>?>(null) }

    LaunchedEffect(Unit) { ovm.messages.collect { vm.message(it) } }

    // Android 9 and older need storage permission to write into the shared Music folder.
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val p = pending
        pending = null
        if (ok && p != null) { if (p.size == 1) ovm.download(p[0]) else ovm.downloadAll(p) }
        else if (!ok) vm.message("Storage permission is needed to save songs to Music/Tunewell")
    }
    fun startDownload(tracks: List<OnlineTrack>) {
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pending = tracks
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        if (tracks.size == 1) ovm.download(tracks[0]) else ovm.downloadAll(tracks)
    }

    confirmMany?.let { many ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmMany = null },
            title = { Text("Download ${many.size} tracks?") },
            text = { Text("They will be saved to Music/${Downloader.FOLDER}. Large collections can take a while and use a lot of data.") },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { startDownload(many); confirmMany = null }) { Text("Download") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { confirmMany = null }) { Text("Cancel") } },
        )
    }

    val library by vm.library.collectAsState()
    val settings = LocalSettings.current
    // Already downloaded? Play the copy on the phone: instant, and no data used.
    fun localCopy(t: OnlineTrack): app.tunewell.Song? {
        val d = downloaded[t.key]?.takeIf { it.status == DownloadManager.STATUS_SUCCESSFUL } ?: return null
        val name = d.fileName.substringAfterLast('/')
        return library.songs.firstOrNull { it.path.endsWith("/$name") }
    }
    fun play(tracks: List<OnlineTrack>, index: Int) {
        val local = tracks.getOrNull(index)?.let(::localCopy)
        if (local != null && tracks.size == 1) vm.play(listOf(local)) else vm.playOnline(tracks, index)
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var pulled by remember { mutableStateOf(false) }
    val libRefreshing by vm.refreshing.collectAsState()
    if (pulled && !ui.loading && ui.pendingSources == 0 && !libRefreshing) pulled = false
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = pulled,
        onRefresh = {
            pulled = true
            if (tab == 0) ovm.search() else vm.rescan()
        },
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = bottomPadding) {
        item {
            Column(Modifier.statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
                Text("Discover", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Free, legal music to stream or download · saved to Music/${Downloader.FOLDER}",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf("Find music", "Downloads (${downloads.size})").forEachIndexed { i, l ->
                        SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, 2), label = { Text(l) })
                    }
                }
            }
        }

        if (tab == 0) {
            // Official apps go first for mainstream categories, or when a search found no free version.
            val mainstreamFirst = ui.genre?.label in setOf("Bollywood style", "Hollywood / English", "K-pop style") ||
                (ui.query.isNotBlank() && ui.results.isEmpty() && !ui.loading && ui.pendingSources == 0)
            item { SearchControls(ovm, ui.source, ui.query) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(Genres, key = { it.label }) { g ->
                        FilterChip(
                            selected = ui.genre == g,
                            onClick = { ovm.setGenre(g) },
                            label = { Text("${g.emoji} ${g.label}") },
                            shape = RoundedCornerShape(50),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (mainstreamFirst) item {
                OfficialAppsCard(ui.query.ifBlank {
                    when (ui.genre?.label) {
                        "Old Hindi 78 rpm" -> "old hindi songs"
                        "Hollywood / English" -> "english hits"
                        "K-pop style" -> "k-pop hits"
                        else -> "bollywood hits"
                    }
                })
            }
            if (ui.results.isNotEmpty() && (ui.pendingSources > 0 || ui.errors.isNotEmpty())) item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
                    if (ui.pendingSources > 0) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("Still asking ${ui.pendingSources} more source${if (ui.pendingSources == 1) "" else "s"}…", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    ui.errors.forEach { Text("⚠ $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                }
            }
            if (ui.loading) {
                item { Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
            } else if (ui.results.isEmpty() && ui.searched) {
                item {
                    EmptyState(
                        if (ui.errors.isNotEmpty()) Icons.Rounded.CloudOff else Icons.Rounded.Search,
                        if (ui.errors.isNotEmpty()) "Can't reach the music sources" else "No free music found",
                        when {
                            ui.errors.isNotEmpty() -> "Check your internet connection, then pull down to try again.\n${ui.errors.joinToString("\n")}"
                            ui.query.isNotBlank() -> "No free, legal version of “${ui.query.trim()}” was found. For film and chart songs, use one of the official apps above."
                            else -> "Try another word or category."
                        },
                    )
                }
            }
            ui.results.forEach { t ->
                item(key = t.key) {
                    OnlineRow(
                        t, downloaded[t.key], downloaded[t.key]?.let { progress[it.downloadId] },
                        expanded = ui.expanded.containsKey(t.key),
                        onPlay = { play(listOf(t), 0) },
                        onDownload = { startDownload(listOf(t)) },
                        onExpand = { ovm.toggleExpand(t) },
                    )
                }
                if (ui.expanded.containsKey(t.key)) {
                    val tracks = ui.expanded[t.key]
                    if (tracks == null) item(key = t.key + "#loading") {
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 12.dp))
                    } else {
                        item(key = t.key + "#all") {
                            Row(Modifier.fillMaxWidth().padding(start = 72.dp, end = 16.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onClick = { vm.playOnline(tracks, 0) }, enabled = tracks.isNotEmpty()) { Text("Play all") }
                                OutlinedButton(onClick = { if (tracks.size > 20) confirmMany = tracks else startDownload(tracks) }, enabled = tracks.isNotEmpty()) { Text("Download all (${tracks.size})") }
                            }
                        }
                        tracks.forEachIndexed { i, tr ->
                            item(key = tr.key) {
                                OnlineRow(
                                    tr, downloaded[tr.key], downloaded[tr.key]?.let { progress[it.downloadId] }, expanded = false, indent = true,
                                    onPlay = { val l = localCopy(tr); if (l != null) vm.play(listOf(l)) else vm.playOnline(tracks, i) }, onDownload = { startDownload(listOf(tr)) }, onExpand = {},
                                )
                            }
                        }
                    }
                }
            }
            if (ui.results.isNotEmpty()) item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    when {
                        ui.loadingMore -> CircularProgressIndicator(Modifier.size(28.dp))
                        ui.endReached -> Text("That's everything for this search", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> {
                            LaunchedEffect(ui.results.size) { ovm.loadMore() }
                            CircularProgressIndicator(Modifier.size(28.dp))
                        }
                    }
                }
            }
            if (!mainstreamFirst) item { OfficialAppsCard(ui.query.ifBlank { "bollywood hits" }) }
            item { LegalNote() }
        } else {
            if (downloads.isEmpty()) item {
                EmptyState(Icons.Rounded.Download, "No downloads yet", "Songs you download are saved to Music/${Downloader.FOLDER} on your phone and stay there even if you uninstall Tunewell.")
            }
            if (downloads.isNotEmpty()) item {
                val active = downloads.count { it.status != DownloadManager.STATUS_SUCCESSFUL && it.status != DownloadManager.STATUS_FAILED }
                val speed = progress.values.filter { it.running }.sumOf { it.speedBps }
                Text(
                    buildString {
                        append("${downloads.size} songs")
                        if (active > 0) append(" · $active downloading · ${app.tunewell.online.DownloadWorker.formatSpeed(speed)}")
                    },
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(downloads, key = { it.downloadId }) { d ->
                DownloadRow(
                    d, progress[d.downloadId], waitingForWifi = settings.downloadWifiOnly,
                    onCancel = { ovm.cancel(d.downloadId) }, onRetry = { ovm.retry(d) },
                )
            }
            if (downloads.isNotEmpty()) item {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Saved in ${Downloader.folderPath.removePrefix("/storage/emulated/0/")}. Finished songs also appear in Library → Folders.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
    FastScrollbar(listState, Modifier.align(Alignment.TopEnd).padding(top = 120.dp, bottom = bottomPadding.calculateBottomPadding()).fillMaxHeight())
    }
}

@Composable
private fun SearchControls(ovm: OnlineViewModel, source: SourceId?, query: String) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Source picker ("download from which site").
        Box {
            Surface(onClick = { menu = true }, shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Language, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.online_source), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(source?.title ?: stringResource(R.string.online_all_sources), style = MaterialTheme.typography.titleSmall)
                    }
                    Icon(Icons.Rounded.ArrowDropDown, null)
                }
            }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(
                    text = { Column { Text(stringResource(R.string.online_all_sources), fontWeight = FontWeight.SemiBold); Text(stringResource(R.string.online_all_sources_body), style = MaterialTheme.typography.bodySmall) } },
                    onClick = { ovm.setSource(null); menu = false },
                    trailingIcon = { if (source == null) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.cd_selected), tint = MaterialTheme.colorScheme.primary) },
                )
                SourceId.entries.forEach { s ->
                    DropdownMenuItem(
                        text = { Column { Text(s.title, fontWeight = FontWeight.SemiBold); Text(s.blurb, style = MaterialTheme.typography.bodySmall) } },
                        onClick = { ovm.setSource(s); menu = false },
                        trailingIcon = { if (source == s) Icon(Icons.Rounded.CheckCircle, stringResource(R.string.cd_selected), tint = MaterialTheme.colorScheme.primary) },
                    )
                }
            }
        }
        TextField(
            value = query,
            onValueChange = ovm::setQuery,
            placeholder = { Text(stringResource(R.string.online_search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { ovm.setQuery(""); ovm.search() }) { Icon(Icons.Rounded.Close, stringResource(R.string.cd_clear)) } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { ovm.search() }),
            shape = RoundedCornerShape(28.dp),
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun OnlineRow(
    t: OnlineTrack,
    done: DownloadEntity?,
    prog: DownloadProgress?,
    expanded: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onExpand: () -> Unit,
    indent: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clickable { if (t.isCollection) onExpand() else onPlay() }
            .padding(start = if (indent) 56.dp else 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetImage(t.artworkUrl, t.title + t.artist, RoundedCornerShape(if (indent) 10.dp else 14.dp), Modifier.size(if (indent) 40.dp else 56.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(t.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(t.artist, t.durationMs.takeIf { it > 0 }?.let { formatTime(it) }).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!indent) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 3.dp)) {
                Badge(t.source.title, scheme.primary)
                Badge(t.license, scheme.tertiary)
            }
        }
        if (t.isCollection) {
            IconButton(onClick = onExpand) { Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "Hide tracks" else "Show tracks") }
        } else {
            IconButton(onClick = onPlay) { Icon(Icons.Rounded.PlayArrow, "Play") }
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                when {
                    prog != null && prog.running -> {
                        CircularProgressIndicator(progress = { prog.fraction }, modifier = Modifier.size(26.dp), strokeWidth = 3.dp)
                    }
                    done != null && done.status == DownloadManager.STATUS_SUCCESSFUL ->
                        Icon(Icons.Rounded.DownloadDone, "Downloaded", tint = scheme.primary)
                    done != null && done.status != DownloadManager.STATUS_FAILED ->
                        Icon(Icons.Rounded.Schedule, "Queued", tint = scheme.onSurfaceVariant)
                    else -> IconButton(onClick = onDownload) { Icon(Icons.Rounded.Download, "Download") }
                }
            }
        }
    }
}

@Composable
private fun Badge(text: String, color: Color) {
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = 0.14f)).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun DownloadRow(d: DownloadEntity, prog: DownloadProgress?, waitingForWifi: Boolean, onCancel: () -> Unit, onRetry: () -> Unit) {
    val context = LocalContext.current
    val vm = LocalVm.current
    val library by vm.library.collectAsState()
    val scheme = MaterialTheme.colorScheme
    val local = remember(library, d) { library.songs.firstOrNull { it.path.endsWith(d.fileName.substringAfterLast('/')) && it.path.contains(Downloader.FOLDER) } }
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = local != null) { local?.let { vm.play(listOf(it)) } }
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val status = prog?.status ?: d.status
        val (icon, iconLabel) = when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> Icons.Rounded.DownloadDone to R.string.cd_downloaded
            DownloadManager.STATUS_FAILED -> Icons.Rounded.ErrorOutline to R.string.cd_download_failed
            else -> Icons.Rounded.Download to R.string.cd_downloading
        }
        Box(Modifier.size(44.dp).clip(CircleShape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, stringResource(iconLabel), tint = if (status == DownloadManager.STATUS_FAILED) scheme.error else scheme.onPrimaryContainer)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(d.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${d.artist} · ${d.source}", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Verified, null, Modifier.size(12.dp), tint = scheme.tertiary)
                Spacer(Modifier.width(4.dp))
                Text(d.license, style = MaterialTheme.typography.labelSmall, color = scheme.tertiary)
            }
            when {
                status == DownloadManager.STATUS_RUNNING && prog != null -> {
                    LinearProgressIndicator(progress = { prog.fraction }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, end = 8.dp))
                    Text(
                        "${app.tunewell.online.DownloadWorker.formatSpeed(prog.speedBps)} · " +
                            (if (prog.total > 0) "%.1f / %.1f MB".format(prog.done / 1_048_576f, prog.total / 1_048_576f) else "%.1f MB".format(prog.done / 1_048_576f)),
                        style = MaterialTheme.typography.labelSmall, color = scheme.primary,
                    )
                }
                status == DownloadManager.STATUS_PENDING ->
                    Text(if (waitingForWifi) "Waiting for Wi-Fi…" else "Waiting to start…", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                status == DownloadManager.STATUS_PAUSED ->
                    Text("Connection dropped — will resume automatically", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                status == DownloadManager.STATUS_FAILED ->
                    Text("Failed — tap Retry", style = MaterialTheme.typography.labelSmall, color = scheme.error)
            }
        }
        if (status == DownloadManager.STATUS_FAILED && d.url != null) {
            IconButton(onClick = onRetry) { Icon(Icons.Rounded.Refresh, "Retry") }
        }
        if (status == DownloadManager.STATUS_SUCCESSFUL && local != null) {
            IconButton(onClick = { shareSongs(context, listOf(local)) }) { Icon(Icons.Rounded.Share, "Share") }
        }
        if (d.pageUrl != null) IconButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(d.pageUrl))) } }) {
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, "Open source page")
        }
        if (status != DownloadManager.STATUS_SUCCESSFUL) IconButton(onClick = onCancel) { Icon(Icons.Rounded.Close, "Cancel") }
    }
    HorizontalDivider(Modifier.padding(start = 74.dp), color = scheme.outlineVariant.copy(alpha = 0.3f))
}

/**
 * Mainstream hits (Bollywood, Hollywood, K-pop...) are only licensed to official services, so
 * we hand the search to them: they stream legally and most let you save songs offline.
 * "Buy & keep" stores sell DRM-free files that land in Music and play in Tunewell.
 */
private val officialApps = listOf(
    "JioSaavn" to "https://www.jiosaavn.com/search/%s",
    "Spotify" to "https://open.spotify.com/search/%s",
    "YouTube Music" to "https://music.youtube.com/search?q=%s",
    "Apple Music" to "https://music.apple.com/in/search?term=%s",
    "Gaana" to "https://gaana.com/search/%s",
    "Amazon Music" to "https://music.amazon.in/search/%s",
    "YouTube" to "https://www.youtube.com/results?search_query=%s",
)
private val buyStores = listOf(
    "Bandcamp" to "https://bandcamp.com/search?q=%s&item_type=t",
    "iTunes" to "https://music.apple.com/in/search?term=%s",
    "7digital" to "https://www.7digital.com/search?q=%s",
)

@Composable
fun OfficialAppsCard(query: String) {
    val context = LocalContext.current
    val q = query.trim().ifEmpty { "bollywood hits" }
    fun open(template: String) {
        val url = template.format(Uri.encode(q))
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(vertical = 14.dp)) {
            Text("Bollywood, Hollywood, K-pop & latest hits", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp))
            Text(
                "These songs are licensed only to official services. Open “$q” in one of them to stream or save offline legally:",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(officialApps, key = { it.first }) { (name, url) ->
                    androidx.compose.material3.AssistChip(onClick = { open(url) }, label = { Text(name) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp)) })
                }
            }
            Text(
                "Buy & keep (DRM-free files that play in Tunewell):",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
            )
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(buyStores, key = { it.first }) { (name, url) ->
                    androidx.compose.material3.AssistChip(onClick = { open(url) }, label = { Text(name) }, leadingIcon = { Icon(Icons.Rounded.Download, null, Modifier.size(16.dp)) })
                }
            }
        }
    }
}

@Composable
private fun LegalNote() {
    Surface(
        shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Row(Modifier.padding(16.dp)) {
            Icon(Icons.Rounded.Verified, null, tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.online_legal_note),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
