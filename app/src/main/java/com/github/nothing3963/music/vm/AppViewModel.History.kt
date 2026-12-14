package com.github.nothing3963.music.vm

import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.models.SongItem

// Thin forwards to HistoryService (service/); signatures unchanged for the UI.

/** Distinct songs by latest play (timestamp), with the total play count per song. */
suspend fun AppViewModel.historyWithTime(limit: Int = 200): List<Triple<SongItem, Long, Int>> =
    history.historyWithTime(limit)

/** Stats-top songs for the last [days] days. */
suspend fun AppViewModel.statsSongs(days: Int): List<SongItem> = history.statsSongs(days)

/** Stats-top artists for the last [days] days. */
suspend fun AppViewModel.statsArtists(days: Int): List<Pair<Artist, Long>> = history.statsArtists(days)
