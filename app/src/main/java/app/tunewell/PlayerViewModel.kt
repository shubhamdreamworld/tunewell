package app.tunewell

import android.app.Application
import android.content.ComponentName
import android.os.SystemClock
import androidx.core.os.bundleOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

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
)

data class LibraryUi(
    val loading: Boolean = true,
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
)

/** The UI side of playback: talks to [PlaybackService] through a MediaController. */
class PlayerViewModel(app: Application) : AndroidViewModel(app) {

    private val _library = MutableStateFlow(LibraryUi())
    val library: StateFlow<LibraryUi> = _library.asStateFlow()

    private val _player = MutableStateFlow(PlayerUi())
    val player: StateFlow<PlayerUi> = _player.asStateFlow()

    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()
    }

    init {
        viewModelScope.launch {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val c = MediaController.Builder(app, token)
                .setListener(object : MediaController.Listener {
                    override fun onExtrasChanged(controller: MediaController, extras: android.os.Bundle) {
                        _player.update { it.copy(sleepAt = extras.getLong(PlaybackService.EXTRA_SLEEP_AT)) }
                    }
                })
                .buildAsync().await()
            controller = c
            c.addListener(listener)
            refresh()
        }
        // The controller does not push position updates; poll while something plays.
        viewModelScope.launch {
            while (true) {
                controller?.let { c ->
                    if (c.isPlaying) _player.update { it.copy(positionMs = c.currentPosition, durationMs = c.duration.coerceAtLeast(0)) }
                }
                delay(250)
            }
        }
    }

    fun loadLibrary() {
        viewModelScope.launch {
            val songs = MusicLibrary.loadSongs(getApplication())
            _library.value = LibraryUi(
                loading = false,
                songs = songs,
                albums = MusicLibrary.albums(songs),
                artists = MusicLibrary.artists(songs),
            )
        }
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
            )
        }
    }

    fun play(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        val c = controller ?: return
        if (songs.isEmpty()) return
        c.shuffleModeEnabled = shuffle
        val start = if (shuffle) songs.indices.random() else startIndex
        c.setMediaItems(songs.map { it.toMediaItem() }, start, 0)
        c.prepare()
        c.play()
    }

    fun playNext(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(song))
        c.addMediaItem(c.currentMediaItemIndex + 1, song.toMediaItem())
    }

    fun addToQueue(song: Song) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(listOf(song))
        c.addMediaItem(song.toMediaItem())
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

    fun skipToQueueItem(index: Int) {
        controller?.run { seekToDefaultPosition(index); play() }
    }

    fun removeFromQueue(index: Int) { controller?.removeMediaItem(index) }

    fun moveInQueue(from: Int, to: Int) { controller?.moveMediaItem(from, to) }

    fun setSleepTimer(minutes: Int) {
        controller?.sendCustomCommand(
            SessionCommand(PlaybackService.COMMAND_SLEEP, android.os.Bundle.EMPTY),
            bundleOf(PlaybackService.ARG_MINUTES to minutes),
        )
    }

    fun sleepMinutesLeft(): Int {
        val at = _player.value.sleepAt
        if (at == 0L) return 0
        return (((at - SystemClock.elapsedRealtime()) / 60_000) + 1).toInt().coerceAtLeast(0)
    }

    override fun onCleared() {
        controller?.removeListener(listener)
        controller?.release()
        super.onCleared()
    }
}
