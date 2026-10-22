package app.tunewell

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class SongKind { Music, Recording, Podcast, Audiobook, Other }

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val track: Int,
    val path: String,
    val mimeType: String,
    val dateAdded: Long,
    val size: Long,
    val kind: SongKind,
    /** Album name as MediaStore has it (before any edit made in Tunewell). */
    val storeAlbum: String = album,
) {
    /** False when MediaStore invented the album from the folder name (untagged files). */
    val hasRealAlbum: Boolean get() = storeAlbum != "Unknown album" && !storeAlbum.equals(folderName, ignoreCase = true)

    /** Each singer credited on this song ("A & B" -> [A, B]), for the Artists tab. */
    val artists: List<String> by lazy { Names.splitArtists(artist) }

    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val artUri: Uri get() = albumArtUri(albumId)
    val folderPath: String get() = path.substringBeforeLast('/', "")
    val folderName: String get() = folderPath.substringAfterLast('/').ifEmpty { "Internal storage" }
    val extension: String get() = path.substringAfterLast('.', "").lowercase()
    /**
     * Which cover to show. MediaStore files untagged audio under a fake album named after its
     * folder ("Recordings", "Download"...), so only real tagged albums share artwork; loose
     * files use their own embedded picture and recordings never borrow another file's art.
     */
    val artKey: Long get() = when {
        kind == SongKind.Recording -> NO_ART
        kind == SongKind.Music && hasRealAlbum -> albumId
        else -> -id - 1
    }

    /** Formats Media3 cannot open even with FFmpeg; LibVLC plays these. */
    val needsVlc: Boolean get() = Formats.needsVlc(extension, mimeType)
}

data class Album(val id: Long, val title: String, val artist: String, val songs: List<Song>) {
    val artUri: Uri get() = albumArtUri(id)
}

data class Artist(val name: String, val songs: List<Song>, val albumCount: Int)

data class Folder(val path: String, val name: String, val songs: List<Song>)

fun albumArtUri(albumId: Long): Uri =
    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)

object Formats {
    /** Containers Media3's extractors cannot read. */
    private val vlcExtensions = setOf("wma", "asf", "ape", "wv", "dsf", "dff", "tta", "mpc", "mp+", "aif", "aiff", "aifc", "ra", "rm", "spx", "ac4", "shn", "tak", "ofr", "caf")
    private val vlcMimes = setOf("audio/x-ms-wma", "audio/x-ape", "audio/ape", "audio/x-wavpack", "audio/x-dsf", "audio/x-dff", "audio/dsd", "audio/x-aiff", "audio/aiff", "audio/x-musepack", "audio/x-tta", "audio/x-pn-realaudio")

    fun needsVlc(ext: String, mime: String?): Boolean = ext in vlcExtensions || mime?.lowercase() in vlcMimes

    /** Shown in Settings → About formats. */
    const val SUMMARY =
        "Built in: MP3, AAC, M4A, OGG Vorbis, Opus, FLAC, WAV, AMR, 3GP, WebM/MKA.\n" +
            "FFmpeg: ALAC, Dolby AC-3/E-AC-3, DTS, TrueHD, A-law/μ-law PCM, and any codec the phone lacks.\n" +
            "LibVLC: WMA, APE, WavPack, DSD (DSF/DFF), AIFF, TTA, Musepack, RealAudio, Speex, CAF."
}

/** Reads the device's audio through MediaStore, the same source Auxio and Gramophone use. */
object MusicLibrary {

