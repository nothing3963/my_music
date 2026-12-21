package com.github.nothing3963.music.playback

import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.github.nothing3963.music.models.AlbumRef

class QueueDedupTest {
    private fun song(id: String, source: Source, title: String = "Song", artist: String = "Artist", album: String? = "Album") =
        SongItem(id = id, title = title, artists = listOf(ArtistRef(null, artist)), album = AlbumRef(null, album), source = source)

    @Test fun sameMediaIdAlreadyInQueue() {
        val item = song("1", Source.YOUTUBE)
        assertTrue(isInQueue(item, setOf(item.mediaId()), emptySet()))
    }

    @Test fun sameSongDifferentSourceIgnored() {
        val existing = song("1", Source.YOUTUBE)
        val candidate = song("999", Source.KUWO)
        val existingKeys = setOf(metadataQueueSongKey(existing.title, existing.artists.first().name, existing.album?.title))
        assertTrue(isInQueue(candidate, setOf(existing.mediaId()), existingKeys))
    }

    @Test fun newSongNotInQueue() {
        val item = song("2", Source.YOUTUBE, title = "Other")
        assertFalse(isInQueue(item, setOf("YT:1"), setOf("SONG|ARTIST|ALBUM")))
    }

    @Test fun filterDropsExistingAndBatchDuplicates() {
        val a = song("1", Source.YOUTUBE, title = "A")
        val aDup = song("2", Source.KUWO, title = "A")
        val b = song("3", Source.QQ, title = "B")
        val c = song("4", Source.NETEASE, title = "C")
        val result = filterNotInQueue(listOf(a, aDup, b, c), setOf(a.mediaId()), setOf(metadataQueueSongKey("C", "Artist", "Album")))
        assertEquals(listOf(b), result)
    }

    @Test fun filterKeepsDistinctSongs() {
        val a = song("1", Source.YOUTUBE, title = "A")
        val b = song("3", Source.QQ, title = "B")
        assertEquals(listOf(a, b), filterNotInQueue(listOf(a, b), emptySet(), emptySet()))
    }
}
