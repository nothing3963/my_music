package com.github.nothing3963.music.db

import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SongIdentityTest {

    @Test fun keyNormalizesCaseSpaceAndFullwidth() {
        assertEquals(
            songKey("稻香", "周杰伦", "魔杰座"),
            songKey(" 稻香 ", "周杰伦", "魔杰座")
        )
        assertEquals(
            songKey("jay chou", "bird", "album"),
            songKey("Jay  Chou", "BIRD", "Album")
        )
        // Fullwidth letters/punctuation and ideographic space normalize to halfwidth.
        assertEquals(
            songKey("song (live)", "singer", "album"),
            songKey("ＳＯＮＧ　（Ｌｉｖｅ）", "Singer", "Album")
        )
        // Traditional Chinese normalizes to Simplified (character-by-character).
        assertEquals(
            songKey("稻香", "周杰伦", "魔杰座"),
            songKey("稻香", "周傑倫", "魔傑座")
        )
    }

    @Test fun keyRemovesAllWhitespaceButDisplayIsUntouched() {
        // Normalization keys ignore spaces anywhere (ASCII, repeated, fullwidth, tab).
        assertEquals(songKey("稻香", "周杰伦", "魔杰座"), songKey("稻 香", "周 杰伦", "魔 杰 座"))
        assertEquals(songKey("jaychou", "bird", "album"), songKey("Jay Chou", "BIRD", "Album"))
        assertEquals(songKey("jaychou", "bird", "album"), songKey("J a y\tC h o u", "bird", "album"))
        assertEquals(songKey("jaychou", "bird", "album"), songKey("　Ｊａｙ　Ｃｈｏｕ　", "bird", "album"))
    }

    @Test fun keyIncludesAlbumAndArtist() {
        val base = songKey("Song", "Singer", "Album A")
        assertNotEquals(base, songKey("Song", "Singer", "Album B"))
        assertNotEquals(base, songKey("Song", "Other", "Album A"))
        assertNotEquals(base, songKey("Other", "Singer", "Album A"))
    }

    @Test fun keyOfUsesPrimaryArtistAndAlbum() {
        val item = SongItem(
            id = "123",
            title = "Song",
            artists = listOf(ArtistRef("1", "Singer"), ArtistRef("2", "Featuring")),
            album = AlbumRef("9", "Album"),
            source = Source.KUWO,
            artistText = "Singer, Featuring"
        )
        assertEquals(songKey("Song", "Singer", "Album"), songKeyOf(item))
        assertEquals(songKey("Song", "Singer", "Album"), dbKeyOf(item))
    }

    @Test fun dbKeyPrefersExistingDbKey() {
        val item = SongItem(id = "123", title = "Song", source = Source.KUWO, dbKey = "stored|key|x")
        assertEquals("stored|key|x", dbKeyOf(item))
    }

    private fun row(id: String, sourceIds: String = "{}") =
        com.github.nothing3963.music.db.entities.Song(id = id, title = "Song", duration = 1L, sourceIds = sourceIds)

    @Test fun missingAlbumDetectsBlankAndUnknown() {
        org.junit.Assert.assertTrue(isMissingAlbum(null))
        org.junit.Assert.assertTrue(isMissingAlbum(""))
        org.junit.Assert.assertTrue(isMissingAlbum("<unknown>"))
        org.junit.Assert.assertFalse(isMissingAlbum("Album"))
    }

    @Test fun missingAlbumMergesIntoSingleAlbumRow() {
        val candidates = listOf(row("SONG|SINGER|ALBUM A", """{"KUWO":"1"}"""))
        val picked = pickMergeCandidate(
            songKey("Song", "Singer", null), songKeyPrefix("Song", "Singer"),
            albumMissing = true, sourceName = "LOCAL", candidates
        )
        assertEquals("SONG|SINGER|ALBUM A", picked?.id)
    }

    @Test fun missingAlbumAmbiguousDoesNotMerge() {
        val candidates = listOf(
            row("SONG|SINGER|ALBUM A", """{"KUWO":"1"}"""),
            row("SONG|SINGER|ALBUM B", """{"QQ":"2"}""")
        )
        val picked = pickMergeCandidate(
            songKey("Song", "Singer", null), songKeyPrefix("Song", "Singer"),
            albumMissing = true, sourceName = "LOCAL", candidates
        )
        assertEquals(null, picked)
    }

    @Test fun missingAlbumPrefersRowAlreadyCarryingSource() {
        val candidates = listOf(
            row("SONG|SINGER|ALBUM A", """{"KUWO":"1"}"""),
            row("SONG|SINGER|ALBUM B", """{"LOCAL":"9"}""")
        )
        val picked = pickMergeCandidate(
            songKey("Song", "Singer", null), songKeyPrefix("Song", "Singer"),
            albumMissing = true, sourceName = "LOCAL", candidates
        )
        assertEquals("SONG|SINGER|ALBUM B", picked?.id)
    }

    @Test fun incomingAlbumMergesIntoBlankAlbumRow() {
        val candidates = listOf(row("SONG|SINGER|", """{"LOCAL":"9"}"""))
        val picked = pickMergeCandidate(
            songKey("Song", "Singer", "Album A"), songKeyPrefix("Song", "Singer"),
            albumMissing = false, sourceName = "KUWO", candidates
        )
        assertEquals("SONG|SINGER|", picked?.id)
    }

    @Test fun differentAlbumsDoNotMerge() {
        val candidates = listOf(row("SONG|SINGER|ALBUM B"))
        val picked = pickMergeCandidate(
            songKey("Song", "Singer", "Album A"), songKeyPrefix("Song", "Singer"),
            albumMissing = false, sourceName = "KUWO", candidates
        )
        assertEquals(null, picked)
    }
}