    suspend fun loadSongs(context: Context, settings: SettingsState, overrides: Map<Long, TagOverrideEntity> = emptyMap()): List<Song> =
        withContext(Dispatchers.IO) {
            val cols = buildList {
                add(MediaStore.Audio.Media._ID)
                add(MediaStore.Audio.Media.TITLE)
                add(MediaStore.Audio.Media.ARTIST)
                add(MediaStore.Audio.Media.ALBUM)
                add(MediaStore.Audio.Media.ALBUM_ID)
                add(MediaStore.Audio.Media.DURATION)
                add(MediaStore.Audio.Media.TRACK)
                add(MediaStore.Audio.Media.DATA)
                add(MediaStore.Audio.Media.MIME_TYPE)
                add(MediaStore.Audio.Media.DATE_ADDED)
                add(MediaStore.Audio.Media.SIZE)
                add(MediaStore.Audio.Media.IS_MUSIC)
                add(MediaStore.Audio.Media.IS_PODCAST)
                add(MediaStore.Audio.Media.IS_RINGTONE)
                add(MediaStore.Audio.Media.IS_NOTIFICATION)
                add(MediaStore.Audio.Media.IS_ALARM)
                if (Build.VERSION.SDK_INT >= 29) add(MediaStore.Audio.Media.IS_AUDIOBOOK)
                if (Build.VERSION.SDK_INT >= 31) add(MediaStore.Audio.Media.IS_RECORDING)
            }.toTypedArray()
            val songs = ArrayList<Song>()
            val minMs = settings.minDurationSec * 1000L
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, null, null,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            )?.use { c ->
                fun idx(name: String) = c.getColumnIndex(name)
                val id = idx(MediaStore.Audio.Media._ID)
                val title = idx(MediaStore.Audio.Media.TITLE)
                val artist = idx(MediaStore.Audio.Media.ARTIST)
                val album = idx(MediaStore.Audio.Media.ALBUM)
                val albumId = idx(MediaStore.Audio.Media.ALBUM_ID)
                val duration = idx(MediaStore.Audio.Media.DURATION)
                val track = idx(MediaStore.Audio.Media.TRACK)
                val data = idx(MediaStore.Audio.Media.DATA)
                val mime = idx(MediaStore.Audio.Media.MIME_TYPE)
                val added = idx(MediaStore.Audio.Media.DATE_ADDED)
                val size = idx(MediaStore.Audio.Media.SIZE)
                val isMusic = idx(MediaStore.Audio.Media.IS_MUSIC)
                val isPodcast = idx(MediaStore.Audio.Media.IS_PODCAST)
                val isRingtone = idx(MediaStore.Audio.Media.IS_RINGTONE)
                val isNotification = idx(MediaStore.Audio.Media.IS_NOTIFICATION)
                val isAlarm = idx(MediaStore.Audio.Media.IS_ALARM)
                val isBook = idx("is_audiobook")
                val isRecording = idx("is_recording")
                fun flag(i: Int) = i >= 0 && c.getInt(i) != 0

                while (c.moveToNext()) {
                    if (flag(isRingtone) || flag(isNotification) || flag(isAlarm)) continue
                    val path = c.getString(data).orEmpty()
                    val mimeType = c.getString(mime).orEmpty()
                    val ext = path.substringAfterLast('.', "").lowercase()
                    val dur = c.getLong(duration)
                    // MediaStore cannot read the length of WMA/APE/DSD files, so they report 0.
                    if (dur < minMs && !(dur == 0L && Formats.needsVlc(ext, mimeType))) continue
                    val folder = path.substringBeforeLast('/', "")
                    if (settings.blockedFolders.any { folder == it || folder.startsWith("$it/") }) continue

                    val lowerPath = path.lowercase()
                    val kind = when {
                        flag(isRecording) || "/recordings/" in lowerPath || "/call" in lowerPath ||
                            "voice notes" in lowerPath || "whatsapp voice" in lowerPath || ext == "amr" -> SongKind.Recording
                        flag(isPodcast) || "/podcasts/" in lowerPath -> SongKind.Podcast
                        flag(isBook) || "/audiobooks/" in lowerPath -> SongKind.Audiobook
                        flag(isMusic) -> SongKind.Music
                        else -> SongKind.Other
                    }
                    if (!settings.includeVoice && kind != SongKind.Music) continue

                    val songId = c.getLong(id)
                    val o = overrides[songId]
                    songs += Song(
                        id = songId,
                        title = o?.title ?: cleanTitle(c.getString(title)?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/').substringBeforeLast('.')),
                        artist = o?.artist ?: Names.cleanArtist(c.getString(artist)),
                        album = o?.album ?: c.getString(album)?.takeIf { it.isNotBlank() } ?: "Unknown album",
                        storeAlbum = c.getString(album)?.takeIf { it.isNotBlank() } ?: "Unknown album",
                        albumId = c.getLong(albumId),
                        durationMs = dur,
                        // MediaStore packs disc number into the thousands: 2005 = disc 2, track 5.
                        track = c.getInt(track),
                        path = path,
                        mimeType = mimeType,
                        dateAdded = c.getLong(added),
                        size = if (size >= 0) c.getLong(size) else 0,
                        kind = kind,
                    )
                }
            }
            songs.sortWith(Names.comparator { it.title })
            songs
        }

