package com.github.nothing3963.music.db.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "song",
    indices = [Index(value = ["albumId"])]
)
data class Song(
    @PrimaryKey val id: String,
    val title: String,
    val duration: Long,
    val thumbnailUrl: String? = null,
    val albumId: String? = null,
    val albumName: String? = null,
    val trackNumber: Int = 0,
    val albumArtist: String? = null,
    val releaseYear: Int = 0,
    val liked: Boolean = false,
    val totalPlayTime: Long = 0L,
    val isTrash: Boolean = false,
    val downloadState: Int = 0,
    val createDate: Long = System.currentTimeMillis(),
    val modifyDate: Long = System.currentTimeMillis(),
    /** Per-source raw ids for playback, JSON: {"KUWO":"123","YOUTUBE":"vid"}. */
    val sourceIds: String = "{}",
    /** User-picked default playback source (Source.name), or null for the automatic candidate order. */
    val defaultSource: String? = null,
    /** User-picked lyrics provider (stored id, e.g. "KUGOU"/"LRCLIB"), or null for AUTO. */
    val lyricsSource: String? = null,
    /** Per-song lyrics-vs-audio offset in ms (positive delays lyrics), 0 = none. */
    val lyricsOffsetMs: Int = 0
)

@Entity(tableName = "artist")
data class Artist(
    /** Normalized artist name key (see ArtistIdentity.kt); per-source ids live in [sourceIds]. */
    @PrimaryKey val id: String,
    val name: String,
    val sourceIds: String = "{}",
    val thumbnailUrl: String? = null,
    val bannerUrl: String? = null,
    val description: String? = null,
    val createDate: Long = System.currentTimeMillis(),
    val lastUpdateTime: Long = System.currentTimeMillis(),
    val blacklisted: Boolean = false
)

/** Per-source song metadata as fetched from that source (or read from the local file); one row per (songId, source). */
@Entity(
    tableName = "source_song",
    primaryKeys = ["songId", "source"]
)
data class SourceSong(
    val songId: String,
    val source: String,
    val rawId: String = "",
    val title: String = "",
    val artists: String = "",
    val albumId: String? = null,
    val albumName: String? = null,
    val duration: Long = -1L,
    val thumbnailUrl: String? = null,
    val trackNumber: Int = 0,
    val releaseYear: Int = 0,
    val filePath: String? = null,
    val fileSize: Long = 0L,
    val updateTime: Long = System.currentTimeMillis()
)

@Entity(tableName = "album")
data class Album(
    /** Normalized albumArtist|title key (see AlbumIdentity.kt); per-source raw ids live in [sourceIds]. */
    @PrimaryKey val id: String,
    /** Per-source raw album ids, JSON: {"KUWO":"123","YOUTUBE":"OLAK..."}. */
    val sourceIds: String = "{}",
    val title: String,
    val year: Int? = null,
    val artist: String? = null,
    val thumbnailUrl: String? = null,
    val songCount: Int = 0,
    val duration: Long = 0L,
    val createDate: Long = System.currentTimeMillis(),
    val lastUpdateTime: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlist")
data class Playlist(
    @PrimaryKey val id: String,
    val name: String,
    val author: String? = null,
    val authorId: String? = null,
    val year: Int? = null,
    val thumbnailUrl: String? = null,
    val createDate: Long = System.currentTimeMillis(),
    val lastUpdateTime: Long = System.currentTimeMillis(),
    val originSource: String? = null,
    val originId: String? = null
)

@Entity(tableName = "format")
data class Format(
    @PrimaryKey val id: String,
    val itag: Int,
    val mimeType: String,
    val codecs: String,
    val bitrate: Int,
    val sampleRate: Int? = null,
    val contentLength: Long,
    val loudnessDb: Double? = null
)

@Entity(tableName = "lyrics")
data class Lyrics(
    @PrimaryKey val id: String,
    val lyrics: String
)

@Entity(
    tableName = "event",
    foreignKeys = [
        ForeignKey(
            entity = Song::class,
            parentColumns = ["id"],
            childColumns = ["songId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["songId"])]
)
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val songId: String,
    val timestamp: Long,
    val playTime: Long
)

@Entity(
    tableName = "song_artist_map",
    primaryKeys = ["songId", "artistId"],
    foreignKeys = [
        ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["songId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Artist::class, parentColumns = ["id"], childColumns = ["artistId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["artistId"]), Index(value = ["songId"])]
)
data class SongArtistMap(
    val songId: String,
    val artistId: String,
    val position: Int = 0
)

@Entity(
    tableName = "song_album_map",
    primaryKeys = ["songId", "albumId"],
    foreignKeys = [
        ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["songId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Album::class, parentColumns = ["id"], childColumns = ["albumId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["albumId"]), Index(value = ["songId"])]
)
data class SongAlbumMap(
    val songId: String,
    val albumId: String,
    val index: Int? = null
)

@Entity(
    tableName = "album_artist_map",
    primaryKeys = ["albumId", "artistId"],
    foreignKeys = [
        ForeignKey(entity = Album::class, parentColumns = ["id"], childColumns = ["albumId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Artist::class, parentColumns = ["id"], childColumns = ["artistId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["albumId"]), Index(value = ["artistId"])]
)
data class AlbumArtistMap(
    val albumId: String,
    val artistId: String,
    val order: Int = 0
)

@Entity(
    tableName = "playlist_song_map",
    foreignKeys = [
        ForeignKey(entity = Playlist::class, parentColumns = ["id"], childColumns = ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["songId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["playlistId"]), Index(value = ["songId"])]
)
data class PlaylistSongMap(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val playlistId: String,
    val songId: String,
    val position: Int = 0
)

@Entity(
    tableName = "related_song_map",
    foreignKeys = [
        ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["songId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = Song::class, parentColumns = ["id"], childColumns = ["relatedSongId"], onDelete = ForeignKey.CASCADE)
    ],
    indices = [Index(value = ["songId"]), Index(value = ["relatedSongId"])]
)
data class RelatedSongMap(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val songId: String,
    val relatedSongId: String
)

@Entity(tableName = "download")
data class DownloadedSong(
    @PrimaryKey val id: Int,
    val songId: String
)

@Entity(tableName = "search_history")
data class SearchHistory(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val query: String
)
