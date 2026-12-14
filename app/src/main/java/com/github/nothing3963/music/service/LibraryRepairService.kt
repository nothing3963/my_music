package com.github.nothing3963.music.service

import androidx.room.withTransaction
import com.github.nothing3963.music.db.MusicDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "刷新重建曲库": rebuilds song/artist/album identity rows and their relation
 * tables from the songs and per-source metadata already stored locally. All
 * changes happen in one transaction; playlists, favourites, history and
 * downloads are left alone (their rows reference song ids, which never change).
 */
class LibraryRepairService(private val db: MusicDatabase) {
    suspend fun rebuild(): LibraryRepairSummary = withContext(Dispatchers.IO) {
        var summary = LibraryRepairSummary()
        db.withTransaction {
            val plan = planLibraryRepair(
                songs = db.songDao().getAll(),
                artists = db.artistDao().getAll(),
                albums = db.albumDao().getAll(),
                sourceSongs = db.sourceSongDao().getAll(),
                songArtistMaps = db.mapDao().allSongArtistMaps(),
                songAlbumMaps = db.mapDao().allSongAlbumMaps(),
            )
            val mapDao = db.mapDao()
            // Relations are replaced wholesale: clear them before touching the
            // parent rows so foreign keys never point at a removed identity.
            mapDao.clearSongArtists()
            mapDao.clearSongAlbums()
            mapDao.clearAlbumArtists()
            if (plan.artists.isNotEmpty()) db.artistDao().insertAll(plan.artists)
            if (plan.albums.isNotEmpty()) db.albumDao().insertAll(plan.albums)
            if (plan.songs.isNotEmpty()) db.songDao().insertAll(plan.songs)
            if (plan.songArtistMaps.isNotEmpty()) mapDao.insertSongArtists(plan.songArtistMaps)
            if (plan.songAlbumMaps.isNotEmpty()) mapDao.insertSongAlbums(plan.songAlbumMaps)
            if (plan.albumArtistMaps.isNotEmpty()) mapDao.insertAlbumArtists(plan.albumArtistMaps)
            if (plan.updatedSourceSongs.isNotEmpty()) db.sourceSongDao().insertAll(plan.updatedSourceSongs)
            db.artistDao().deleteUnreferenced()
            db.albumDao().deleteUnreferenced()
            db.sourceSongDao().deleteOrphans()
            summary = plan.summary
        }
        summary
    }
}
