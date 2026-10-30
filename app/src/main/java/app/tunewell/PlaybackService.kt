package app.tunewell

import android.app.PendingIntent
import android.content.ContentUris
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.core.content.edit
import androidx.core.os.bundleOf
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.id3.InternalFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * Owns the player. Playback lives here, not in the activity, so it keeps going with the
 * screen off or the app swiped away:
 *  - MediaSessionService promotes itself to a `mediaPlayback` foreground service with a
 *    media notification whenever something is playing;
 *  - WAKE_MODE_LOCAL holds a partial wake lock while playing so the CPU keeps decoding;
 *  - audio focus + "becoming noisy" pause for calls and unplugged headphones.
 * It is a MediaLibraryService so Android Auto and other browsers can walk the library.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {

    private var session: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private var effects: AudioEffects? = null
    private var vlc: VlcBridge? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("playback", MODE_PRIVATE) }
    private val positions by lazy { getSharedPreferences("long_positions", MODE_PRIVATE) }
    private val settings by lazy { Settings.get(this) }
    private val dao by lazy { TunewellDb.get(this).dao() }
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }

    private var sleepAtElapsed = 0L
    private var sleepAfterSong = false
    private val sleepRunnable = Runnable {
        player.pause()
        setSleep(0)
    }

    private var consecutiveErrors = 0
    private var pausedByNoisyAt = 0L
    private var lastItemId: String? = null
    private var lastItemLong = false
    private var lastPosition = 0L
    private var lyricsJob: Job? = null

    private var libraryCache: List<Song>? = null
    /** Lists recently shown to a browser (Android Auto), to play a tapped song in context. */
    private val browsedLists = LinkedHashMap<String, List<Song>>()

    private val tick = object : Runnable {
        override fun run() {
            if (player.isPlaying) {
                lastPosition = player.currentPosition
                saveState()
                rememberLongPosition()
            }
            handler.postDelayed(this, 5000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        // FFmpeg is used whenever the phone has no decoder for a codec (ALAC, AC-3, DTS...).
        val renderers = DefaultRenderersFactory(this)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
        vlc = VlcBridge(this)
        player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(vlc!!.mediaSourceFactory())
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        vlc!!.attach(player)

        val sessionId = audioManager.generateAudioSessionId()
        player.audioSessionId = sessionId
        PlaybackBus.audioSessionId.value = sessionId
        effects = AudioEffects(this, sessionId).also {
            PlaybackBus.eqInfo.value = it.info
            it.apply(settings.value)
            it.announce(true)
        }
        player.skipSilenceEnabled = settings.value.skipSilence
        scope.launch {
            settings.state.drop(1).collect { s ->
                effects?.apply(s)
                player.skipSilenceEnabled = s.skipSilence
                applyReplayGain()
            }
        }
        scope.launch { PlaybackBus.libraryVersion.drop(1).collect { libraryCache = null } }

        player.addListener(PlayerListener())

        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, Callback())
            .setSessionActivity(openApp)
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply {
                setSmallIcon(R.drawable.ic_notification)
            },
        )
        audioManager.registerAudioDeviceCallback(deviceCallback, handler)
        handler.post(tick)

        scope.launch {
            val saved = loadSavedQueue() ?: return@launch
            // A controller may have started its own queue while we read the library.
            if (player.mediaItemCount == 0) {
                player.setMediaItems(saved.mediaItems, saved.startIndex, saved.startPositionMs)
                player.shuffleModeEnabled = prefs.getBoolean(KEY_SHUFFLE, false)
                player.repeatMode = prefs.getInt(KEY_REPEAT, Player.REPEAT_MODE_OFF)
                player.prepare()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        session?.run {
            saveState()
            rememberLongPosition()
            player.release()
            release()
        }
        session = null
        effects?.release()
        vlc?.release()
        scope.cancel()
        super.onDestroy()
    }

    // ---- player events -------------------------------------------------------------------

    private inner class PlayerListener : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                saveState()
                WidgetUpdater.update(this@PlaybackService, player)
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) consecutiveErrors = 0 else rememberLongPosition()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // The previous long file either finished (forget it) or was left half-way (keep it).
            lastItemId?.let { prev ->
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) positions.edit { remove(prev) }
            }
            if (sleepAfterSong && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                player.pause()
                setSleep(0)
            }
            lastItemId = mediaItem?.mediaId
            lastItemLong = mediaItem?.let { isLong(it) } == true
            if (mediaItem == null) return
            PlaybackBus.lyrics.value = null
            mediaItem.mediaId.toLongOrNull()?.let { id -> scope.launch { runCatching { dao.recordPlay(id) } } }
            if (settings.value.rememberLongPositions && lastItemLong && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                val saved = positions.getLong(mediaItem.mediaId, 0)
                if (saved > 5000) player.seekTo(saved)
            }
            loadLyrics(mediaItem, emptyList())
        }

        override fun onTracksChanged(tracks: Tracks) {
            applyReplayGain()
            val item = player.currentMediaItem ?: return
            loadLyrics(item, metadataEntries(tracks))
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                pausedByNoisyAt = SystemClock.elapsedRealtime()
            }
            if (playWhenReady) pausedByNoisyAt = 0
        }

        override fun onPlayerError(error: PlaybackException) {
            val title = player.currentMediaItem?.mediaMetadata?.title ?: "this file"
            consecutiveErrors++
            if (player.hasNextMediaItem() && consecutiveErrors < 5) {
                PlaybackBus.messages.tryEmit("Couldn't play “$title” (${error.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')}). Skipped.")
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            } else {
                PlaybackBus.messages.tryEmit("Couldn't play “$title”. The file may be damaged or in an unsupported format.")
            }
        }
    }

    private fun isLong(item: MediaItem): Boolean {
        val type = item.mediaMetadata.mediaType
        val dur = item.mediaMetadata.durationMs ?: 0
        return type == MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE || type == MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER || dur >= 15 * 60_000
    }

    private fun rememberLongPosition() {
        if (!settings.value.rememberLongPositions) return
        val id = player.currentMediaItem?.mediaId ?: return
        if (!lastItemLong) return
        val pos = player.currentPosition
        val dur = player.duration
        positions.edit { if (dur > 0 && pos > dur - 30_000) remove(id) else putLong(id, pos) }
    }

    private fun metadataEntries(tracks: Tracks): List<Metadata.Entry> = buildList {
        for (g in tracks.groups) for (i in 0 until g.length) {
            val m = g.getTrackFormat(i).metadata ?: continue
            for (j in 0 until m.length()) add(m.get(j))
        }
    }

    /** ReplayGain 2.0 track gain from Vorbis comments, ID3 TXXX or MP4 freeform atoms. */
    private fun applyReplayGain() {
        val s = settings.value
        val gainDb = if (s.replayGain) metadataEntries(player.currentTracks).firstNotNullOfOrNull { e ->
            val (key, value) = when (e) {
                is VorbisComment -> e.key to e.value
                is TextInformationFrame -> e.description.orEmpty() to e.values.firstOrNull().orEmpty()
                is InternalFrame -> e.description to e.text
                else -> return@firstNotNullOfOrNull null
            }
            if (key.equals("REPLAYGAIN_TRACK_GAIN", true)) value.replace("dB", "", true).trim().toFloatOrNull() else null
        } else null
        val total = (gainDb ?: 0f) + if (gainDb != null) s.replayGainPreampDb else 0f
        if (total < 0) {
            player.volume = 10f.pow(total / 20f)
            effects?.setBoostDb(0f)
        } else {
            player.volume = 1f
            effects?.setBoostDb(total)
        }
    }

    private fun loadLyrics(item: MediaItem, entries: List<Metadata.Entry>) {
        val key = item.mediaId
        val current = PlaybackBus.lyrics.value
        if (current != null && current.songKey == key && current.source == "Embedded") return
        lyricsJob?.cancel()
        lyricsJob = scope.launch {
            val found = LyricsRepo.fromMetadata(key, entries)
                ?: LyricsRepo.cached(this@PlaybackService, key)
                ?: LyricsRepo.sidecar(key, item.mediaMetadata.extras?.getString(EXTRA_PATH))
            if (player.currentMediaItem?.mediaId == key && (found != null || current?.songKey != key)) {
                PlaybackBus.lyrics.value = found
            }
        }
    }

    // ---- headphones ----------------------------------------------------------------------

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) {
            val headset = added.any {
                it.isSink && it.type in setOf(
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET, 26 /* BLE_HEADSET */,
                )
            }
            // Only resume what the unplug paused, and only within half an hour.
            if (headset && settings.value.resumeOnHeadset && pausedByNoisyAt > 0 &&
                SystemClock.elapsedRealtime() - pausedByNoisyAt < 30 * 60_000 && player.mediaItemCount > 0
            ) {
                pausedByNoisyAt = 0
                // Give Bluetooth a moment to finish routing before audio starts.
                handler.postDelayed({ player.play() }, 1200)
            }
        }
    }

    // ---- persistence ---------------------------------------------------------------------

    private fun saveState() {
        if (player.mediaItemCount == 0) return
        val ids = (0 until player.mediaItemCount).mapNotNull { player.getMediaItemAt(it).mediaId.toLongOrNull() }
        if (ids.isEmpty()) return
        prefs.edit {
            putString(KEY_QUEUE, ids.joinToString(","))
            putLong(KEY_CURRENT, player.currentMediaItem?.mediaId?.toLongOrNull() ?: -1)
            putLong(KEY_POSITION, player.currentPosition)
            putBoolean(KEY_SHUFFLE, player.shuffleModeEnabled)
            putInt(KEY_REPEAT, player.repeatMode)
        }
    }

    private suspend fun loadSavedQueue(): MediaItemsWithStartPosition? {
        val ids = prefs.getString(KEY_QUEUE, null)?.split(',')?.mapNotNull { it.toLongOrNull() }
        if (ids.isNullOrEmpty()) return null
        val savedId = prefs.getLong(KEY_CURRENT, -1)
        val byId = library().associateBy { it.id }
        val songs = ids.mapNotNull { byId[it] }
        if (songs.isEmpty()) return null
        // Songs deleted since the save drop out, so find the current one again by id.
        val index = songs.indexOfFirst { it.id == savedId }
        return MediaItemsWithStartPosition(
            songs.map { it.toMediaItem() },
            index.coerceAtLeast(0),
            if (index >= 0) prefs.getLong(KEY_POSITION, 0) else 0,
        )
    }

    private suspend fun library(): List<Song> = libraryCache ?: runCatching {
        val overrides = dao.overridesOnce().associateBy { it.songId }
        MusicLibrary.loadSongs(this, settings.value.copy(minDurationSec = 0, blockedFolders = emptySet(), includeVoice = true), overrides)
    }.getOrDefault(emptyList()).also { libraryCache = it }

    private fun setSleep(minutes: Int) {
        handler.removeCallbacks(sleepRunnable)
        sleepAfterSong = minutes == SLEEP_END_OF_SONG
        sleepAtElapsed = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0L
        if (minutes > 0) handler.postDelayed(sleepRunnable, minutes * 60_000L)
        session?.setSessionExtras(bundleOf(EXTRA_SLEEP_AT to sleepAtElapsed, EXTRA_SLEEP_END_OF_SONG to sleepAfterSong))
    }

    // ---- session callback ----------------------------------------------------------------

    private suspend fun resolve(item: MediaItem): MediaItem {
        val id = item.mediaId.toLongOrNull()
        if (id != null && item.mediaMetadata.title == null) {
            library().firstOrNull { it.id == id }?.let { return it.toMediaItem() }
        }
        val uri = item.localConfiguration?.uri ?: item.requestMetadata.mediaUri
            ?: id?.let { ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it) }
            ?: runCatching { Uri.parse(item.mediaId) }.getOrNull()
        return item.buildUpon().setUri(uri).build()
    }

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(COMMAND_SLEEP, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == COMMAND_SLEEP) {
                setSleep(args.getInt(ARG_MINUTES))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return super.onCustomCommand(session, controller, customCommand, args)
        }

        // Items cross the controller->session boundary without their URI (and Android Auto
        // sends bare ids), so rebuild them here.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = scope.future {
            mediaItems.map { resolve(it) }.toMutableList()
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> = scope.future {
            // A song tapped in Android Auto arrives alone; play it within the list it was in.
            if (controller.packageName != packageName && mediaItems.size == 1) {
                val id = mediaItems[0].mediaId.toLongOrNull()
                val list = browsedLists.values.reversed().firstOrNull { l -> l.any { it.id == id } }
                if (list != null) {
                    return@future MediaItemsWithStartPosition(list.map { it.toMediaItem() }, list.indexOfFirst { it.id == id }, 0)
                }
            }
            MediaItemsWithStartPosition(mediaItems.map { resolve(it) }, startIndex, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaItemsWithStartPosition> = scope.future {
            loadSavedQueue() ?: throw UnsupportedOperationException("Nothing to resume")
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT, "Tunewell", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED), params))

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            val song = mediaId.toLongOrNull()?.let { id -> library().firstOrNull { it.id == id } }
            if (song != null) LibraryResult.ofItem(song.toMediaItem(), null)
            else LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val songs = library().filter { it.durationMs >= settings.value.minDurationSec * 1000L || it.needsVlc }
            val children: List<MediaItem> = when {
                parentId == ROOT -> listOf(
                    folder(NODE_FAVORITES, "Favourites", MediaMetadata.MEDIA_TYPE_PLAYLIST),
                    folder(NODE_PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                    folder(NODE_ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                    folder(NODE_ARTISTS, "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
                    folder(NODE_SONGS, "All songs", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                )
                parentId == NODE_SONGS -> songs.remember(parentId).map { it.toMediaItem() }
                parentId == NODE_ALBUMS -> MusicLibrary.albums(songs).map { a ->
                    folder("album:${a.id}", a.title, MediaMetadata.MEDIA_TYPE_ALBUM, a.artist, a.artUri)
                }
                parentId == NODE_ARTISTS -> MusicLibrary.artists(songs).map { a ->
                    folder("artist:${a.name}", a.name, MediaMetadata.MEDIA_TYPE_ARTIST, "${a.songs.size} songs")
                }
                parentId == NODE_PLAYLISTS -> dao.playlistsOnce().map { p ->
                    folder("playlist:${p.id}", p.name, MediaMetadata.MEDIA_TYPE_PLAYLIST)
                }
                parentId == NODE_FAVORITES -> {
                    val fav = dao.favoritesOnce().map { it.songId }
                    val byId = songs.associateBy { it.id }
                    fav.mapNotNull { byId[it] }.remember(parentId).map { it.toMediaItem() }
                }
                parentId.startsWith("album:") -> {
                    val id = parentId.removePrefix("album:").toLongOrNull()
                    MusicLibrary.albums(songs).firstOrNull { it.id == id }?.songs.orEmpty().remember(parentId).map { it.toMediaItem() }
                }
                parentId.startsWith("artist:") -> {
                    val name = parentId.removePrefix("artist:")
                    MusicLibrary.artists(songs).firstOrNull { it.name == name }?.songs.orEmpty().remember(parentId).map { it.toMediaItem() }
                }
                parentId.startsWith("playlist:") -> {
                    val ids = dao.songIds(parentId.removePrefix("playlist:").toLongOrNull() ?: -1)
                    val byId = songs.associateBy { it.id }
                    ids.mapNotNull { byId[it] }.remember(parentId).map { it.toMediaItem() }
                }
                else -> emptyList()
            }
            val from = (page * pageSize).coerceAtMost(children.size)
            val to = (from + pageSize).coerceAtMost(children.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(children.subList(from, to)), params)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = scope.future {
            session.notifySearchResultChanged(browser, query, search(query).size, params)
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val r = search(query).remember("search:$query")
            val from = (page * pageSize).coerceAtMost(r.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(r.subList(from, (from + pageSize).coerceAtMost(r.size)).map { it.toMediaItem() }), params)
        }
    }

    private suspend fun search(q: String): List<Song> =
        library().filter { it.title.contains(q, true) || it.artist.contains(q, true) || it.album.contains(q, true) }

    private fun List<Song>.remember(key: String): List<Song> {
        browsedLists.remove(key)
        browsedLists[key] = this
        while (browsedLists.size > 12) browsedLists.remove(browsedLists.keys.first())
        return this
    }

    private fun folder(id: String, title: String, type: Int, subtitle: String? = null, art: Uri? = null) =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtist(subtitle)
                    .setArtworkUri(art)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .build(),
            )
            .build()

    companion object {
        const val COMMAND_SLEEP = "app.tunewell.SLEEP"
        const val ARG_MINUTES = "minutes"
        const val SLEEP_END_OF_SONG = -1
        const val EXTRA_SLEEP_AT = "sleep_at"
        const val EXTRA_SLEEP_END_OF_SONG = "sleep_end_of_song"
        private const val KEY_QUEUE = "queue"
        private const val KEY_CURRENT = "current_id"
        private const val KEY_POSITION = "position"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_REPEAT = "repeat"
        private const val ROOT = "root"
        private const val NODE_SONGS = "songs"
        private const val NODE_ALBUMS = "albums"
        private const val NODE_ARTISTS = "artists"
        private const val NODE_PLAYLISTS = "playlists"
        private const val NODE_FAVORITES = "favorites"
    }
}
