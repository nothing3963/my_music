package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.albumKey
import com.github.nothing3963.music.db.artistKey
import com.github.nothing3963.music.db.entities.Album
import com.github.nothing3963.music.db.entities.AlbumArtistMap
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.db.entities.SongAlbumMap
import com.github.nothing3963.music.db.entities.SongArtistMap
import com.github.nothing3963.music.db.entities.SourceSong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRepairPlannerTest {

    private fun song(
        id: String,
        title: String = "简单爱",
        duration: Long = 0L,
        albumId: String? = null,
        albumName: String? = null,
        albumArtist: String? = null,
        thumbnail: String? = null,
        year: Int = 0,
        lyricsSource: String? = null,
    ) = Song(
        id = id, title = title, duration = duration,
        albumId = albumId, albumName = albumName, albumArtist = albumArtist,
        thumbnailUrl = thumbnail, releaseYear = year, lyricsSource = lyricsSource,
    )

    @Test fun missingRelationsAreRebuiltFromSourceMetadata() {
        val s = song(
            id = "song-a", albumName = "范特西", albumArtist = "周杰伦",
            duration = 0L, year = 0,
        )
        val source = SourceSong(
            songId = "song-a", source = "QQ", rawId = "1",
            title = "", artists = "周杰伦", duration = 1500L,
            albumName = "范特西", releaseYear = 2001,
            thumbnailUrl = "https://img/cover.jpg",
            trackNumber = 3,
        )
        val result = planLibraryRepair(
            songs = listOf(s),
            artists = emptyList(),
            albums = emptyList(),
            sourceSongs = listOf(source),
            songArtistMaps = emptyList(),
            songAlbumMaps = emptyList(),
            now = 100L,
        )

        val jay = artistKey("周杰伦")
        assertEquals(listOf(jay), result.artists.map { it.id })
        assertEquals(listOf(SongArtistMap("song-a", jay, 0)), result.songArtistMaps)
        val albumId = albumKey("周杰伦", "范特西")
        assertEquals(listOf(AlbumArtistMap(albumId, jay, 0)), result.albumArtistMaps)

        val album = result.albums.single()
        assertEquals(albumId, album.id)
        assertEquals("范特西", album.title)
        assertEquals("周杰伦", album.artist)
        assertEquals(1, album.songCount)
        assertEquals(1500L, album.duration)
        assertEquals(2001, album.year)
        assertEquals("https://img/cover.jpg", album.thumbnailUrl)

        val fixed = result.songs.single()
        assertEquals(albumId, fixed.albumId)
        assertEquals(1500L, fixed.duration)
        assertEquals(2001, fixed.releaseYear)
        assertEquals("https://img/cover.jpg", fixed.thumbnailUrl)
        assertEquals(3, fixed.trackNumber)
        assertEquals(listOf(SongAlbumMap("song-a", albumId, 3)), result.songAlbumMaps)
        // Blank source_song fields are filled in from the repaired song.
        val fixedSource = result.updatedSourceSongs.single()
        assertEquals("简单爱", fixedSource.title)
        assertEquals(1, result.summary.songsUpdated)
    }

    @Test fun staleMapsAndUnreferencedIdentityRowsAreDropped() {
        val s = song(
            id = "song-a", albumName = "范特西", albumArtist = "周杰伦",
            duration = 1000L,
        )
        val jay = Artist(id = jayId(), name = "周杰伦")
        val ghost = Artist(id = "ghost", name = "不存在的歌手")
        val blacklisted = Artist(id = "blocked", name = "黑名单歌手", blacklisted = true)
        val oldAlbumId = "raw-album-id"
        // Points at an id that no longer exists: this dangling map must be replaced.
        val originalMap = SongArtistMap("song-a", "ghost-id", 0)
        val originalAlbumMap = SongAlbumMap("song-a", "album-that-does-not-exist", 0)
        val result = planLibraryRepair(
            songs = listOf(s),
            artists = listOf(jay, ghost, blacklisted),
            albums = listOf(Album(id = oldAlbumId, title = "范特西", artist = "周杰伦")),
            sourceSongs = emptyList(),
            songArtistMaps = listOf(originalMap),
            songAlbumMaps = listOf(originalAlbumMap),
            now = 200L,
        )

        val jayKey = jayId()
        assertEquals(listOf(jayKey, artistKey("黑名单歌手")), result.artists.map { it.id }.sorted())
        // The dangling map is replaced by the fallback artist name; an unreferenced
        // artist row is removed while a blacklisted one is kept.
        assertEquals(listOf(SongArtistMap("song-a", jayKey, 0)), result.songArtistMaps)
        assertTrue("ghost" in result.removedArtistIds)
        assertTrue(oldAlbumId in result.removedAlbumIds)
        // The surviving artist row is the canonical-key copy, and the old id is gone.
        assertTrue(result.removedArtistIds.contains(jay.id).not())
        assertEquals(albumKey("周杰伦", "范特西"), result.songAlbumMaps.single().albumId)
    }

    @Test fun albumsAggregateEveryLinkedSongAndAreKeyedByArtistTitle() {
        val s1 = song("song-1", title = "爱在西元前", duration = 1000L, albumName = "范特西", albumArtist = "周杰伦")
        val s2 = song("song-2", title = "简单爱", duration = 2500L, albumName = "范特西", albumArtist = "周杰伦")
        val s3 = song("song-3", title = "双截棍", duration = 3000L, albumName = "范特西", albumArtist = "周杰伦")
        val coverAlbum = Album(
            id = "legacy", title = "范特西", artist = "周杰伦",
            year = 2001, thumbnailUrl = "https://img/album.jpg", songCount = 99, duration = 99999L,
        )
        val unrelated = Album(id = "other", title = "别的专辑", artist = "别的歌手", songCount = 5)
        val result = planLibraryRepair(
            songs = listOf(s1, s2, s3),
            artists = emptyList(),
            albums = listOf(coverAlbum, unrelated),
            sourceSongs = emptyList(),
            songArtistMaps = emptyList(),
            songAlbumMaps = listOf(
                SongAlbumMap("song-1", "legacy", null),
                SongAlbumMap("song-2", "legacy", 0),
            ),
            now = 300L,
        )

        val album = result.albums.single()
        val expectedId = albumKey("周杰伦", "范特西")
        assertEquals(expectedId, album.id)
        assertEquals(3, album.songCount)
        assertEquals(6500L, album.duration)
        assertEquals(2001, album.year)
        assertEquals("https://img/album.jpg", album.thumbnailUrl)
        assertEquals(expectedId, result.songAlbumMaps.first().albumId)
        assertEquals(3, result.songAlbumMaps.size)
        assertEquals(3, result.songArtistMaps.size)
        // All three songs point at the same canonical album.
        assertEquals(setOf(expectedId), result.songs.map { it.albumId }.toSet())
        // Unrelated album has no songs -> dropped (its raw id was the only one in the DB).
        assertTrue("other" in result.removedAlbumIds)
        assertTrue("legacy" in result.removedAlbumIds)
    }

    @Test fun legacyArtistIdsMergeIntoOneCanonicalRow() {
        val legacy = Artist(id = "legacy-id", name = "Jay Chou", sourceIds = """{"KUWO":"1"}""", thumbnailUrl = "https://img/a.jpg")
        val canonical = Artist(id = artistKey("jay chou"), name = "jay chou", sourceIds = """{"QQ":"2"}""", blacklisted = false)
        val s = song("song-x", albumName = "Fantasy", albumArtist = "Jay Chou")
        val result = planLibraryRepair(
            songs = listOf(s),
            artists = listOf(legacy, canonical),
            albums = emptyList(),
            sourceSongs = emptyList(),
            songArtistMaps = listOf(SongArtistMap("song-x", "legacy-id", 0)),
            songAlbumMaps = emptyList(),
            now = 400L,
        )

        val artist = result.artists.single()
        assertEquals(artistKey("jay chou"), artist.id)
        // Earlier valid data (thumbnail from the legacy row) survives the merge.
        assertEquals("https://img/a.jpg", artist.thumbnailUrl)
        assertTrue(artist.sourceIds.contains("\"KUWO\""))
        assertTrue(artist.sourceIds.contains("\"QQ\""))
        assertEquals(listOf(artistKey("jay chou")), result.songArtistMaps.map { it.artistId })
        assertEquals("legacy-id" in result.removedArtistIds, true)
    }

    @Test fun albumArtistMapFallsBackToSongArtistsWhenAlbumArtistIsUnknown() {
        val s = song("song-x", albumName = "范特西", albumArtist = "新手合集")
        val result = planLibraryRepair(
            songs = listOf(s),
            artists = emptyList(),
            albums = emptyList(),
            sourceSongs = listOf(SourceSong(songId = "song-x", source = "QQ", artists = "周杰伦, 方文山")),
            songArtistMaps = emptyList(),
            songAlbumMaps = emptyList(),
            now = 500L,
        )

        val albumId = result.albums.single().id
        // The album-artist text created no artist row; the map falls back to the song's artists.
        assertEquals(listOf(artistKey("周杰伦"), artistKey("方文山")).toSet(), result.artists.map { it.id }.toSet())
        assertEquals(
            listOf(artistKey("周杰伦"), artistKey("方文山")).toSet(),
            result.albumArtistMaps.filter { it.albumId == albumId }.map { it.artistId }.toSet(),
        )
    }

    @Test fun missingAlbumTitlesDoNotCreateAlbums() {
        val s = song("song-none", albumName = "<unknown>", albumArtist = "周杰伦")
        val result = planLibraryRepair(
            songs = listOf(s),
            artists = emptyList(),
            albums = listOf(Album(id = "stale", title = "<unknown>")),
            sourceSongs = listOf(SourceSong(songId = "song-none", source = "QQ", artists = "周杰伦")),
            songArtistMaps = emptyList(),
            songAlbumMaps = listOf(SongAlbumMap("song-none", "stale", 0)),
            now = 600L,
        )
        assertTrue(result.albums.isEmpty())
        assertTrue(result.songAlbumMaps.isEmpty())
        assertNull(result.songs.single().albumId)
        assertTrue(result.albumArtistMaps.isEmpty())
        // Still gets its artist from the source row.
        assertEquals(listOf(artistKey("周杰伦")), result.songArtistMaps.map { it.artistId })
    }

    @Test fun emptyLibraryProducesEmptyPlan() {
        val result = planLibraryRepair(
            songs = emptyList(), artists = emptyList(), albums = emptyList(),
            sourceSongs = emptyList(), songArtistMaps = emptyList(), songAlbumMaps = emptyList(),
            now = 700L,
        )
        assertTrue(result.albums.isEmpty())
        assertTrue(result.artists.isEmpty())
        assertTrue(result.songs.isEmpty())
        assertEquals(0, result.summary.songs)
        assertNotNull(result.summary)
    }

    @Test fun combinedAmpersandArtistRowIsSplitOnRebuild() {
        // A legacy row stored before the '&' split rule existed. Its song points
        // at the single combined id; the rebuild must expand it into two rows.
        val s = song("song-a", duration = 1000L)
        val combined = Artist(
            id = "legacy-combined", name = "周杰伦&林俊杰",
            sourceIds = """{"QQ":"9"}""",
        )
        val result = planLibraryRepair(
            songs = listOf(s),
            artists = listOf(combined),
            albums = emptyList(),
            sourceSongs = emptyList(),
            songArtistMaps = listOf(SongArtistMap("song-a", "legacy-combined", 0)),
            songAlbumMaps = emptyList(),
            now = 800L,
        )

        val jay = artistKey("周杰伦")
        val jj = artistKey("林俊杰")
        assertEquals(setOf(jay, jj), result.artists.map { it.id }.toSet())
        assertEquals(setOf("周杰伦", "林俊杰"), result.artists.map { it.name }.toSet())
        assertTrue(result.artists.none { it.name.contains('&') })
        assertEquals(setOf(jay, jj), result.songArtistMaps.map { it.artistId }.toSet())
        // The combined row id no longer exists.
        assertTrue("legacy-combined" in result.removedArtistIds)
    }

    @Test fun combinedAlbumArtistIsSplitOnRebuild() {
        val s = song(
            "song-a", albumName = "范特西",
            albumArtist = "周杰伦&林俊杰", duration = 1000L,
        )
        val result = planLibraryRepair(
            songs = listOf(s),
            artists = emptyList(),
            albums = emptyList(),
            sourceSongs = emptyList(),
            songArtistMaps = emptyList(),
            songAlbumMaps = emptyList(),
            now = 900L,
        )

        val album = result.albums.single()
        // Album row uses only the first split artist; key matches that artist.
        assertEquals("周杰伦", album.artist)
        assertEquals(albumKey("周杰伦", "范特西"), album.id)
        assertTrue(result.albums.none { it.artist?.contains('&') == true })
        // The song's stored album artist is normalised to the single name too.
        assertEquals("周杰伦", result.songs.single().albumArtist)
    }

    @Test fun rebuildClearsLyricsSourcePicks() {
        val picked = song("song-a", duration = 1000L, lyricsSource = "KUGOU")
        val auto = song("song-b", duration = 1000L)
        val blank = song("song-c", duration = 1000L, lyricsSource = "  ")
        val result = planLibraryRepair(
            songs = listOf(picked, auto, blank),
            artists = emptyList(),
            albums = emptyList(),
            sourceSongs = emptyList(),
            songArtistMaps = emptyList(),
            songAlbumMaps = emptyList(),
            now = 1000L,
        )
        val byId = result.songs.associateBy { it.id }
        assertNull(byId["song-a"]?.lyricsSource)
        assertNull(byId["song-b"]?.lyricsSource)
        assertNull(byId["song-c"]?.lyricsSource)
        // The blank-pick row changed too (" " -> null); the already-auto row did not.
        assertEquals(2, result.summary.songsUpdated)
    }

    private fun jayId(): String = artistKey("周杰伦")
}
