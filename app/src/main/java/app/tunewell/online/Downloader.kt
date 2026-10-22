package app.tunewell.online

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.tunewell.DownloadEntity
import app.tunewell.PlaybackBus
import app.tunewell.TunewellDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class DownloadProgress(val status: Int, val done: Long, val total: Long, val speedBps: Long = 0) {
    val fraction: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
    val running get() = status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING || status == DownloadManager.STATUS_PAUSED
}

/**
 * Songs download with Tunewell's own engine ([DownloadWorker] + [SegmentedHttp]): several
 * connections per file, three files at a time, automatic resume. Finished files go to the
 * shared Music/Tunewell/<source>/ folder, which belongs to the phone and stays after Tunewell
 * is uninstalled. Downloads started by version 0.3.x (Android's DownloadManager) still show.
 */
object Downloader {
    const val FOLDER = "Tunewell"

    @Suppress("DEPRECATION")
    val folderPath: String get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), FOLDER).path

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val nextId = AtomicLong(System.currentTimeMillis() * 10)
    /** Ids from the new engine are far larger than DownloadManager's small counters. */
    private const val ENGINE_ID_MIN = 1_000_000_000_000L

    private val live = MutableStateFlow<Map<Long, DownloadProgress>>(emptyMap())
    val liveProgress: StateFlow<Map<Long, DownloadProgress>> = live.asStateFlow()

    internal fun publish(id: Long, p: DownloadProgress) = live.update { it + (id to p) }

    fun fileName(track: OnlineTrack): String {
        // Skip the artist when the title already starts with it ("Beethoven - Beethoven - ...").
        val base = (if (track.title.startsWith(track.artist, ignoreCase = true)) track.title else "${track.artist} - ${track.title}")
            .replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), " ")
            .replace(Regex("\\s+"), " ").trim().take(120)
        return "$base.${track.ext}"
    }

    fun enqueue(context: Context, track: OnlineTrack, wifiOnly: Boolean): Long {
        val url = track.fileUrl ?: error("No file to download")
        val id = nextId.incrementAndGet()
        val app = context.applicationContext
        scope.launch {
            TunewellDb.get(app).dao().insertDownload(
                DownloadEntity(
                    downloadId = id, trackKey = track.key, source = track.source.title, title = track.title,
                    artist = track.artist, license = track.license, licenseUrl = track.licenseUrl, pageUrl = track.pageUrl,
                    fileName = "${Environment.DIRECTORY_MUSIC}/$FOLDER/${track.source.title}/${fileName(track)}",
                    createdAt = System.currentTimeMillis(), status = DownloadManager.STATUS_PENDING, url = url,
                ),
            )
            publish(id, DownloadProgress(DownloadManager.STATUS_PENDING, 0, -1))
            schedule(app, id, wifiOnly)
        }
        return id
    }

    private fun schedule(context: Context, id: Long, wifiOnly: Boolean) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_ID to id))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag("download")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("dl-$id", ExistingWorkPolicy.KEEP, request)
    }

    /** Try a failed download again. */
    fun retry(context: Context, row: DownloadEntity, wifiOnly: Boolean) {
        if (row.url == null) return
        scope.launch {
            TunewellDb.get(context).dao().updateDownloadStatus(row.downloadId, DownloadManager.STATUS_PENDING)
            publish(row.downloadId, DownloadProgress(DownloadManager.STATUS_PENDING, 0, -1))
            WorkManager.getInstance(context).cancelUniqueWork("dl-${row.downloadId}")
            schedule(context.applicationContext, row.downloadId, wifiOnly)
        }
    }

    fun progress(context: Context, ids: Collection<Long>): Map<Long, DownloadProgress> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Long, DownloadProgress>()
        val (engine, legacy) = ids.partition { it >= ENGINE_ID_MIN }
        engine.forEach { id -> live.value[id]?.let { out[id] = it } }
        if (legacy.isNotEmpty()) runCatching {
            context.getSystemService(DownloadManager::class.java).query(DownloadManager.Query().setFilterById(*legacy.toLongArray()))?.use { c ->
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
        if (id >= ENGINE_ID_MIN) {
            WorkManager.getInstance(context).cancelUniqueWork("dl-$id")
            DownloadWorker.partFile(context, id).let { it.delete(); File(it.path + ".json").delete() }
        } else {
            runCatching { context.getSystemService(DownloadManager::class.java).remove(id) }
        }
        live.update { it - id }
        scope.launch { TunewellDb.get(context).dao().deleteDownload(id) }
    }

    fun mimeFor(ext: String) = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "ogg", "oga" -> "audio/ogg"
        "opus" -> "audio/opus"
        "flac" -> "audio/flac"
        "m4a", "mp4" -> "audio/mp4"
        "wav" -> "audio/wav"
        else -> null
    }

    /** Called when a DownloadManager download (from version 0.3.x) finishes. */
    internal fun onLegacyComplete(context: Context, id: Long) {
        scope.launch {
            val dao = TunewellDb.get(context).dao()
            var status = DownloadManager.STATUS_FAILED
            var localUri: String? = null
            context.getSystemService(DownloadManager::class.java).query(DownloadManager.Query().setFilterById(id))?.use { c ->
                if (c.moveToFirst()) {
                    status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                    localUri = c.getString(c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
                }
            }
            val row = dao.download(id) ?: return@launch
            dao.updateDownloadStatus(id, status)
            if (status == DownloadManager.STATUS_SUCCESSFUL) {
                localUri?.let { Uri.parse(it).path }?.let { MediaScannerConnection.scanFile(context, arrayOf(it), null, null) }
                PlaybackBus.messages.tryEmit("Downloaded “${row.title}” to Music/$FOLDER")
            }
        }
    }
}

class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
        if (id >= 0) Downloader.onLegacyComplete(context.applicationContext, id)
    }
}
