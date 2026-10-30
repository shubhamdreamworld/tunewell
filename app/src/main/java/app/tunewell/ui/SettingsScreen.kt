package app.tunewell.ui

import android.content.Intent
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tunewell.Formats
import app.tunewell.R
import app.tunewell.SettingsState
import app.tunewell.ThemeMode
import app.tunewell.UiPresets
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(bottomPadding: PaddingValues) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val s = LocalSettings.current
    val context = LocalContext.current
    fun set(block: (SettingsState) -> SettingsState) = vm.updateSettings(block)
    val backup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { vm.exportBackup(it) } }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importBackup(it) } }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.statusBarsPadding().padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
        }

        // ---- Appearance ----
        item { Group("Look & feel") }
        item {
            Text("Style", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
            Text("Pick a ready-made look, then fine-tune anything below.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                UiPresets.names.forEach { name -> PresetCard(name, s.uiPreset == name) { set { UiPresets.apply(name, it) } } }
            }
        }
        item {
            ChoiceRow("Theme", ThemeMode.entries.map { it.name }, s.theme.name, labels = mapOf("Black" to "AMOLED")) { v -> set { it.copy(theme = ThemeMode.valueOf(v)) } }
        }
        if (Build.VERSION.SDK_INT >= 31) item {
            SwitchRow("Colours from wallpaper", "Material You. Turn off to pick your own accent.", s.dynamicColor) { v -> set { it.copy(dynamicColor = v) } }
        }
        if (!s.dynamicColor || Build.VERSION.SDK_INT < 31) item {
            Text("Accent colour", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AccentChoices.forEach { c ->
                    val selected = s.accent == c
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(Color(c))
                            .border(if (selected) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            .clickable { set { it.copy(accent = c) } },
                        contentAlignment = Alignment.Center,
                    ) { if (selected) Icon(Icons.Rounded.Check, stringResource(R.string.cd_selected), tint = Color.White) }
                }
            }
        }
        item { ChoiceRow("Now Playing style", listOf("Gradient", "Blur", "Vinyl"), s.playerStyle) { v -> set { it.copy(uiPreset = "Custom", playerStyle = v) } } }
        item {
            SliderRow("Artwork corners", if (s.artCorner == 0) "Square" else "${s.artCorner} dp", s.artCorner.toFloat(), 0f..32f, steps = 7) { v -> set { it.copy(uiPreset = "Custom", artCorner = v.roundToInt()) } }
        }
        item { ChoiceRow("Albums as", listOf("Grid", "List"), if (s.albumGrid) "Grid" else "List") { v -> set { it.copy(uiPreset = "Custom", albumGrid = v == "Grid") } } }
        if (s.albumGrid) item { ChoiceRow("Grid columns", listOf("2", "3", "4"), s.gridColumns.toString()) { v -> set { it.copy(uiPreset = "Custom", gridColumns = v.toInt()) } } }
        item { ChoiceRow("Mini player", listOf("Floating", "Docked"), s.miniStyle) { v -> set { it.copy(uiPreset = "Custom", miniStyle = v) } } }
        item { ChoiceRow("Open on", listOf("Home", "Library", "Playlists"), s.startTab) { v -> set { it.copy(startTab = v) } } }
        item { ChoiceRow("Text size", listOf("0.9", "1.0", "1.15", "1.3"), "%.2f".format(s.textScale).trimEnd('0').let { if (it.endsWith(".")) it + "0" else it }, labels = mapOf("0.9" to "Small", "1.0" to "Default", "1.15" to "Large", "1.3" to "Huge")) { v -> set { it.copy(textScale = v.toFloat()) } } }
        item { SwitchRow("Shape-morphing play button", "Round when paused, squarer while playing", s.morphingPlayButton) { v -> set { it.copy(uiPreset = "Custom", morphingPlayButton = v) } } }
        item { SwitchRow("Home carousels", "Jump back in, recently added, top songs", s.showHomeCarousels) { v -> set { it.copy(uiPreset = "Custom", showHomeCarousels = v) } } }

        // ---- Sound ----
        item { Group("Sound") }
        item { NavRow("Equalizer", if (s.eqEnabled) "On · ${s.eqPreset}" else "Off", Icons.Rounded.Tune) { nav.push(Route.Equalizer) } }
        item { SwitchRow("Volume levelling (ReplayGain)", "Uses ReplayGain tags so loud and quiet songs play at a similar volume", s.replayGain) { v -> set { it.copy(replayGain = v) } } }
        if (s.replayGain) item {
            SliderRow("Pre-amp", "%+.1f dB".format(s.replayGainPreampDb), s.replayGainPreampDb, -6f..6f, steps = 23) { v -> set { it.copy(replayGainPreampDb = (v * 2).roundToInt() / 2f) } }
        }
        item { SwitchRow("Skip silence", "Trims quiet gaps; handy for recordings and podcasts", s.skipSilence) { v -> set { it.copy(skipSilence = v) } } }

        // ---- Playback ----
        item { Group("Playback") }
        item { SwitchRow("Resume when headphones connect", "Only after they were unplugged mid-song, within 30 minutes", s.resumeOnHeadset) { v -> set { it.copy(resumeOnHeadset = v) } } }
        item { SwitchRow("Remember position in long files", "Podcasts, audiobooks and anything over 15 minutes", s.rememberLongPositions) { v -> set { it.copy(rememberLongPositions = v) } } }
        item {
            NavRow("Keep playing with the screen off", "Allow unrestricted battery use", null) {
                runCatching { context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))) }
            }
        }

        // ---- Library ----
        item { Group("Library") }
        item { SwitchRow("Show voice notes & recordings", "WhatsApp voice notes, call/voice recordings, podcasts, audiobooks", s.includeVoice) { v -> set { it.copy(includeVoice = v) } } }
        item {
            SliderRow("Hide files shorter than", if (s.minDurationSec == 0) "Show everything" else "${s.minDurationSec} s", s.minDurationSec.toFloat(), 0f..60f, steps = 11) { v -> set { it.copy(minDurationSec = v.roundToInt()) } }
        }
        item { NavRow("Refresh library", "Look for new or deleted files now", null) { vm.rescan() } }
        item { NavRow("Find missing artist names", "Look up songs without an artist in MusicBrainz (free, needs internet)", null) { vm.findMissingArtists() } }
        if (s.blockedFolders.isNotEmpty()) {
            item { Text("Hidden folders", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 20.dp, top = 12.dp)) }
            s.blockedFolders.sorted().forEach { path ->
                item(key = "blocked$path") {
                    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(path.removePrefix("/storage/emulated/0"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { vm.unblockFolder(path) }) { Icon(Icons.Rounded.Close, "Show again") }
                    }
                }
            }
        }

        // ---- Downloads ----
        item { Group("Downloads") }
        item { SwitchRow("Download over Wi-Fi only", "Downloads wait for Wi-Fi instead of using mobile data", s.downloadWifiOnly) { v -> set { it.copy(downloadWifiOnly = v) } } }
        item {
            Text(
                "Songs from Discover are saved to ${app.tunewell.online.Downloader.folderPath.removePrefix("/storage/emulated/0/")}, one folder per source. They belong to your phone, so they stay even if you uninstall Tunewell.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        // ---- Lyrics ----
        item { Group("Lyrics") }
        item { SwitchRow("Find lyrics online", "Asks lrclib.net when a song has no lyrics of its own. Off = fully offline.", s.onlineLyrics) { v -> set { it.copy(onlineLyrics = v) } } }
        item { SwitchRow("Keep screen on while lyrics are open", null, s.keepScreenOnLyrics) { v -> set { it.copy(keepScreenOnLyrics = v) } } }

        // ---- Backup ----
        item { Group("Backup") }
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { backup.launch("tunewell-backup.json") }) { Text("Back up") }
                OutlinedButton(onClick = { restore.launch(arrayOf("application/json", "*/*")) }) { Text("Restore") }
            }
            Text("Saves playlists, favourites, edited song info and settings to a file you choose.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp))
        }

        // ---- About ----
        item { Group("About") }
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text("Tunewell 0.4.1", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                Text("Supported formats", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(Formats.SUMMARY, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Built on AndroidX Media3, the FFmpeg decoder from Jellyfin (GPL-3.0) and LibVLC (LGPL-2.1). No ads, no tracking.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
fun EqualizerScreen(bottomPadding: PaddingValues) {
    val vm = LocalVm.current
    val nav = LocalNav.current
    val s = LocalSettings.current
    val context = LocalContext.current
    val info by vm.eqInfo.collectAsState()
    val sessionId by vm.audioSessionId.collectAsState()
    fun set(block: (SettingsState) -> SettingsState) = vm.updateSettings(block)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = bottomPadding) {
        item {
            Row(Modifier.statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { nav.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Equalizer", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                Switch(s.eqEnabled, { v -> set { it.copy(eqEnabled = v) } }, modifier = Modifier.padding(end = 16.dp))
            }
        }
        val eq = info
        if (eq == null) {
            item { Text("This phone doesn't offer a built-in equalizer to apps. Try the system equalizer below.", modifier = Modifier.padding(20.dp)) }
        } else {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    eq.presets.forEach { p ->
                        FilterChip(
                            selected = s.eqPreset == p.name,
                            onClick = { set { it.copy(eqEnabled = true, eqPreset = p.name, eqBands = p.levels) } },
                            label = { Text(p.name) },
                        )
                    }
                }
            }
            item {
                Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.padding(16.dp)) {
                    Column(Modifier.padding(vertical = 12.dp)) {
                        eq.bandFreqsHz.forEachIndexed { i, hz ->
                            val level = s.eqBands.getOrElse(i) { 0 }
                            var live by remember(level) { mutableFloatStateOf(level.toFloat()) }
                            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (hz >= 1000) "${hz / 1000}k" else "$hz", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(44.dp))
                                Slider(
                                    value = live,
                                    onValueChange = { live = it },
                                    onValueChangeFinished = {
                                        val bands = List(eq.bandFreqsHz.size) { b -> if (b == i) live.roundToInt() else s.eqBands.getOrElse(b) { 0 } }
                                        set { it.copy(eqEnabled = true, eqPreset = "Custom", eqBands = bands) }
                                    },
                                    valueRange = eq.minLevel.toFloat()..eq.maxLevel.toFloat(),
                                    enabled = s.eqEnabled,
                                    modifier = Modifier.weight(1f),
                                )
                                Text("%+.0f".format(live / 100), style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(36.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (eq.hasBass) item {
                SliderRow("Bass boost", "${s.bassBoost / 10}%", s.bassBoost.toFloat(), 0f..1000f, enabled = s.eqEnabled) { v -> set { it.copy(bassBoost = v.roundToInt()) } }
            }
            if (eq.hasVirtualizer) item {
                SliderRow("Surround (virtualizer)", "${s.virtualizer / 10}%", s.virtualizer.toFloat(), 0f..1000f, enabled = s.eqEnabled) { v -> set { it.copy(virtualizer = v.roundToInt()) } }
            }
        }
        item {
            NavRow("System equalizer", "Dolby, Wavelet or your phone's own sound settings", null) {
                val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                    .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, sessionId)
                    .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
                    .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                runCatching { context.startActivity(intent) }.onFailure { vm.message("No system equalizer found on this phone") }
            }
        }
    }
}

@Composable
private fun Group(title: String) {
    Column {
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp))
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange)
    }
}

@Composable
private fun NavRow(title: String, subtitle: String?, icon: androidx.compose.ui.graphics.vector.ImageVector?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.width(16.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ChoiceRow(title: String, options: List<String>, selected: String, labels: Map<String, String> = emptyMap(), onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(8.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, o ->
                SegmentedButton(
                    selected = o == selected,
                    onClick = { onSelect(o) },
                    shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    label = { Text(labels[o] ?: o, maxLines = 1) },
                )
            }
        }
    }
}

@Composable
private fun SliderRow(title: String, value: String, current: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, enabled: Boolean = true, onDone: (Float) -> Unit) {
    var live by remember(current) { mutableFloatStateOf(current) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp)) {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(live, { live = it; onDone(it) }, valueRange = range, steps = steps, enabled = enabled)
    }
}

/** Mini mock-up of each look so people can see before choosing. */
@Composable
private fun PresetCard(name: String, selected: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val corner = when (name) { "Minimal" -> 0.dp; "Classic" -> 6.dp; else -> 14.dp }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainer,
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, scheme.primary) else null,
        modifier = Modifier.width(118.dp),
    ) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(72.dp).clip(if (name == "Vinyl") CircleShape else RoundedCornerShape(corner))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))),
                contentAlignment = Alignment.Center,
            ) {
                if (name == "Vinyl") Box(Modifier.size(16.dp).clip(CircleShape).background(scheme.surface))
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.size(64.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(scheme.onSurface.copy(alpha = 0.6f)))
            Spacer(Modifier.height(4.dp))
            Box(Modifier.size(40.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(scheme.onSurface.copy(alpha = 0.3f)))
            Spacer(Modifier.height(8.dp))
            Text(name, style = MaterialTheme.typography.labelLarge)
        }
    }
}
