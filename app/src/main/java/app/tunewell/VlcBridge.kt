package app.tunewell

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import kotlin.math.abs

/**
 * Plays the formats Media3 cannot open (WMA, APE, WavPack, DSD, AIFF...) with LibVLC while
 * keeping ExoPlayer in charge of everything else.
 *
 * For such an item ExoPlayer "plays" silence of the same length, so the queue, shuffle,
 * notification, lock screen, audio focus and seek bar all keep working unchanged; this
 * bridge mirrors play/pause/seek/speed onto a LibVLC player and lets VLC's clock lead.
 * LibVLC (~25 MB of native code) is only loaded the first time such a file plays.
 */
@OptIn(UnstableApi::class)
class VlcBridge(private val context: Context) {

    private var libVlc: LibVLC? = null
    private var vlcPlayer: MediaPlayer? = null
    private var currentKey: String? = null
    private var pfd: ParcelFileDescriptor? = null
    private lateinit var exo: ExoPlayer
    private val main = Handler(Looper.getMainLooper())
    private var ignoreSeek = false

    private fun lib(): LibVLC = libVlc ?: LibVLC(context, arrayListOf("--no-video", "--audio-time-stretch", "--no-stats")).also { libVlc = it }

    fun mediaSourceFactory(): MediaSource.Factory {
        // Streaming from the Discover tab: a real user agent and redirects across http/https.
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setUserAgent(app.tunewell.online.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(20_000)
        // Streamed songs are kept in a disk cache, so replaying one costs no data. Only the
        // remote (http) part is cached: DefaultDataSource still reads local files directly.
        val cached = androidx.media3.datasource.cache.CacheDataSource.Factory()
            .setCache(StreamCache.get(context))
            .setUpstreamDataSourceFactory(http)
            .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val default = DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, cached))
        return object : MediaSource.Factory {
            override fun setDrmSessionManagerProvider(p: DrmSessionManagerProvider) = apply { default.setDrmSessionManagerProvider(p) }
            override fun setLoadErrorHandlingPolicy(p: LoadErrorHandlingPolicy) = apply { default.setLoadErrorHandlingPolicy(p) }
            override fun getSupportedTypes(): IntArray = default.supportedTypes
            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                if (!needsVlc(mediaItem)) return default.createMediaSource(mediaItem)
                var durMs = mediaItem.mediaMetadata.durationMs ?: 0
                if (durMs <= 0) durMs = 60 * 60_000L // corrected by fixLength() once VLC opens the file
                val silence = SilenceMediaSource.Factory().setDurationUs(Util.msToUs(durMs)).createMediaSource()
                return ItemSource(silence, mediaItem)
            }
        }
    }

    fun needsVlc(item: MediaItem?): Boolean = item?.mediaMetadata?.extras?.getBoolean(EXTRA_NEEDS_VLC) == true

    fun attach(player: ExoPlayer) {
        exo = player
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED)) sync()
            }

            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK && !ignoreSeek) {
                    vlcPlayer?.takeIf { currentKey != null }?.time = exo.currentPosition
                }
                ignoreSeek = false
            }

            override fun onPlaybackParametersChanged(p: PlaybackParameters) {
                vlcPlayer?.rate = p.speed
            }

            override fun onVolumeChanged(volume: Float) {
                vlcPlayer?.volume = (volume * 100).toInt()
            }
        })
        main.post(driftCheck)
    }

    private fun sync() {
        val item = exo.currentMediaItem
        if (!needsVlc(item)) {
            stopVlc()
            return
        }
        val key = item!!.mediaId + "@" + exo.currentMediaItemIndex
        if (key != currentKey) {
            stopVlc()
            val uri: Uri = item.localConfiguration?.uri ?: return
            val fd = runCatching { context.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
            if (fd == null) {
                PlaybackBus.messages.tryEmit("Couldn't open “${item.mediaMetadata.title}”.")
                return
            }
            pfd = fd
            val mp = vlcPlayer ?: MediaPlayer(lib()).also { vlcPlayer = it; it.setEventListener(::onVlcEvent) }
            Media(lib(), fd.fileDescriptor).also { m ->
                mp.media = m
                m.release()
            }
            mp.rate = exo.playbackParameters.speed
            mp.volume = (exo.volume * 100).toInt()
            currentKey = key
            mp.play()
            if (exo.currentPosition > 1000) mp.time = exo.currentPosition
            if (!exo.playWhenReady) mp.pause()
        } else {
            val mp = vlcPlayer ?: return
            if (exo.isPlaying && !mp.isPlaying) mp.play()
            if (!exo.playWhenReady && mp.isPlaying) mp.pause()
        }
    }

    private fun onVlcEvent(e: MediaPlayer.Event) {
        main.post {
            when (e.type) {
                MediaPlayer.Event.LengthChanged -> fixLength(e.lengthChanged)
                MediaPlayer.Event.EndReached -> {
                    if (currentKey == null) return@post
                    currentKey = null
                    when {
                        exo.repeatMode == Player.REPEAT_MODE_ONE -> exo.seekTo(0)
                        exo.hasNextMediaItem() -> exo.seekToNextMediaItem()
                        else -> { exo.pause(); exo.seekTo(0) }
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    PlaybackBus.messages.tryEmit("Couldn't play “${exo.currentMediaItem?.mediaMetadata?.title}”. Skipped.")
                    currentKey = null
                    if (exo.hasNextMediaItem()) exo.seekToNextMediaItem() else exo.pause()
                }
            }
        }
    }

    /**
     * MediaStore reports 0 ms for most of these formats, so the silent stand-in starts an
     * hour long; once VLC knows the real length, swap in a correctly sized one in place.
     */
    private fun fixLength(len: Long) {
        val cur = exo.currentMediaItem ?: return
        if (currentKey == null || len <= 0 || exo.duration <= 0 || abs(len - exo.duration) < 2000) return
        android.util.Log.i("VlcBridge", "length ${exo.duration} -> $len for ${cur.mediaMetadata.title}")
        val idx = exo.currentMediaItemIndex
        val pos = vlcPlayer?.time ?: 0
        val fixed = cur.buildUpon().setMediaMetadata(cur.mediaMetadata.buildUpon().setDurationMs(len).build()).build()
        ignoreSeek = true
        exo.replaceMediaItem(idx, fixed)
        exo.seekTo(idx, pos.coerceAtLeast(0))
    }

    /** VLC's clock leads; nudge ExoPlayer's silent timeline to match it. */
    private val driftCheck = object : Runnable {
        override fun run() {
            val mp = vlcPlayer
            if (currentKey != null && mp != null) fixLength(mp.length)
            if (currentKey != null && mp != null && mp.isPlaying && exo.isPlaying) {
                val drift = mp.time - exo.currentPosition
                if (abs(drift) > 800 && mp.time > 0) {
                    ignoreSeek = true
                    exo.seekTo(mp.time.coerceAtMost((exo.duration - 500).coerceAtLeast(0)))
                }
            }
            main.postDelayed(this, 2000)
        }
    }

    private fun stopVlc() {
        if (currentKey == null) return
        currentKey = null
        runCatching { vlcPlayer?.stop() }
        runCatching { pfd?.close() }
        pfd = null
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        stopVlc()
        runCatching { vlcPlayer?.release() }
        runCatching { libVlc?.release() }
    }

    /** Silence source that reports the real song as its media item. */
    private class ItemSource(child: MediaSource, private val item: MediaItem) : WrappingMediaSource(child) {
        override fun getMediaItem(): MediaItem = item
        // A new length needs a new silence source, so never update this one in place.
        override fun canUpdateMediaItem(mediaItem: MediaItem): Boolean = false
        override fun onChildSourceInfoRefreshed(newTimeline: Timeline) {
            refreshSourceInfo(object : ForwardingTimeline(newTimeline) {
                override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
                    super.getWindow(windowIndex, window, defaultPositionProjectionUs)
                    window.mediaItem = item
                    return window
                }
            })
        }
    }
}
