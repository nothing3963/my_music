package com.github.nothing3963.music.playback

import com.github.nothing3963.music.db.dbKeyOf
import com.github.nothing3963.music.db.songKey
import com.github.nothing3963.music.db.splitArtistNames
import com.github.nothing3963.music.models.SongItem

/**
 * Library key for a queue entry described only by MediaMetadata fields.
 * The artist field joins all artists (", " separator), so only the primary
 * artist takes part in the key, matching [SongItem] identity via [dbKeyOf].
 */
internal fun metadataQueueSongKey(title: String?, artist: String?, album: String?): String {
    val primary = splitArtistNames(artist).firstOrNull()
    return songKey(title.orEmpty(), primary, album)
}

/** Whether [item] is already in the queue, by playback mediaId or by library song key. */
internal fun isInQueue(
    item: SongItem,
    existingMediaIds: Set<String>,
    existingSongKeys: Set<String>
): Boolean = item.mediaId() in existingMediaIds || dbKeyOf(item) in existingSongKeys

/**
 * Drops items already present in the queue (by mediaId or library song key,
 * so the same recording from a different source is also ignored) and removes
 * duplicates inside [items] itself, keeping the first occurrence.
 */
internal fun filterNotInQueue(
    items: List<SongItem>,
    existingMediaIds: Set<String>,
    existingSongKeys: Set<String>
): List<SongItem> {
    val seenMediaIds = existingMediaIds.toMutableSet()
    val seenSongKeys = existingSongKeys.toMutableSet()
    return items.filter { item ->
        // Add to both sets unconditionally (no short-circuit): a dropped
        // duplicate must still register its key so later copies drop too.
        val freshId = seenMediaIds.add(item.mediaId())
        val freshKey = seenSongKeys.add(dbKeyOf(item))
        freshId && freshKey
    }
}
