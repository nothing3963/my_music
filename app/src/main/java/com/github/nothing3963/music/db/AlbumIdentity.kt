package com.github.nothing3963.music.db

import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source

/**
 * Album identity in the library DB is the normalized "albumArtist|album title"
 * pair: the same real-world album from different sources merges into one row,
 * even when each source uses a different catalog id. Raw per-source album ids
 * (needed to open that source's album page) live in [entities.Album.sourceIds]
 * as a small JSON map, exactly like artists and songs.
 *
 * The key intentionally reuses [normalizeKeyPart] from SongIdentity so the
 * album part of a song key and the album row key are derived identically.
 * Album artist text is split with [splitArtistNames]; only the first individual
 * name is used, so a combined "周杰伦&林俊杰" never enters the key.
 */
internal fun firstAlbumArtist(raw: String?): String? = splitArtistNames(raw).firstOrNull()

internal fun albumKey(artist: String?, title: String?): String =
    listOf(normalizeKeyPart(firstAlbumArtist(artist).orEmpty()), normalizeKeyPart(title.orEmpty()))
        .joinToString("|")

/**
 * Album artist with the conventional fallback to the song's first (split)
 * artist, then its raw artist text. Never returns a multi-name string.
 */
internal fun albumArtistName(item: SongItem): String? =
    firstAlbumArtist(item.albumArtist)
        ?: item.artists.firstOrNull()?.name?.let { firstAlbumArtist(it) }
        ?: firstAlbumArtist(item.artistText)

/** Library album key for [item], or null when it carries no usable album title. */
internal fun albumKeyOf(item: SongItem): String? =
    item.album?.title?.takeIf { !isMissingAlbum(it) }
        ?.let { albumKey(albumArtistName(item), it) }

/** First (source, raw album id) present in [sourceIdsJson] following [order]. */
internal fun pickSourceAlbumId(sourceIdsJson: String?, order: List<Source>): Pair<Source, String>? =
    pickSourceArtistId(sourceIdsJson, order)
