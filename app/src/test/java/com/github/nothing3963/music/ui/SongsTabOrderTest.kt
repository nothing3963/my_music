package com.github.nothing3963.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SongsTabOrderTest {
    @Test fun blankUsesDefaultOrder() {
        assertEquals(DEFAULT_SONGS_TAB_ORDER, parseSongsTabOrder(null))
        assertEquals(DEFAULT_SONGS_TAB_ORDER, parseSongsTabOrder(""))
    }

    @Test fun customOrderIsPreserved() {
        val custom = listOf(SongsTab.ALBUMS, SongsTab.LIBRARY, SongsTab.LIKED, SongsTab.PLAYLISTS, SongsTab.DOWNLOADS, SongsTab.ARTISTS)
        assertEquals(custom, parseSongsTabOrder("ALBUMS,LIBRARY,LIKED,PLAYLISTS,DOWNLOADS,ARTISTS"))
    }

    @Test fun invalidAndDuplicateEntriesAreRepaired() {
        val parsed = parseSongsTabOrder(" liked ,NOPE,liked,ARTISTS")
        assertEquals(listOf(SongsTab.LIKED, SongsTab.ARTISTS, SongsTab.LIBRARY, SongsTab.PLAYLISTS, SongsTab.DOWNLOADS, SongsTab.ALBUMS), parsed)
    }

    @Test fun moveSwapsWithNeighbour() {
        assertEquals(
            listOf(SongsTab.PLAYLISTS, SongsTab.LIBRARY, SongsTab.LIKED, SongsTab.DOWNLOADS, SongsTab.ARTISTS, SongsTab.ALBUMS),
            moveSongsTab(DEFAULT_SONGS_TAB_ORDER, SongsTab.LIBRARY, 1)
        )
        assertEquals(
            listOf(SongsTab.LIBRARY, SongsTab.LIKED, SongsTab.PLAYLISTS, SongsTab.DOWNLOADS, SongsTab.ARTISTS, SongsTab.ALBUMS),
            moveSongsTab(DEFAULT_SONGS_TAB_ORDER, SongsTab.LIKED, -1)
        )
    }

    @Test fun moveAtEdgesIsNoOp() {
        assertEquals(DEFAULT_SONGS_TAB_ORDER, moveSongsTab(DEFAULT_SONGS_TAB_ORDER, SongsTab.LIBRARY, -1))
        assertEquals(DEFAULT_SONGS_TAB_ORDER, moveSongsTab(DEFAULT_SONGS_TAB_ORDER, SongsTab.ALBUMS, 1))
    }

    @Test fun formatRoundTrips() {
        assertEquals(DEFAULT_SONGS_TAB_ORDER, parseSongsTabOrder(formatSongsTabOrder(DEFAULT_SONGS_TAB_ORDER)))
    }
}
