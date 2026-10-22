package app.tunewell

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "playlist_songs", primaryKeys = ["playlistId", "position"])
data class PlaylistSongEntity(val playlistId: Long, val position: Int, val songId: Long)

@Entity(tableName = "favorites")
data class FavoriteEntity(@PrimaryKey val songId: Long, val addedAt: Long = System.currentTimeMillis())

@Entity(tableName = "plays")
data class PlayEntity(@PrimaryKey val songId: Long, val count: Int, val lastPlayed: Long)

/** Info the user corrected inside Tunewell; the file itself is left untouched. */
@Entity(tableName = "tag_overrides")
data class TagOverrideEntity(
    @PrimaryKey val songId: Long,
    val title: String?,
    val artist: String?,
    val album: String?,
)

/** A song fetched from a free online source; kept for credits (licence, artist, link). */
@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val downloadId: Long,
    val trackKey: String,
    val source: String,
    val title: String,
    val artist: String,
    val license: String,
    val licenseUrl: String?,
    val pageUrl: String?,
    val fileName: String,
    val createdAt: Long,
    val status: Int,
    /** Where the file comes from; lets an interrupted download resume (added in DB v3). */
    val url: String? = null,
)

@Dao
interface MusicDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun downloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE downloadId = :id")
    suspend fun download(id: Long): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownload(d: DownloadEntity)

    @Query("UPDATE downloads SET status = :status WHERE downloadId = :id")
    suspend fun updateDownloadStatus(id: Long, status: Int)

    @Query("UPDATE downloads SET fileName = :fileName WHERE downloadId = :id")
    suspend fun updateDownloadFile(id: Long, fileName: String)

    @Query("SELECT * FROM downloads WHERE status IN (1, 2, 4) AND url IS NOT NULL")
    suspend fun unfinishedDownloads(): List<DownloadEntity>

    @Query("DELETE FROM downloads WHERE downloadId = :id")
    suspend fun deleteDownload(id: Long)

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    fun playlists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    suspend fun playlistsOnce(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_songs ORDER BY playlistId, position")
    fun playlistSongs(): Flow<List<PlaylistSongEntity>>

    @Query("SELECT songId FROM playlist_songs WHERE playlistId = :id ORDER BY position")
    suspend fun songIds(id: Long): List<Long>

    @Insert
    suspend fun insertPlaylist(p: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylistRow(id: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :id")
    suspend fun clearPlaylist(id: Long)

    @Insert
    suspend fun insertSongs(rows: List<PlaylistSongEntity>)

    @Transaction
    suspend fun setPlaylistSongs(id: Long, songIds: List<Long>) {
        clearPlaylist(id)
        insertSongs(songIds.mapIndexed { i, s -> PlaylistSongEntity(id, i, s) })
    }

    @Transaction
    suspend fun appendToPlaylist(id: Long, ids: List<Long>) {
        val existing = songIds(id)
        setPlaylistSongs(id, existing + ids.filterNot { it in existing })
    }

    @Transaction
    suspend fun deletePlaylist(id: Long) {
        clearPlaylist(id)
        deletePlaylistRow(id)
    }

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun favorites(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun favoritesOnce(): List<FavoriteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(f: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE songId = :id")
    suspend fun removeFavorite(id: Long)

    @Query("SELECT * FROM plays")
    fun plays(): Flow<List<PlayEntity>>

    @Query("SELECT * FROM plays WHERE songId = :id")
    suspend fun play(id: Long): PlayEntity?

    @Upsert
    suspend fun upsertPlay(p: PlayEntity)

    @Transaction
    suspend fun recordPlay(id: Long) {
        val now = System.currentTimeMillis()
        upsertPlay(PlayEntity(id, (play(id)?.count ?: 0) + 1, now))
    }

    @Query("SELECT * FROM tag_overrides")
    fun overrides(): Flow<List<TagOverrideEntity>>

    @Query("SELECT * FROM tag_overrides")
    suspend fun overridesOnce(): List<TagOverrideEntity>

    @Upsert
    suspend fun upsertOverride(o: TagOverrideEntity)

    @Query("DELETE FROM tag_overrides WHERE songId = :id")
    suspend fun removeOverride(id: Long)
}

@Database(
    entities = [PlaylistEntity::class, PlaylistSongEntity::class, FavoriteEntity::class, PlayEntity::class, TagOverrideEntity::class, DownloadEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class TunewellDb : RoomDatabase() {
    abstract fun dao(): MusicDao

    companion object {
        @Volatile private var instance: TunewellDb? = null
        fun get(context: Context): TunewellDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, TunewellDb::class.java, "tunewell.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build().also { instance = it }
        }
    }
}

private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `downloads` (`downloadId` INTEGER NOT NULL, `trackKey` TEXT NOT NULL, " +
                "`source` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `license` TEXT NOT NULL, " +
                "`licenseUrl` TEXT, `pageUrl` TEXT, `fileName` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`status` INTEGER NOT NULL, PRIMARY KEY(`downloadId`))",
        )
    }
}

private val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
    override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `downloads` ADD COLUMN `url` TEXT")
    }
}
