package com.github.nothing3963.music.db

import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumIdentityTest {

    @Test fun keyIsNormalizedArtistAndTitle() {
        assertEquals(albumKey("周杰伦", "魔杰座"), albumKey(" 周杰伦 ", " 魔杰座 "))
        assertEquals(albumKey("jay chou", "album"), albumKey("ＪＡＹ　ＣＨＯＵ", "Ａｌｂｕｍ"))
        // Traditional Chinese normalizes to Simplified.
        assertEquals(albumKey("周杰伦", "魔杰座"), albumKey("周傑倫", "魔傑座"))
    }

    @Test fun keyDistinguishesArtistAndTitle() {
        val base = albumKey("Singer", "Album A")
        assert(base != albumKey("Other", "Album A"))
        assert(base != albumKey("Singer", "Album B"))
    }

    @Test fun albumArtistPrefersDedicatedFieldThenPrimaryArtist() {
        val item = SongItem(
            id = "1", title = "Song",
            artists = listOf(ArtistRef("a", "Primary"), ArtistRef("b", "Guest")),
            album = AlbumRef(" album | id ", "Album"),
            source = Source.KUWO,
            artistText = "Primary, Guest",
            albumArtist = "Various Artists"
        )
        assertEquals("Various Artists", albumArtistName(item))
        assertEquals(albumKey("Various Artists", "Album"), albumKeyOf(item))
    }

    @Test fun albumArtistFallsBackToPrimaryArtist() {
        val item = SongItem(
            id = "1", title = "Song",
            artists = listOf(ArtistRef("a", "Primary")),
            album = AlbumRef("9", "Album"),
            source = Source.KUWO
        )
        assertEquals("Primary", albumArtistName(item))
        assertEquals(albumKey("Primary", "Album"), albumKeyOf(item))
    }

    @Test fun combinedAlbumArtistUsesFirstSplitNameInKey() {
        val item = SongItem(
            id = "1", title = "Song",
            artists = listOf(ArtistRef("a", "周杰伦"), ArtistRef("b", "林俊杰")),
            album = AlbumRef("9", "Album"),
            source = Source.KUWO,
            albumArtist = "周杰伦&林俊杰",
        )
        assertEquals("周杰伦", albumArtistName(item))
        assertEquals(albumKey("周杰伦", "Album"), albumKeyOf(item))
        // The combined artist text never enters the key (albumKey splits it).
        assert(!albumKeyOf(item)!!.contains("&"))
    }

    @Test fun missingAlbumArtistUsesFirstSplitSongArtist() {
        val item = SongItem(
            id = "1", title = "Song",
            artists = listOf(ArtistRef("a", "周杰伦"), ArtistRef("b", "林俊杰")),
            album = AlbumRef("9", "Album"),
            source = Source.KUWO,
            artistText = "周杰伦&林俊杰",
        )
        assertEquals("周杰伦", albumArtistName(item))
        assertEquals(albumKey("周杰伦", "Album"), albumKeyOf(item))
    }

    @Test fun missingAlbumProducesNoKey() {
        val item = SongItem(id = "1", title = "Song", source = Source.LOCAL, album = AlbumRef(null, "<unknown>"))
        assertNull(albumKeyOf(item))
        assertNull(albumKeyOf(SongItem(id = "2", title = "Song", source = Source.LOCAL)))
    }

    @Test fun pickSourceAlbumIdHonorsOrder() {
        val ids = """{"KUWO":"1","NETEASE":"2"}"""
        assertEquals(Source.NETEASE to "2", pickSourceAlbumId(ids, listOf(Source.NETEASE, Source.KUWO)))
        assertEquals(Source.KUWO to "1", pickSourceAlbumId(ids, listOf(Source.KUWO, Source.NETEASE)))
        assertNull(pickSourceAlbumId(ids, listOf(Source.QQ)))
    }
}
