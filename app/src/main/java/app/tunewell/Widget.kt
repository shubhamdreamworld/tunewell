package app.tunewell

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.media3.common.Player
import androidx.media3.session.MediaButtonReceiver
import app.tunewell.ui.loadArt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 4x1 home-screen player. Buttons go through MediaButtonReceiver, so they also wake a stopped service. */
class TunewellWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        WidgetUpdater.render(context, null, null, null, false)
    }
}

object WidgetUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var artJob: Job? = null
    private var lastKey: String? = null

    fun update(context: Context, player: Player) {
        val item = player.currentMediaItem
        val title = item?.mediaMetadata?.title?.toString()
        val artist = item?.mediaMetadata?.artist?.toString()
        val key = "${item?.mediaId}|${player.isPlaying}"
        if (key == lastKey) return
        lastKey = key
        render(context, title, artist, null, player.isPlaying)
        val extras = item?.mediaMetadata?.extras ?: return
        val albumId = if (extras.containsKey(EXTRA_ART_KEY)) extras.getLong(EXTRA_ART_KEY) else extras.getLong(EXTRA_ALBUM_ID, -1L)
        val songUri = item.mediaId.toLongOrNull()?.let { Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, it.toString()) }
        val playing = player.isPlaying
        artJob?.cancel()
        artJob = scope.launch {
            val art = loadArt(context, albumId, songUri, big = false)
            if (art != null) render(context, title, artist, art, playing)
        }
    }

    fun render(context: Context, title: String?, artist: String?, art: android.graphics.Bitmap?, playing: Boolean) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, TunewellWidget::class.java))
        if (ids.isEmpty()) return
        val views = RemoteViews(context.packageName, R.layout.widget_player).apply {
            setTextViewText(R.id.widget_title, title ?: "Tunewell")
            setTextViewText(R.id.widget_artist, artist ?: "Tap play to resume")
            if (art != null) setImageViewBitmap(R.id.widget_art, art) else setImageViewResource(R.id.widget_art, R.drawable.ic_launcher_fg)
            setImageViewResource(R.id.widget_play, if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            setOnClickPendingIntent(R.id.widget_play, mediaButton(context, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            setOnClickPendingIntent(R.id.widget_next, mediaButton(context, KeyEvent.KEYCODE_MEDIA_NEXT))
            setOnClickPendingIntent(R.id.widget_prev, mediaButton(context, KeyEvent.KEYCODE_MEDIA_PREVIOUS))
            setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context, 1, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        manager.updateAppWidget(ids, views)
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun mediaButton(context: Context, keyCode: Int): PendingIntent {
        val intent = Intent(Intent.ACTION_MEDIA_BUTTON)
            .setClass(context, MediaButtonReceiver::class.java)
            .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        return PendingIntent.getBroadcast(context, keyCode, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
