package com.github.nothing3963.music.db

import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.models.SongItem

/** Host-side conversion from a network [SongItem] to a library [Song] row. */
    fun SongItem.toSong(liked: Boolean = false): Song = Song(
        id = dbKey ?: com.github.nothing3963.music.db.songKeyOf(this),
        title = title,
        duration = duration,
        thumbnailUrl = thumbnailUrl,
        albumId = album?.id,
        albumName = album?.title,
        trackNumber = trackNumber,
        albumArtist = albumArtist,
        releaseYear = releaseYear,
        liked = liked,
        totalPlayTime = 0L,
        isTrash = false,
        downloadState = 0,
        createDate = System.currentTimeMillis(),
        modifyDate = System.currentTimeMillis(),
        sourceIds = com.github.nothing3963.music.db.mergeSourceIds(null, source.name, id)
    )

