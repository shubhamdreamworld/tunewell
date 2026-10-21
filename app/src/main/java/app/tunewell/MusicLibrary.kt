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

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val track: Int,
    val folder: String,
    val dateAdded: Long,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val artUri: Uri get() = albumArtUri(albumId)
}

data class Album(val id: Long, val title: String, val artist: String, val songs: List<Song>) {
    val artUri: Uri get() = albumArtUri(id)
}

data class Artist(val name: String, val songs: List<Song>, val albumCount: Int)

fun albumArtUri(albumId: Long): Uri =
    ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId)

/** Reads the device's music through MediaStore, the same source Auxio and Gramophone use. */
object MusicLibrary {

    /** Clips shorter than this are ringtones, voice notes and app sounds, not music. */
    private const val MIN_DURATION_MS = 30_000L

    suspend fun loadSongs(context: Context): List<Song> = withContext(Dispatchers.IO) {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val songs = ArrayList<Song>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection,
            arrayOf(MIN_DURATION_MS.toString()), "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val track = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val data = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val added = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            while (c.moveToNext()) {
                val path = c.getString(data).orEmpty()
                songs += Song(
                    id = c.getLong(id),
                    title = cleanTitle(c.getString(title)?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/')),
                    artist = c.getString(artist)?.takeUnless { it.isBlank() || it == "<unknown>" } ?: "Unknown artist",
                    album = c.getString(album)?.takeIf { it.isNotBlank() } ?: "Unknown album",
                    albumId = c.getLong(albumId),
                    durationMs = c.getLong(duration),
                    // MediaStore packs disc number into the thousands: 2005 = disc 2, track 5.
                    track = c.getInt(track),
                    folder = path.substringBeforeLast('/', "").substringAfterLast('/'),
                    dateAdded = c.getLong(added),
                )
            }
        }
        songs
    }

    /** Untagged files fall back to the file name; drop a leading "001." / "01 - " track prefix. */
    private val trackPrefix = Regex("""^\d{1,3}\s*[.\-_)]\s*""")
    private fun cleanTitle(raw: String) = raw.replaceFirst(trackPrefix, "").ifBlank { raw }

    fun albums(songs: List<Song>): List<Album> =
        songs.groupBy { it.albumId }.map { (id, list) ->
            val sorted = list.sortedWith(compareBy({ it.track }, { it.title.lowercase() }))
            val artist = sorted.map { it.artist }.distinct().singleOrNull() ?: "Various artists"
            Album(id, sorted.first().album, artist, sorted)
        }.sortedBy { it.title.lowercase() }

    fun artists(songs: List<Song>): List<Artist> =
        songs.groupBy { it.artist }.map { (name, list) ->
            Artist(name, list.sortedBy { it.title.lowercase() }, list.map { it.albumId }.distinct().size)
        }.sortedBy { it.name.lowercase() }

    suspend fun songsById(context: Context, ids: List<Long>): List<Song> {
        val byId = loadSongs(context).associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }
}

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(id.toString())
    .setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artUri)
            .setDurationMs(durationMs)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(bundleOf(EXTRA_ALBUM_ID to albumId))
            .build(),
    )
    .build()

const val EXTRA_ALBUM_ID = "album_id"

fun audioPermission(): String =
    if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_AUDIO
    else android.Manifest.permission.READ_EXTERNAL_STORAGE
