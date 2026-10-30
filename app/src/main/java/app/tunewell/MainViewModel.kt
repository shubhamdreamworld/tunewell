package app.tunewell

import android.app.Application
import android.content.ComponentName
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.os.bundleOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class PlayerUi(
    val current: MediaItem? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<MediaItem> = emptyList(),
    val currentIndex: Int = -1,
    /** elapsedRealtime when the sleep timer pauses playback, or 0. */
    val sleepAt: Long = 0,
    val sleepEndOfSong: Boolean = false,
    val speed: Float = 1f,
    val pitch: Float = 1f,
)

data class LibraryUi(
    val loading: Boolean = true,
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val folders: List<Folder> = emptyList(),
) {
    val byId: Map<Long, Song> by lazy { songs.associateBy { it.id } }
    val music: List<Song> by lazy { songs.filter { it.kind == SongKind.Music || it.kind == SongKind.Other } }
    fun albumOf(song: Song): Album? = albums.firstOrNull { a -> a.songs.any { it.id == song.id } }
    val voice: List<Song> by lazy { songs.filter { it.kind == SongKind.Recording || it.kind == SongKind.Podcast || it.kind == SongKind.Audiobook } }
}

data class PlaylistUi(val id: Long, val name: String, val songs: List<Song>)

enum class SmartList(val title: String) { Favorites("Favourites"), RecentlyAdded("Recently added"), MostPlayed("Most played"), RecentlyPlayed("Recently played"), Voice("Voice & recordings") }

class MainViewModel(app: Application) : AndroidViewModel(app) {

    val settingsStore = Settings.get(app)
    val settings: StateFlow<SettingsState> = settingsStore.state
    private val dao = TunewellDb.get(app).dao()

    private val _library = MutableStateFlow(LibraryUi())
    val library: StateFlow<LibraryUi> = _library.asStateFlow()

    private val _player = MutableStateFlow(PlayerUi())
    val player: StateFlow<PlayerUi> = _player.asStateFlow()

