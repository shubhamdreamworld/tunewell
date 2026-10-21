package app.tunewell.online

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import app.tunewell.DownloadEntity
import app.tunewell.PlaybackBus
import app.tunewell.TunewellDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

data class DownloadProgress(val status: Int, val done: Long, val total: Long) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    val running get() = status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_PAUSED
}

/**
 * Downloads go through Android's DownloadManager into the shared Music/Tunewell/<source>/
 * folder. Files there belong to the phone, not the app: they stay after Tunewell is
 * uninstalled and other players see them too.
 */
object Downloader {
    const val FOLDER = "Tunewell"
    val folderPath: String get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), FOLDER).path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun dm(context: Context) = context.getSystemService(DownloadManager::class.java)

    fun fileName(track: OnlineTrack): String {
        val base = "${track.artist} - ${track.title}"
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ")
            .replace(Regex("\\s+"), " ").trim().take(120)
        return "$base.${track.ext}"
    }

    fun enqueue(context: Context, track: OnlineTrack, wifiOnly: Boolean): Long {
        val url = track.fileUrl ?: error("No file to download")
        val relative = "$FOLDER/${track.source.title}/${fileName(track)}"
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(track.title)
            .setDescription("${track.artist} · ${track.source.title}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MUSIC, relative)
            .setAllowedOverMetered(!wifiOnly)
            .setAllowedOverRoaming(!wifiOnly)
            .addRequestHeader("User-Agent", USER_AGENT)
        mimeFor(track.ext)?.let(request::setMimeType)
        track.headers.forEach { (k, v) -> request.addRequestHeader(k, v) }
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 29) request.allowScanningByMediaScanner()
        val id = dm(context).enqueue(request)
        scope.launch {
            TunewellDb.get(context).dao().insertDownload(
                DownloadEntity(
                    downloadId = id, trackKey = track.key, source = track.source.title, title = track.title,
                    artist = track.artist, license = track.license, licenseUrl = track.licenseUrl, pageUrl = track.pageUrl,
                    fileName = "${Environment.DIRECTORY_MUSIC}/$relative", createdAt = System.currentTimeMillis(),
                    status = DownloadManager.STATUS_PENDING,
                ),
            )
        }
        return id
    }

    fun progress(context: Context, ids: Collection<Long>): Map<Long, DownloadProgress> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Long, DownloadProgress>()
        runCatching {
            dm(context).query(DownloadManager.Query().setFilterById(*ids.toLongArray()))?.use { c ->
                val idCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                val st = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                val done = c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val total = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                while (c.moveToNext()) out[c.getLong(idCol)] = DownloadProgress(c.getInt(st), c.getLong(done), c.getLong(total))
            }
        }
        return out
    }

    fun cancel(context: Context, id: Long) {
        runCatching { dm(context).remove(id) }
        scope.launch { TunewellDb.get(context).dao().deleteDownload(id) }
    }

    private fun mimeFor(ext: String) = when (ext) {
        "mp3" -> "audio/mpeg"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "m4a", "mp4" -> "audio/mp4"
        "wav" -> "audio/wav"
        else -> null
    }

    /** Called when DownloadManager finishes a file. */
    internal fun onComplete(context: Context, id: Long) {
        scope.launch {
            val dao = TunewellDb.get(context).dao()
            var status = DownloadManager.STATUS_FAILED
            var localUri: String? = null
            dm(context).query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    localUri = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                }
            }
            val row = dao.download(id) ?: return@launch
            dao.updateDownloadStatus(id, status)
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                // Make sure the library sees it right away (needed on Android 9 and older).
                localUri?.let { Uri.parse(it).path }?.let { MediaScannerConnection.scanFile(context, arrayOf(it), null, null) }
                PlaybackBus.messages.tryEmit("Downloaded “${row.title}” to Music/$FOLDER")
            } else {
                PlaybackBus.messages.tryEmit("Download failed: “${row.title}”. Check your connection and try again.")
            }
        }
    }
}

class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
        if (id >= 0) Downloader.onComplete(context.applicationContext, id)
    }
}
