package com.github.nothing3963.music.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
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
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Query("SELECT * FROM song WHERE id = :id")
    suspend fun getById(id: String): Song?

    @Query("SELECT * FROM song")
    suspend fun getAll(): List<Song>

    @Query("SELECT * FROM song WHERE id LIKE :pattern ESCAPE '\\'")
    suspend fun getByKeyPrefix(pattern: String): List<Song>

    @Query("SELECT * FROM song WHERE id = :id")
    fun observeById(id: String): Flow<Song?>

    @Query("SELECT * FROM song WHERE id NOT IN (SELECT m.songId FROM song_artist_map m JOIN artist a ON a.id = m.artistId WHERE a.blacklisted = 1) ORDER BY title ASC")
    fun observeAll(): Flow<List<Song>>

    /** Songs that have a local file (LOCAL entry in sourceIds); used when all network sources are off. */
    @Query("SELECT * FROM song WHERE sourceIds LIKE '%\"LOCAL\"%' AND id NOT IN (SELECT m.songId FROM song_artist_map m JOIN artist a ON a.id = m.artistId WHERE a.blacklisted = 1) ORDER BY title ASC")
    fun observeAllLocal(): Flow<List<Song>>

    @Query("SELECT * FROM song WHERE liked = 1 AND id NOT IN (SELECT m.songId FROM song_artist_map m JOIN artist a ON a.id = m.artistId WHERE a.blacklisted = 1) ORDER BY title ASC")
    fun observeLiked(): Flow<List<Song>>

    @Query("SELECT * FROM song WHERE liked = 1 AND sourceIds LIKE '%\"LOCAL\"%' AND id NOT IN (SELECT m.songId FROM song_artist_map m JOIN artist a ON a.id = m.artistId WHERE a.blacklisted = 1) ORDER BY title ASC")
    fun observeLikedLocal(): Flow<List<Song>>

    @Query("SELECT * FROM song WHERE isTrash = 0 AND id NOT IN (SELECT m.songId FROM song_artist_map m JOIN artist a ON a.id = m.artistId WHERE a.blacklisted = 1) ORDER BY modifyDate DESC")
    fun observeRecent(): Flow<List<Song>>

    // Upsert, not REPLACE: REPLACE deletes the row first and cascades away
    // playlist/artist/album mappings that reference this song.
    @Upsert
    suspend fun insert(song: Song)

    @Upsert
    suspend fun insertAll(songs: List<Song>)

    @Update
    suspend fun update(song: Song)

    @Delete
    suspend fun delete(song: Song)

    @Query("UPDATE song SET liked = :liked, modifyDate = :now WHERE id = :id")
    suspend fun setLiked(id: String, liked: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE song SET defaultSource = :defaultSource WHERE id = :id")
    suspend fun setDefaultSource(id: String, defaultSource: String?)

    @Query("UPDATE song SET lyricsSource = :lyricsSource WHERE id = :id")
    suspend fun setLyricsSource(id: String, lyricsSource: String?)

    @Query("UPDATE song SET lyricsOffsetMs = :lyricsOffsetMs WHERE id = :id")
    suspend fun setLyricsOffsetMs(id: String, lyricsOffsetMs: Int)

    @Query("UPDATE song SET totalPlayTime = totalPlayTime + :playTime WHERE id = :id")
    suspend fun addPlayTime(id: String, playTime: Long)

    @Query("UPDATE song SET duration = :duration WHERE id = :id AND duration < 0")
    suspend fun setDurationIfUnknown(id: String, duration: Long)

    @Query("SELECT * FROM song WHERE title LIKE '%' || :query || '%' OR albumName LIKE '%' || :query || '%'")
    fun search(query: String): Flow<List<Song>>
}

@Dao
interface ArtistDao {
    @Query("SELECT * FROM artist WHERE id = :id")
    suspend fun getById(id: String): Artist?