    val favorites: StateFlow<Set<Long>> = dao.favorites().map { l -> l.map { it.songId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
    private val favoriteOrder = dao.favorites().map { l -> l.map { it.songId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val plays: StateFlow<Map<Long, PlayEntity>> = dao.plays().map { l -> l.associateBy { it.songId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val playlists: StateFlow<List<PlaylistUi>> = combine(dao.playlists(), dao.playlistSongs(), _library) { pls, rows, lib ->
        val byPlaylist = rows.groupBy { it.playlistId }
        pls.map { p -> PlaylistUi(p.id, p.name, byPlaylist[p.id].orEmpty().mapNotNull { lib.byId[it.songId] }) }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val lyrics = PlaybackBus.lyrics
    val lyricsLoading = PlaybackBus.lyricsLoading
    val eqInfo = PlaybackBus.eqInfo
    val audioSessionId = PlaybackBus.audioSessionId
    private val localMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages = merge(PlaybackBus.messages, localMessages)

    private var controller: MediaController? = null
    private val scanTrigger = MutableStateFlow(0)
    private val _refreshing = MutableStateFlow(false)
    /** True while a pull-to-refresh reload of the library is running. */
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scanTrigger.update { it + 1 }
        }
    }

    init {
        viewModelScope.launch {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val c = MediaController.Builder(app, token)
                .setListener(object : MediaController.Listener {
                    override fun onExtrasChanged(controller: MediaController, extras: Bundle) = refresh()
                })
                .buildAsync().await()
            controller = c
            c.addListener(listener)
            refresh()
            pendingUri?.let { playUri(it); pendingUri = null }
        }
        // The controller does not push position updates; poll while something plays.
        viewModelScope.launch {
            while (true) {
                controller?.let { c ->
                    if (c.isPlaying) _player.update { it.copy(positionMs = c.currentPosition, durationMs = c.duration.coerceAtLeast(0)) }
                }
                delay(200)
            }
        }
    }

    private var libraryStarted = false

    /** Called once permission is granted. Reloads when files change or library settings change. */
    @OptIn(FlowPreview::class)
    fun startLibrary() {
        if (libraryStarted) return
        libraryStarted = true
        getApplication<Application>().contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        viewModelScope.launch {
            combine(
                settings.map { Triple(it.minDurationSec, it.includeVoice, it.blockedFolders) }.distinctUntilChanged(),
                dao.overrides(),
                scanTrigger.debounce(1200),
            ) { _, overrides, _ -> overrides }.collect { overrides -> reload(overrides) }
        }
    }

    private suspend fun reload(overrides: List<TagOverrideEntity>) {
        val songs = runCatching { MusicLibrary.loadSongs(getApplication(), settings.value, overrides.associateBy { it.songId }) }.getOrElse { emptyList() }
        val lib = withContext(Dispatchers.Default) {
            LibraryUi(
                loading = false,
                songs = songs,
                albums = MusicLibrary.albums(songs),
                artists = MusicLibrary.artists(songs),
                folders = MusicLibrary.folders(songs),
            )
        }
        _library.value = lib
        PlaybackBus.libraryVersion.update { it + 1 }
        _refreshing.value = false
    }

    fun rescan() {
        scanTrigger.update { it + 1 }
        _refreshing.value = true
    }

    private fun refresh() {
        val c = controller ?: return
        _player.update {
            it.copy(
                current = c.currentMediaItem,
                isPlaying = c.isPlaying,
                positionMs = c.currentPosition,
                durationMs = c.duration.coerceAtLeast(0),
                shuffle = c.shuffleModeEnabled,
                repeatMode = c.repeatMode,
                queue = List(c.mediaItemCount) { i -> c.getMediaItemAt(i) },
                currentIndex = c.currentMediaItemIndex,
                sleepAt = c.sessionExtras.getLong(PlaybackService.EXTRA_SLEEP_AT),
                sleepEndOfSong = c.sessionExtras.getBoolean(PlaybackService.EXTRA_SLEEP_END_OF_SONG),
                speed = c.playbackParameters.speed,
                pitch = c.playbackParameters.pitch,
            )
        }
    }

    // ---- playback ------------------------------------------------------------------------

    fun play(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        val c = controller ?: return
        if (songs.isEmpty()) return
        c.shuffleModeEnabled = shuffle
        val start = if (shuffle) songs.indices.random() else startIndex.coerceIn(0, songs.lastIndex)
        c.setMediaItems(songs.map { it.toMediaItem() }, start, 0)
        c.prepare()
        c.play()
    }

    fun playNext(songs: List<Song>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(songs)
        c.addMediaItems(c.currentMediaItemIndex + 1, songs.map { it.toMediaItem() })
        localMessages.tryEmit(if (songs.size == 1) "“${songs[0].title}” plays next" else "${songs.size} songs play next")
    }

    fun addToQueue(songs: List<Song>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(songs)
        c.addMediaItems(songs.map { it.toMediaItem() })
        localMessages.tryEmit(if (songs.size == 1) "Added “${songs[0].title}” to the queue" else "Added ${songs.size} songs to the queue")
    }

    private var pendingUri: Uri? = null

    /** "Open with Tunewell" / share target: play one file that may not be in MediaStore. */
    fun playUri(uri: Uri) {
        val c = controller ?: run { pendingUri = uri; return }
        viewModelScope.launch {
            val app = getApplication<Application>()
            val (name, mime) = withContext(Dispatchers.IO) {
                val n = runCatching {
                    app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur ->
                        if (cur.moveToFirst()) cur.getString(0) else null
                    }
                }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Audio file"
                n to runCatching { app.contentResolver.getType(uri) }.getOrNull()
            }
            val ext = name.substringAfterLast('.', "").lowercase()
            // If the file is already in the library, play it with its full details.
            val known = _library.value.songs.firstOrNull { it.path.endsWith("/$name") }
            val item = known?.toMediaItem() ?: MediaItem.Builder()
                .setMediaId(uri.toString())
                .setUri(uri)
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(name.substringBeforeLast('.'))
                        .setArtist(mime?.substringAfter('/')?.uppercase() ?: ext.uppercase())
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .setExtras(bundleOf(EXTRA_NEEDS_VLC to Formats.needsVlc(ext, mime), EXTRA_ALBUM_ID to -1L))
                        .build(),
                )
                .build()
            c.setMediaItem(item)
            c.prepare()
            c.play()
        }
    }

    /** Streams tracks from a free online source (Discover tab) without downloading them. */
    fun playOnline(tracks: List<app.tunewell.online.OnlineTrack>, index: Int) {
        val c = controller ?: return
        val playable = tracks.filter { it.fileUrl != null }
        if (playable.isEmpty()) return
        val items = playable.map { t ->
            val uri = Uri.parse(t.fileUrl)
            MediaItem.Builder()
                .setMediaId("online:${t.key}")
                .setUri(uri)
                .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(t.title)
                        .setArtist(t.artist)
                        .setAlbumTitle(t.album ?: t.source.title)
                        .setArtworkUri(t.artworkUrl?.let(Uri::parse))
                        .setDurationMs(t.durationMs.takeIf { it > 0 })
                        .setIsPlayable(true)
                        .setIsBrowsable(false)
                        .setExtras(bundleOf(EXTRA_ART_KEY to (-t.key.hashCode().toLong() - 5000), EXTRA_ALBUM_ID to -1L, EXTRA_NEEDS_VLC to false))
                        .build(),
                )
                .build()
        }
        c.shuffleModeEnabled = false
        c.setMediaItems(items, tracks.getOrNull(index)?.let { sel -> playable.indexOf(sel).coerceAtLeast(0) } ?: 0, 0)
        c.prepare()
        c.play()
    }

    fun togglePlay() {
        val c = controller ?: return
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }

    fun seekTo(ms: Long) {
        controller?.seekTo(ms)
        _player.update { it.copy(positionMs = ms) }
    }

    fun seekBy(deltaMs: Long) {
        val c = controller ?: return
        seekTo((c.currentPosition + deltaMs).coerceIn(0, c.duration.coerceAtLeast(0)))
    }

    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }

    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    fun setSpeed(speed: Float, pitch: Float) {
        controller?.playbackParameters = PlaybackParameters(speed, pitch)
    }

    fun skipToQueueItem(index: Int) {
        controller?.run { seekToDefaultPosition(index); play() }
    }

    fun removeFromQueue(index: Int) { controller?.removeMediaItem(index) }
    fun moveInQueue(from: Int, to: Int) { controller?.moveMediaItem(from, to) }
    fun clearQueueAfterCurrent() {
        val c = controller ?: return
        if (c.currentMediaItemIndex + 1 < c.mediaItemCount) c.removeMediaItems(c.currentMediaItemIndex + 1, c.mediaItemCount)
    }

    /** minutes > 0, 0 = off, [PlaybackService.SLEEP_END_OF_SONG] = after this song. */
    fun setSleepTimer(minutes: Int) {
        controller?.sendCustomCommand(
            SessionCommand(PlaybackService.COMMAND_SLEEP, Bundle.EMPTY),
            bundleOf(PlaybackService.ARG_MINUTES to minutes),
        )
        localMessages.tryEmit(
            when {
                minutes == 0 -> "Sleep timer off"
                minutes == PlaybackService.SLEEP_END_OF_SONG -> "Music will stop after this song"
                else -> "Music will stop in $minutes minutes"
            },
        )
    }

    fun sleepMinutesLeft(): Int {
        val at = _player.value.sleepAt
        if (at == 0L) return 0
        return (((at - SystemClock.elapsedRealtime()) / 60_000) + 1).toInt().coerceAtLeast(0)
    }

    // ---- library data --------------------------------------------------------------------

    fun smartList(kind: SmartList): List<Song> {
        val lib = _library.value
        return when (kind) {
            SmartList.Favorites -> favoriteOrder.value.mapNotNull { lib.byId[it] }
            // Added in the last 30 days (or the 50 newest when nothing is that recent).
            SmartList.RecentlyAdded -> lib.music.sortedByDescending { it.dateAdded }.let { all ->
                val cutoff = System.currentTimeMillis() / 1000 - 30L * 24 * 3600
                all.filter { it.dateAdded >= cutoff }.ifEmpty { all.take(50) }
            }
            SmartList.MostPlayed -> plays.value.values.filter { it.count > 0 }.sortedByDescending { it.count }.mapNotNull { lib.byId[it.songId] }.take(100)
            SmartList.RecentlyPlayed -> plays.value.values.sortedByDescending { it.lastPlayed }.mapNotNull { lib.byId[it.songId] }.take(100)
            SmartList.Voice -> lib.voice.sortedByDescending { it.dateAdded }
        }
    }

    fun toggleFavorite(id: Long) = viewModelScope.launch {
        if (id in favorites.value) dao.removeFavorite(id) else {
            dao.addFavorite(FavoriteEntity(id))
            localMessages.tryEmit("Added to Favourites")
        }
    }

    fun createPlaylist(name: String, songs: List<Song> = emptyList()) = viewModelScope.launch {
        val id = dao.insertPlaylist(PlaylistEntity(name = name.trim().ifEmpty { "New playlist" }))
        if (songs.isNotEmpty()) dao.appendToPlaylist(id, songs.map { it.id })
        localMessages.tryEmit(if (songs.isEmpty()) "Created “$name”" else "Added to “$name”")
    }

    fun addToPlaylist(playlist: PlaylistUi, songs: List<Song>) = viewModelScope.launch {
        dao.appendToPlaylist(playlist.id, songs.map { it.id })
        localMessages.tryEmit("Added to “${playlist.name}”")
    }

    fun removeFromPlaylist(playlist: PlaylistUi, index: Int) = viewModelScope.launch {
        dao.setPlaylistSongs(playlist.id, playlist.songs.map { it.id }.toMutableList().apply { removeAt(index) })
    }

    fun movePlaylistSong(playlist: PlaylistUi, from: Int, to: Int) = viewModelScope.launch {
        if (to !in playlist.songs.indices) return@launch
        val ids = playlist.songs.map { it.id }.toMutableList()
        ids.add(to, ids.removeAt(from))
        dao.setPlaylistSongs(playlist.id, ids)
    }

    fun renamePlaylist(id: Long, name: String) = viewModelScope.launch { dao.renamePlaylist(id, name.trim()) }

    fun deletePlaylist(id: Long) = viewModelScope.launch {
        dao.deletePlaylist(id)
        localMessages.tryEmit("Playlist deleted")
    }

    fun editTags(song: Song, title: String, artist: String, album: String) = viewModelScope.launch {
        dao.upsertOverride(TagOverrideEntity(song.id, title.trim().ifEmpty { null }, artist.trim().ifEmpty { null }, album.trim().ifEmpty { null }))
        localMessages.tryEmit("Saved")
    }

    fun resetTags(song: Song) = viewModelScope.launch { dao.removeOverride(song.id) }

    // ---- missing artist names (MusicBrainz) ----------------------------------------------

    data class TagFixState(val running: Boolean = false, val done: Int = 0, val total: Int = 0, val found: Int = 0)

    private val _tagFix = MutableStateFlow(TagFixState())
    val tagFix: StateFlow<TagFixState> = _tagFix.asStateFlow()
    private var tagFixJob: kotlinx.coroutines.Job? = null

    /**
     * Looks up artist (and, for untagged files, album) names for songs that have none.
     * Results are saved as Tunewell edits, so the files stay untouched and "Reset" undoes it.
     */
    fun findMissingArtists() {
        if (tagFixJob?.isActive == true) return
        val targets = _library.value.music.filter { it.artist == "Unknown artist" }
        if (targets.isEmpty()) {
            localMessages.tryEmit("Every song already has an artist name")
            return
        }
        tagFixJob = viewModelScope.launch {
            _tagFix.value = TagFixState(true, 0, targets.size, 0)
            val existing = dao.overridesOnce().associateBy { it.songId }
            val batch = mutableListOf<TagOverrideEntity>()
            var found = 0
            try {
                targets.forEachIndexed { i, s ->
                    val r = app.tunewell.online.MetadataLookup.lookup(s.title)
                    if (r != null) {
                        found++
                        val old = existing[s.id]
                        batch += TagOverrideEntity(s.id, old?.title, r.artist, old?.album ?: if (!s.hasRealAlbum) r.album else null)
                    }
                    // Save in small batches so the library refreshes a few times, not 300.
                    if (batch.size >= 10 || i == targets.lastIndex) {
                        batch.forEach { dao.upsertOverride(it) }
                        batch.clear()
                    }
                    _tagFix.value = TagFixState(true, i + 1, targets.size, found)
                }
                localMessages.tryEmit(if (found == 0) "No matches found online (check your internet connection)" else "Found artist names for $found of ${targets.size} songs")
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { batch.forEach { dao.upsertOverride(it) } }
                _tagFix.value = _tagFix.value.copy(running = false)
            }
        }
    }

    fun stopFindingArtists() { tagFixJob?.cancel() }

    fun blockFolder(path: String) {
        settingsStore.update { it.copy(blockedFolders = it.blockedFolders + path) }
        localMessages.tryEmit("Hidden ${path.substringAfterLast('/')}. Undo in Settings → Library.")
    }

    fun unblockFolder(path: String) = settingsStore.update { it.copy(blockedFolders = it.blockedFolders - path) }

    fun updateSettings(block: (SettingsState) -> SettingsState) = settingsStore.update(block)

    fun message(text: String) { localMessages.tryEmit(text) }

    // ---- lyrics --------------------------------------------------------------------------

    fun findLyricsOnline() {
        val item = _player.value.current ?: return
        if (!settings.value.onlineLyrics) settingsStore.update { it.copy(onlineLyrics = true) }
        viewModelScope.launch {
            PlaybackBus.lyricsLoading.value = true
            val m = item.mediaMetadata
            val found = LyricsRepo.fetchOnline(
                getApplication(), item.mediaId, m.title?.toString().orEmpty(), m.artist?.toString().orEmpty(),
                m.albumTitle?.toString(), m.durationMs ?: _player.value.durationMs,
            )
            PlaybackBus.lyricsLoading.value = false
            if (found != null && _player.value.current?.mediaId == item.mediaId) PlaybackBus.lyrics.value = found
            if (found == null) localMessages.tryEmit("No lyrics found online for this song")
        }
    }

    // ---- backup & M3U --------------------------------------------------------------------

    private fun songRef(s: Song) = JSONObject().put("id", s.id).put("title", s.title).put("artist", s.artist).put("path", s.path)

    private fun matchSong(o: JSONObject): Song? {
        val lib = _library.value
        lib.byId[o.optLong("id", -1)]?.let { return it }
        val path = o.optString("path")
        return lib.songs.firstOrNull { it.path == path }
            ?: lib.songs.firstOrNull { it.title.equals(o.optString("title"), true) && it.artist.equals(o.optString("artist"), true) }
    }

    fun exportBackup(uri: Uri) = viewModelScope.launch {
        val lib = _library.value
        val json = JSONObject()
            .put("app", "Tunewell").put("version", 1)
            .put("settings", settingsStore.toJson())
            .put("favorites", JSONArray(favoriteOrder.value.mapNotNull { lib.byId[it]?.let(::songRef) }))
            .put("playlists", JSONArray(playlists.value.map { p -> JSONObject().put("name", p.name).put("songs", JSONArray(p.songs.map(::songRef))) }))
            .put("overrides", JSONArray(dao.overridesOnce().mapNotNull { o ->
                lib.byId[o.songId]?.let { s -> songRef(s).put("newTitle", o.title).put("newArtist", o.artist).put("newAlbum", o.album) }
            }))
        val ok = withContext(Dispatchers.IO) {
            runCatching { getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toString(2).toByteArray()) } }.isSuccess
        }
        localMessages.tryEmit(if (ok) "Backup saved" else "Couldn't save the backup")
    }

    fun importBackup(uri: Uri) = viewModelScope.launch {
        val text = withContext(Dispatchers.IO) {
            runCatching { getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
        }
        val json = runCatching { JSONObject(text!!) }.getOrNull()
        if (json == null || json.optString("app") != "Tunewell") {
            localMessages.tryEmit("That file isn't a Tunewell backup")
            return@launch
        }
        json.optJSONObject("settings")?.let { settingsStore.fromJson(it) }
        json.optJSONArray("favorites")?.let { a -> for (i in 0 until a.length()) matchSong(a.getJSONObject(i))?.let { dao.addFavorite(FavoriteEntity(it.id)) } }
        json.optJSONArray("overrides")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                matchSong(o)?.let { s ->
                    dao.upsertOverride(TagOverrideEntity(s.id, o.optString("newTitle").takeIf { it.isNotEmpty() && it != "null" }, o.optString("newArtist").takeIf { it.isNotEmpty() && it != "null" }, o.optString("newAlbum").takeIf { it.isNotEmpty() && it != "null" }))
                }
            }
        }
        var restored = 0
        json.optJSONArray("playlists")?.let { a ->
            for (i in 0 until a.length()) {
                val p = a.getJSONObject(i)
                val songs = p.optJSONArray("songs")?.let { s -> (0 until s.length()).mapNotNull { matchSong(s.getJSONObject(it)) } }.orEmpty()
                val id = dao.insertPlaylist(PlaylistEntity(name = p.optString("name", "Playlist")))
                dao.setPlaylistSongs(id, songs.map { it.id })
                restored++
            }
        }
        localMessages.tryEmit("Backup restored ($restored playlists)")
    }

    fun exportM3u(playlist: PlaylistUi, uri: Uri) = viewModelScope.launch {
        val body = buildString {
            append("#EXTM3U\n")
            playlist.songs.forEach { s ->
                append("#EXTINF:").append(s.durationMs / 1000).append(',').append(s.artist).append(" - ").append(s.title).append('\n')
                append(s.path).append('\n')
            }
        }
        val ok = withContext(Dispatchers.IO) {
            runCatching { getApplication<Application>().contentResolver.openOutputStream(uri, "wt")?.use { it.write(body.toByteArray()) } }.isSuccess
        }
        localMessages.tryEmit(if (ok) "Exported “${playlist.name}”" else "Couldn't export the playlist")
    }

    fun importM3u(uri: Uri) = viewModelScope.launch {
        val app = getApplication<Application>()
        val (name, text) = withContext(Dispatchers.IO) {
            val n = runCatching {
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull() ?: "Imported playlist"
            n.substringBeforeLast('.') to runCatching { app.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
        }
        if (text == null) {
            localMessages.tryEmit("Couldn't read that playlist file")
            return@launch
        }
        val lib = _library.value
        val byPath = lib.songs.associateBy { it.path }
        val byFile = lib.songs.groupBy { it.path.substringAfterLast('/').lowercase() }
        val songs = text.lineSequence().map { it.trim().trimStart('\uFEFF') }.filter { it.isNotEmpty() && !it.startsWith("#") }.mapNotNull { line ->
            val p = line.replace('\\', '/')
            byPath[p] ?: byFile[p.substringAfterLast('/').lowercase()]?.firstOrNull()
        }.toList()
        if (songs.isEmpty()) {
            localMessages.tryEmit("None of the songs in that playlist are on this phone")
            return@launch
        }
        val id = dao.insertPlaylist(PlaylistEntity(name = name))
        dao.setPlaylistSongs(id, songs.map { it.id })
        localMessages.tryEmit("Imported “$name” (${songs.size} songs)")
    }

    override fun onCleared() {
        getApplication<Application>().contentResolver.unregisterContentObserver(observer)
        controller?.removeListener(listener)
        controller?.release()
        super.onCleared()
    }
}
