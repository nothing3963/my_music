package com.github.nothing3963.music.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.github.nothing3963.music.db.entities.Album
import com.github.nothing3963.music.db.entities.AlbumArtistMap
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.db.entities.DownloadedSong
import com.github.nothing3963.music.db.entities.Event
import com.github.nothing3963.music.db.entities.Format
import com.github.nothing3963.music.db.entities.Lyrics
import com.github.nothing3963.music.db.entities.Playlist
import com.github.nothing3963.music.db.entities.PlaylistSongMap
import com.github.nothing3963.music.db.entities.RelatedSongMap
import com.github.nothing3963.music.db.entities.SearchHistory
import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.db.entities.SongAlbumMap
import com.github.nothing3963.music.db.entities.SongArtistMap
import com.github.nothing3963.music.db.entities.SourceSong

@Database(
    entities = [
        Song::class, Artist::class, Album::class, Playlist::class, Format::class, Lyrics::class,
        Event::class, SongArtistMap::class, SongAlbumMap::class, AlbumArtistMap::class,
        PlaylistSongMap::class, RelatedSongMap::class, DownloadedSong::class, SearchHistory::class,
        SourceSong::class
    ],
    version = 12,
    exportSchema = false
)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun artistDao(): ArtistDao
    abstract fun albumDao(): AlbumDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun lyricsDao(): LyricsDao
    abstract fun formatDao(): FormatDao
    abstract fun eventDao(): EventDao
    abstract fun miscDao(): MiscDao
    abstract fun mapDao(): MapDao
    abstract fun sourceSongDao(): SourceSongDao

    companion object {
        const val DB_VERSION = 12
        const val DB_NAME = "song.db"

        @Volatile private var instance: MusicDatabase? = null

        /** Closes the current instance (for backup export/import file replacement). */
        fun closeAndReset() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }

        fun get(context: Context): MusicDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    MusicDatabase::class.java,
                    "song.db"
                ).addMigrations(MIGRATION_1_2, migration2to3(context), MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12).fallbackToDestructiveMigration().build().also { instance = it }
            }
    }
}
