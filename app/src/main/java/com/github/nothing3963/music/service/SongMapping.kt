package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.db.pickSourceArtistId
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER

/** DB row -> UI item: pick the display source from the merged source ids. */
fun Song.toItemLocal(): SongItem {
    val picked = pickSourceArtistId(sourceIds, DEFAULT_CANDIDATE_ORDER + Source.LOCAL)
    val (src, rawId) = picked ?: ((if (id.isNotEmpty() && id.all { it.isDigit() }) Source.KUWO else Source.YOUTUBE) to id)
    return SongItem(
        id = rawId, title = title, duration = duration, thumbnailUrl = thumbnailUrl,
        album = albumId?.let { AlbumRef(it, albumName) } ?: albumName?.let { AlbumRef(null, it) },
        source = src,
        dbKey = id,
        trackNumber = trackNumber,
        albumArtist = albumArtist,
        releaseYear = releaseYear
    )
}
