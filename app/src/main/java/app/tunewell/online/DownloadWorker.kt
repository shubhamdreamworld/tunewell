package app.tunewell.online

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.tunewell.DownloadEntity
import app.tunewell.MainActivity
import app.tunewell.PlaybackBus
import app.tunewell.TunewellDb
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

/**
 * Downloads one song (WorkManager job). WorkManager restarts it after a dropped connection,
 * a reboot or the app being killed, and holds it until Wi-Fi when "Wi-Fi only" is on.
 * At most three songs download at once; each one may use several connections.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val id = inputData.getLong(KEY_ID, -1)
    private val dao = TunewellDb.get(context).dao()
    private var lastNotify = 0L

    override suspend fun getForegroundInfo(): ForegroundInfo =
        foregroundInfo(dao.download(id)?.title ?: "Song", null)

    override suspend fun doWork(): Result {
        val row = dao.download(id) ?: return Result.success() // cancelled meanwhile
        val url = row.url ?: return Result.failure()
        // Hosts that allow only one connection also get only one file at a time.
        val hostSlot = if (SegmentedHttp.connectionsFor(url) == 1) singleHostSlot else null
        return slots.withPermit { (hostSlot ?: unlimited).withPermit {
            try {
                runCatching { setForeground(foregroundInfo(row.title, null)) }
                dao.updateDownloadStatus(id, DownloadManager.STATUS_RUNNING)
                val part = partFile(applicationContext, id)
                SegmentedHttp.download(url, part) { done, total, speed ->
                    Downloader.publish(id, DownloadProgress(DownloadManager.STATUS_RUNNING, done, total, speed))
                    val now = System.currentTimeMillis()
                    if (now - lastNotify > 1000) {
                        lastNotify = now
                        runCatching { notificationManager().notify(notificationId(id), notification(row.title, DownloadProgress(DownloadManager.STATUS_RUNNING, done, total, speed))) }
                    }
                }
                val saved = moveToMusic(applicationContext, part, row)
                dao.updateDownloadFile(id, saved)
                dao.updateDownloadStatus(id, DownloadManager.STATUS_SUCCESSFUL)
                Downloader.publish(id, DownloadProgress(DownloadManager.STATUS_SUCCESSFUL, part.length(), part.length(), 0))
                part.delete()
                PlaybackBus.messages.tryEmit("Downloaded “${row.title}” to Music/${Downloader.FOLDER}")
                Result.success()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (runAttemptCount < 4) {
                    dao.updateDownloadStatus(id, DownloadManager.STATUS_PAUSED)
                    Downloader.publish(id, DownloadProgress(DownloadManager.STATUS_PAUSED, 0, -1, 0))
                    Result.retry()
                } else {
                    dao.updateDownloadStatus(id, DownloadManager.STATUS_FAILED)
                    Downloader.publish(id, DownloadProgress(DownloadManager.STATUS_FAILED, 0, -1, 0))
                    PlaybackBus.messages.tryEmit("Download failed: “${row.title}” (${e.message ?: "network error"}). Tap it in Downloads to try again.")
                    Result.failure()
                }
            }
        } }
    }

    private fun notificationManager() = applicationContext.getSystemService(NotificationManager::class.java)

    private fun foregroundInfo(title: String, p: DownloadProgress?): ForegroundInfo {
        val n = notification(title, p)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notificationId(id), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else ForegroundInfo(notificationId(id), n)
    }

    private fun notification(title: String, p: DownloadProgress?): android.app.Notification {
        val nm = notificationManager()
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            applicationContext, 2, Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pct = if (p != null && p.total > 0) (p.done * 100 / p.total).toInt() else 0
        return NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(if (p == null) "Starting…" else "${formatSpeed(p.speedBps)} · $pct%")
            .setProgress(100, pct, p == null || p.total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
    }

    companion object {
        const val KEY_ID = "download_id"
        private const val CHANNEL = "downloads"
        /** Three songs at a time keeps each one fast instead of all of them slow. */
        private val slots = Semaphore(3)
        private val singleHostSlot = Semaphore(1)
        private val unlimited = Semaphore(Int.MAX_VALUE)

        fun notificationId(id: Long) = (id % 1_000_000).toInt() + 5000
        fun partFile(context: Context, id: Long) = File(File(context.filesDir, "downloads"), "$id.part")

        /** Moves the finished file into the shared Music/Tunewell/<source>/ folder. */
        fun moveToMusic(context: Context, part: File, row: DownloadEntity): String {
            val display = row.fileName.substringAfterLast('/')
            val relDir = "${Environment.DIRECTORY_MUSIC}/${Downloader.FOLDER}/${row.source}"
            if (Build.VERSION.SDK_INT >= 29) {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, display)
                    put(MediaStore.Audio.Media.MIME_TYPE, Downloader.mimeFor(display.substringAfterLast('.', "")) ?: "audio/mpeg")
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "$relDir/")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: error("Couldn't create the file in Music")
                try {
                    resolver.openOutputStream(uri, "w")!!.use { out -> part.inputStream().use { it.copyTo(out, 256 * 1024) } }
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }
                // MediaStore may have renamed it ("Song (1).mp3") if the name was taken.
                val name = resolver.query(uri, arrayOf(MediaStore.Audio.Media.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: display
                return "$relDir/$name"
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "${Downloader.FOLDER}/${row.source}").apply { mkdirs() }
                var target = File(dir, display)
                var n = 1
                while (target.exists()) target = File(dir, "${display.substringBeforeLast('.')} ($n).${display.substringAfterLast('.')}").also { n++ }
                part.copyTo(target)
                MediaScannerConnection.scanFile(context, arrayOf(target.path), null, null)
                return "$relDir/${target.name}"
            }
        }

        fun formatSpeed(bps: Long): String = when {
            bps <= 0 -> "Connecting…"
            bps >= 1_048_576 -> "%.1f MB/s".format(bps / 1_048_576f)
            else -> "${bps / 1024} KB/s"
        }
    }
}
