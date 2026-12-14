package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Offline checks for the shared cross-source song matcher. */
class SongMatchTest {

    private fun song(id: String, title: String, artist: String? = null, album: String? = null) =
        SongItem(
            id = id,
            title = title,
            source = Source.KUWO,
            artists = artist?.let { listOf(ArtistRef(null, it)) } ?: emptyList(),
            album = album?.let { AlbumRef(null, it) }
        )

    @Test
    fun requiresTheSameTitle() {
        assertNull(bestSongMatch(listOf(song("1", "Other Song", "Artist")), "Wanted", "Artist"))
    }

    @Test
    fun titleMatchIsCaseAndWidthInsensitive() {
        assertEquals("1", bestSongMatch(listOf(song("1", "ＷＡＮＴＥＤ")), "wanted")?.id)
    }

    @Test
    fun prefersArtistMatchOverTheFirstResult() {
        val results = listOf(
            song("1", "Wanted", "Cover Band"),
            song("2", "Wanted", "Original Artist")
        )
        assertEquals("2", bestSongMatch(results, "Wanted", "Original Artist")?.id)
    }

    @Test
    fun albumBreaksAnArtistTie() {
        val results = listOf(
            song("1", "Wanted", "Artist", "Single"),
            song("2", "Wanted", "Artist", "Album")
        )
        assertEquals("2", bestSongMatch(results, "Wanted", "Artist", "Album")?.id)
    }

    @Test
    fun usesArtistTextWhenArtistRefsAreMissing() {
        val results = listOf(
            song("1", "Wanted", "Someone"),
            song("2", "Wanted").copy(artistText = "Target")
        )
        assertEquals("2", bestSongMatch(results, "Wanted", "Target")?.id)
    }

    @Test
    fun keepsSourceOrderOnTies() {
        val results = listOf(song("1", "Wanted"), song("2", "Wanted"))
        assertEquals("1", bestSongMatch(results, "Wanted")?.id)
    }
}