    @Query("SELECT * FROM artist")
    suspend fun getAll(): List<Artist>

    @Query("SELECT * FROM artist WHERE name = :name COLLATE NOCASE LIMIT 1")
    suspend fun getByName(name: String): Artist?

    @Delete
    suspend fun delete(artist: Artist)

    @Query("SELECT name FROM artist WHERE blacklisted = 1")
    suspend fun blacklistedNames(): List<String>

    @Query("UPDATE artist SET blacklisted = :blacklisted, lastUpdateTime = :now WHERE id = :id")
    suspend fun setBlacklisted(id: String, blacklisted: Boolean, now: Long = System.currentTimeMillis())

    @Query("SELECT * FROM artist ORDER BY name ASC")
    fun observeAll(): Flow<List<Artist>>

    /** Artists linked to at least one song that has a local file. */
    @Query("SELECT * FROM artist WHERE id IN (SELECT m.artistId FROM song_artist_map m JOIN song s ON s.id = m.songId WHERE s.sourceIds LIKE '%\"LOCAL\"%') ORDER BY name ASC")
    fun observeAllLocal(): Flow<List<Artist>>

    /** Removes artists no longer linked to any song or album (blacklisted entries are kept). */
    @Query("DELETE FROM artist WHERE blacklisted = 0 AND id NOT IN (SELECT artistId FROM song_artist_map UNION SELECT artistId FROM album_artist_map)")
    suspend fun deleteUnreferenced(): Int

    @Upsert
    suspend fun insert(artist: Artist)

    @Upsert
    suspend fun insertAll(artists: List<Artist>)
}

@Dao
interface AlbumDao {
    @Query("SELECT * FROM album WHERE id = :id")
    suspend fun getById(id: String): Album?

    @Query("SELECT * FROM album")
    suspend fun getAll(): List<Album>

    @Query("SELECT * FROM album ORDER BY title ASC")
    fun observeAll(): Flow<List<Album>>

    /** Albums linked to at least one song that has a local file. */
    @Query("SELECT * FROM album WHERE id IN (SELECT m.albumId FROM song_album_map m JOIN song s ON s.id = m.songId WHERE s.sourceIds LIKE '%\"LOCAL\"%') ORDER BY title ASC")
    fun observeAllLocal(): Flow<List<Album>>

    /** Removes album rows that no song is linked to. */
    @Query("DELETE FROM album WHERE id NOT IN (SELECT albumId FROM song_album_map)")
    suspend fun deleteUnreferenced(): Int

    @Upsert
    suspend fun insert(album: Album)

    @Upsert
    suspend fun insertAll(albums: List<Album>)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlist ORDER BY createDate DESC")
    fun observeAll(): Flow<List<Playlist>>

