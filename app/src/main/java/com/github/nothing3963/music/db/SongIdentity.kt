package com.github.nothing3963.music.db

import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.models.SongItem
import com.luhuiguo.chinese.Converter
import java.util.Locale

/**
 * Library song identity: normalized title + primary artist + album.
 * The same recording on the same album merges across sources; different
 * albums (potentially different masters/covers) stay separate.
 * Per-source raw ids needed for playback live in `Song.sourceIds`.
 */
internal fun normalizeKeyPart(s: String): String {
    val sb = StringBuilder(s.length)
    for (ch in s) {
        val half = when {
            ch == '\u3000' -> ' '
            ch.code in 0xFF01..0xFF5E -> (ch.code - 0xFEE0).toChar()
            else -> ch
        }
        // Normalization keys ignore all whitespace; display text is untouched.
        // Char.isWhitespace() covers ASCII space, ideographic space, NBSP, etc.
        if (half.isWhitespace()) continue
        // 繁->简, character by character. `Converter.SIMPLIFIED` is an enum
        // singleton whose char map is loaded once at class init; convert(char)
        // is a pure, stateless, thread-safe lookup (U+4E00..U+9FA5 -> simplified).
        sb.append(Converter.SIMPLIFIED.convert(half))
    }
    return sb.toString()
        .uppercase(Locale.ROOT)
}

internal fun songKey(title: String, artist: String?, album: String?): String =
    listOf(
        normalizeKeyPart(title),
        normalizeKeyPart(artist.orEmpty()),
        normalizeKeyPart(album.orEmpty())
    ).joinToString("|")

internal fun primaryArtistName(item: SongItem): String? =
    item.artists.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: item.artistText

internal fun songKeyOf(item: SongItem): String =
    songKey(item.title, primaryArtistName(item), item.album?.title)

/** Library key for a [SongItem]: its DB key when loaded from DB, else computed from fields. */
internal fun dbKeyOf(item: SongItem): String = item.dbKey ?: songKeyOf(item)

/** Album counts as missing when blank or the MediaStore "<unknown>" placeholder (untagged local files). */
internal fun isMissingAlbum(album: String?): Boolean =
    normalizeKeyPart(album.orEmpty()).let { it.isEmpty() || it.equals("<unknown>", ignoreCase = true) }

/** Normalized "title|primaryArtist|" prefix of a library key (album part excluded). */
internal fun songKeyPrefix(title: String, artist: String?): String =
    "${normalizeKeyPart(title)}|${normalizeKeyPart(artist.orEmpty())}|"

/** Escapes LIKE wildcards so [pattern] matches [literal] prefix text literally. */
internal fun escapeLikePattern(literal: String): String = buildString {
    for (ch in literal) {
        if (ch == '\\' || ch == '%' || ch == '_') append('\\')
        append(ch)
    }
}

/**
 * Picks the existing library row an incoming song should merge into, given all
 * rows sharing the "title|artist|" prefix. When one side lacks album info the
 * merge is allowed only when the target is unambiguous: a single candidate
 * with a real album when the incoming album is missing (preferring a row that
 * already carries this source when several exist), or a single blank-album
 * row when the incoming album is present. Different real albums never merge.
 */
internal fun pickMergeCandidate(
    exactKey: String,
    prefix: String,
    albumMissing: Boolean,
    sourceName: String?,
    candidates: List<Song>
): Song? {
    fun albumPart(s: Song): String =
        if (s.id.startsWith(prefix)) s.id.substring(prefix.length) else ""
    val withAlbum = candidates.filter {
        val r = albumPart(it)
        r.isNotEmpty() && !r.equals("<unknown>", ignoreCase = true)
    }
    val blankish = candidates.filter {
        val r = albumPart(it)
        r.isEmpty() || r.equals("<unknown>", ignoreCase = true)
    }
    return if (albumMissing) {
        when {
            withAlbum.size == 1 -> withAlbum[0]
            withAlbum.size > 1 -> {
                val sameSource = if (sourceName == null) emptyList()
                else withAlbum.filter { parseSourceIds(it.sourceIds).containsKey(sourceName) }
                if (sameSource.size == 1) sameSource[0]
                else candidates.firstOrNull { it.id == exactKey } ?: blankish.firstOrNull()
            }
            else -> candidates.firstOrNull { it.id == exactKey } ?: blankish.firstOrNull()
        }
    } else {
        candidates.firstOrNull { it.id == exactKey }
            ?: if (blankish.size == 1) blankish[0] else null
    }
}

/**
 * Finds the existing library row for title/artist/album, applying the
 * missing-album merge rule (see [pickMergeCandidate]). Null when the song is
 * new (or the missing-album match is ambiguous).
 */
internal suspend fun resolveExistingSong(
    dao: SongDao,
    title: String,
    artist: String?,
    album: String?,
    sourceName: String?
): Song? {
    val missing = isMissingAlbum(album)
    val exactKey = songKey(title, artist, if (missing) null else album)
    val prefix = songKeyPrefix(title, artist)
    val candidates = dao.getByKeyPrefix(escapeLikePattern(prefix) + "%")
    return pickMergeCandidate(exactKey, prefix, missing, sourceName, candidates)
}