    /** Untagged files fall back to the file name; drop a leading "001." / "01 - " track prefix. */
    private val trackPrefix = Regex("""^\d{1,3}\s*[.\-_)]\s*""")
    /** Label catalogue codes some stores append, e.g. "Song_INH100018630" or "Song - INH109635280". */
    private val catalogueCode = Regex("""[\s_\-]+[A-Z]{3}\d{6,}$""")
    private fun cleanTitle(raw: String) = raw.replaceFirst(trackPrefix, "").replace(catalogueCode, "").replace('_', ' ').trim().ifBlank { raw }

    fun albums(songs: List<Song>): List<Album> =
        songs.filter { it.kind == SongKind.Music || it.kind == SongKind.Other }
            // Real tagged albums group by MediaStore id; untagged files (whose MediaStore "album" is
            // just the folder) group by the album name found or typed in Tunewell, if any.
            .groupBy { s -> if (s.hasRealAlbum) s.albumId else -(("name:" + s.album.lowercase()).hashCode().toLong() and 0xffffffffL) - 1 }
            .map { (id, list) ->
                val sorted = list.sortedWith(compareBy<Song> { it.track }.then(Names.comparator { it.title }))
                val artist = sorted.flatMap { it.artists }.distinctBy { it.lowercase() }.let { names ->
                    if (names.size <= 2) names.joinToString(" & ") else "Various artists"
                }
                Album(id, sorted.first().album, artist, sorted)
            }.sortedWith(Names.comparator { it.title })

    /**
     * One entry per singer. A song credited to "A & B" appears under both A and B, so each
     * singer's page lists all of their songs.
     */
    fun artists(songs: List<Song>): List<Artist> {
        val byKey = LinkedHashMap<String, MutableList<Song>>()
        val display = HashMap<String, String>()
        for (s in songs) {
            if (s.kind != SongKind.Music && s.kind != SongKind.Other) continue
            for (name in s.artists) {
                val key = Names.key(name)
                byKey.getOrPut(key) { mutableListOf() }.add(s)
                display.putIfAbsent(key, name)
            }
        }
        return byKey.map { (key, list) ->
            Artist(display[key]!!, list.sortedWith(Names.comparator { it.title }), list.map { it.albumId }.distinct().size)
        }.sortedWith(Names.comparator { it.name })
    }

    fun folders(songs: List<Song>): List<Folder> =
        songs.groupBy { it.folderPath }.map { (path, list) ->
            Folder(path, list.first().folderName, list.sortedWith(Names.comparator { it.path.substringAfterLast('/') }))
        }.sortedWith(Names.comparator { it.name })

    suspend fun songsById(context: Context, ids: List<Long>): List<Song> {
        val all = loadSongs(context, Settings.get(context).value.copy(minDurationSec = 0, includeVoice = true, blockedFolders = emptySet()))
        val byId = all.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }
}

const val EXTRA_ALBUM_ID = "album_id"
const val EXTRA_ART_KEY = "art_key"
/** Art key for files that must show the generic placeholder (call and voice recordings). */
const val NO_ART = Long.MIN_VALUE
const val EXTRA_NEEDS_VLC = "needs_vlc"
const val EXTRA_PATH = "path"

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setMimeType(mimeType.ifEmpty { null })
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(if (artKey == albumId) artUri else null)
            .setDurationMs(durationMs)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(
                when (kind) {
                    SongKind.Podcast -> MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE
                    SongKind.Audiobook -> MediaMetadata.MEDIA_TYPE_AUDIO_BOOK_CHAPTER
                    else -> MediaMetadata.MEDIA_TYPE_MUSIC
                },
            )
            .setExtras(bundleOf(EXTRA_ALBUM_ID to albumId, EXTRA_ART_KEY to artKey, EXTRA_NEEDS_VLC to needsVlc, EXTRA_PATH to path))
            .build(),
    )
    .build()

fun audioPermission(): String =
    if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
    else android.Manifest.permission.READ_EXTERNAL_STORAGE