    /** Playlists containing at least one song that has a local file. */
    @Query("SELECT * FROM playlist WHERE id IN (SELECT m.playlistId FROM playlist_song_map m JOIN song s ON s.id = m.songId WHERE s.sourceIds LIKE '%\"LOCAL\"%') ORDER BY createDate DESC")
    fun observeAllLocal(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlist WHERE id = :id")
    suspend fun getById(id: String): Playlist?

    @Query("SELECT * FROM playlist WHERE originSource = :source AND originId = :originId LIMIT 1")
    suspend fun getByOrigin(source: String, originId: String): Playlist?

    @Upsert
    suspend fun insert(playlist: Playlist)

    @Update
    suspend fun update(playlist: Playlist)

    @Delete
    suspend fun delete(playlist: Playlist)

    @Query("SELECT song.* FROM song JOIN playlist_song_map ON song.id = playlist_song_map.songId WHERE playlist_song_map.playlistId = :playlistId ORDER BY playlist_song_map.position ASC")
    fun observeSongs(playlistId: String): Flow<List<Song>>

    @Query("SELECT song.* FROM song JOIN playlist_song_map ON song.id = playlist_song_map.songId WHERE playlist_song_map.playlistId = :playlistId AND song.sourceIds LIKE '%\"LOCAL\"%' ORDER BY playlist_song_map.position ASC")
    fun observeSongsLocal(playlistId: String): Flow<List<Song>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addSongs(maps: List<PlaylistSongMap>)

    @Query("DELETE FROM playlist_song_map WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeSong(playlistId: String, songId: String)

    @Query("UPDATE playlist_song_map SET position = :position WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun updatePosition(playlistId: String, songId: String, position: Int)

    @Query("UPDATE playlist SET name = :name, lastUpdateTime = :now WHERE id = :id")
    suspend fun rename(id: String, name: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE playlist SET thumbnailUrl = :url, lastUpdateTime = :now WHERE id = :id")
    suspend fun setThumbnail(id: String, url: String, now: Long = System.currentTimeMillis())

    /** Detach a saved online playlist from its remote origin: it becomes a
     *  fully local playlist that can no longer be synced. */
    @Query("UPDATE playlist SET originSource = NULL, originId = NULL, lastUpdateTime = :now WHERE id = :id")
    suspend fun detachOrigin(id: String, now: Long = System.currentTimeMillis())

    @Query("SELECT MAX(position) FROM playlist_song_map WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: String): Int?
}

@Dao
interface LyricsDao {
    @Query("SELECT * FROM lyrics WHERE id = :id")
    suspend fun getById(id: String): Lyrics?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(lyrics: Lyrics)
}

@Dao
interface FormatDao {
    @Query("SELECT * FROM `format` WHERE id = :id")
    suspend fun getById(id: String): Format?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(format: Format)
}

/** Aggregated per-song play statistics from the event table. */
data class SongStats(val songId: String, val playCount: Int, val totalPlayTime: Long)

/** One song-artist association row (for batch artist-name lookups). */
data class SongArtistRow(val songId: String, val artistName: String, val position: Int)

@Dao
interface EventDao {
    @Insert
    suspend fun insert(event: Event): Long

    @Query("UPDATE event SET playTime = playTime + :delta WHERE id = :eventId")
    suspend fun addPlayTime(eventId: Long, delta: Long)

    @Query("SELECT songId AS songId, COUNT(*) AS playCount, COALESCE(SUM(playTime), 0) AS totalPlayTime FROM event WHERE timestamp >= :since AND songId NOT IN (SELECT m.songId FROM song_artist_map m JOIN artist a ON a.id = m.artistId WHERE a.blacklisted = 1) GROUP BY songId ORDER BY playCount DESC, totalPlayTime DESC LIMIT :limit")
    suspend fun statsSince(since: Long, limit: Int): List<SongStats>

    @Query("SELECT * FROM event ORDER BY timestamp DESC LIMIT :limit")
    suspend fun recent(limit: Int = 50): List<Event>

    @Query("SELECT song.* FROM song JOIN event ON song.id = event.songId WHERE song.id NOT IN (SELECT m.songId FROM song_artist_map m JOIN artist a ON a.id = m.artistId WHERE a.blacklisted = 1) GROUP BY song.id ORDER BY MAX(event.timestamp) DESC LIMIT :limit")
    fun observeHistory(limit: Int = 50): Flow<List<Song>>

    @Query("DELETE FROM event WHERE songId = :songId")
    suspend fun deleteBySong(songId: String)

    @Query("DELETE FROM event")
    suspend fun deleteAll()
}

@Dao
interface SourceSongDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(info: SourceSong)

    @Query("SELECT * FROM source_song WHERE songId = :songId ORDER BY source ASC")
    suspend fun forSong(songId: String): List<SourceSong>

    @Query("SELECT * FROM source_song")
    suspend fun getAll(): List<SourceSong>

    @Query("SELECT * FROM source_song WHERE songId = :songId AND source = :source LIMIT 1")
    suspend fun get(songId: String, source: String): SourceSong?

    @Query("DELETE FROM source_song WHERE songId = :songId")
    suspend fun deleteForSong(songId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(infos: List<SourceSong>)

    /** Drops per-source metadata whose library song has been removed. */
    @Query("DELETE FROM source_song WHERE songId NOT IN (SELECT id FROM song)")
    suspend fun deleteOrphans(): Int
}

@Dao
interface MiscDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDownloaded(downloaded: DownloadedSong)

    @Query("SELECT * FROM download")
    fun observeDownloads(): Flow<List<DownloadedSong>>

    @Query("SELECT * FROM download WHERE songId = :songId LIMIT 1")
    suspend fun getDownload(songId: String): DownloadedSong?

    @Query("DELETE FROM download WHERE songId = :songId")
    suspend fun deleteDownload(songId: String)

    @Insert
    suspend fun insertSearchHistory(history: SearchHistory)

    /** Remove legacy duplicate rows, keeping only the newest row per query. */
    @Query("DELETE FROM search_history WHERE id NOT IN (SELECT MAX(id) FROM search_history GROUP BY query)")
    suspend fun dedupeSearchHistory()

    @Query("SELECT * FROM search_history ORDER BY id DESC LIMIT 20")
    fun observeSearchHistory(): Flow<List<SearchHistory>>

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun deleteSearchHistory(query: String)

    @Query("DELETE FROM search_history")
    suspend fun deleteAllSearchHistory()

    @Query("DELETE FROM download")
    suspend fun deleteAllDownloads()
}

@Dao
interface MapDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongArtists(maps: List<SongArtistMap>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSongAlbums(maps: List<SongAlbumMap>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAlbumArtists(maps: List<AlbumArtistMap>)

    @Query("SELECT * FROM song_artist_map")
    suspend fun allSongArtistMaps(): List<SongArtistMap>

    @Query("SELECT * FROM song_album_map")
    suspend fun allSongAlbumMaps(): List<SongAlbumMap>

    @Query("SELECT * FROM album_artist_map")
    suspend fun allAlbumArtistMaps(): List<AlbumArtistMap>

    @Query("DELETE FROM song_artist_map")
    suspend fun clearSongArtists()

    @Query("DELETE FROM song_album_map")
    suspend fun clearSongAlbums()

    @Query("DELETE FROM album_artist_map")
    suspend fun clearAlbumArtists()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRelated(maps: List<RelatedSongMap>)

    @Query("SELECT artist.* FROM artist JOIN song_artist_map ON artist.id = song_artist_map.artistId WHERE song_artist_map.songId = :songId ORDER BY song_artist_map.position ASC")
    suspend fun artistsOfSong(songId: String): List<Artist>

    @Query("DELETE FROM song_artist_map WHERE songId = :songId")
    suspend fun deleteSongArtists(songId: String)

    @Query("SELECT song_artist_map.songId AS songId, artist.name AS artistName, song_artist_map.position AS position FROM song_artist_map JOIN artist ON artist.id = song_artist_map.artistId ORDER BY song_artist_map.songId ASC, song_artist_map.position ASC")
    suspend fun allSongArtists(): List<SongArtistRow>

    @Query("SELECT album.* FROM album JOIN song_album_map ON album.id = song_album_map.albumId WHERE song_album_map.songId = :songId")
    suspend fun albumsOfSong(songId: String): List<Album>

    @Query("SELECT song.* FROM song JOIN song_artist_map ON song.id = song_artist_map.songId WHERE song_artist_map.artistId = :artistId")
    fun songsByArtist(artistId: String): Flow<List<Song>>

    @Query("SELECT song.* FROM song JOIN song_album_map ON song.id = song_album_map.songId WHERE song_album_map.albumId = :albumId ORDER BY song_album_map.`index` ASC")
    fun songsByAlbum(albumId: String): Flow<List<Song>>
}
