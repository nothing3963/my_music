package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.normalizeKeyPart
import com.github.nothing3963.music.models.SongItem
import java.io.File

/** MediaStore may encode multi-disc tracks as disc*1000 + track. */
fun normalizeTrack(track: Int): Int = when {
    track <= 0 -> 0
    track >= 1000 -> track % 1000
    else -> track
}

/** Whether a local file passes the minimum-size filter (unknown size 0 is kept). */
fun passesLocalMinSize(sizeBytes: Long, minMb: Int): Boolean {
    if (minMb <= 0 || sizeBytes <= 0L) return true
    return sizeBytes >= minMb * 1024L * 1024L
}

/** Whether a local file passes the minimum-duration filter (unknown duration 0 is kept). */
fun passesLocalMinDuration(durationMs: Long, minSec: Int): Boolean {
    if (minSec <= 0 || durationMs <= 0L) return true
    return durationMs >= minSec * 1000L
}

/**
 * Scores a search candidate against the known song identity for the broad
 * fallback in song-info refresh: artist agreement scores 2, album agreement 1.
 */
fun matchScore(candidate: SongItem, baseArtistParts: List<String>, baseAlbum: String): Int {
    var score = 0
    if (candidate.artists.any { a ->
            baseArtistParts.any { bn ->
                normalizeKeyPart(a.name) == normalizeKeyPart(bn)
            }
        }
    ) score += 2
    if (baseAlbum.isNotBlank() &&
        normalizeKeyPart(candidate.album?.title.orEmpty()) == normalizeKeyPart(baseAlbum)
    ) {
        score += 1
    }
    return score
}

fun sanitizeDownloadName(raw: String, ext: String): String {
    var name = raw.trim().substringAfterLast('/').substringAfterLast('\\')
        .replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trimEnd('.')
    if (name.isBlank()) return ""
    if (!name.endsWith(".$ext", ignoreCase = true)) name += ".$ext"
    return name.takeIf { it.length > ext.length + 1 } ?: ""
}

fun uniqueDownloadFile(dir: File, desiredName: String): File {
    val candidate = File(dir, desiredName)
    if (!candidate.exists() || candidate.length() == 0L) return candidate
    val ext = desiredName.substringAfterLast('.', "")
    val hasExt = ext.isNotBlank() && desiredName.contains('.')
    val base = if (hasExt) desiredName.dropLast(ext.length + 1) else desiredName
    var i = 1
    while (true) {
        val name = if (hasExt) "$base ($i).$ext" else "$base ($i)"
        val f = File(dir, name)
        if (!f.exists() || f.length() == 0L) return f
        i++
    }
}

/** Extracts a NetEase playlist id from a share URL (music.163.com / 163cn.tv short link target). */
fun extractNetEasePlaylistId(url: String): String? {
    val lower = url.lowercase()
    if (!lower.contains("163.com") && !lower.contains("163cn.tv")) return null
    if (!lower.contains("playlist")) return null
    return Regex("""playlist[/?#]*\?id=(\d+)|playlist/(\d+)|[?&]id=(\d+)""").find(url)?.let { m ->
        listOfNotNull(m.groupValues.getOrNull(1), m.groupValues.getOrNull(2), m.groupValues.getOrNull(3))
            .firstOrNull { it.isNotEmpty() }
    }
}

/** Extracts a QQ Music playlist (diss) id from a share URL. */
fun extractQqPlaylistId(url: String): String? {
    val lower = url.lowercase()
    if (!lower.contains("qq.com")) return null
    if (!lower.contains("playlist")) return null
    return Regex("""playlist/(\d+)|[?&]id=(\d+)""").find(url)?.let { m ->
        listOfNotNull(m.groupValues.getOrNull(1), m.groupValues.getOrNull(2))
            .firstOrNull { it.isNotEmpty() }
    }
}

/** Extracts a YouTube playlist id (list= parameter) from a share URL. */
fun extractYtPlaylistId(url: String): String? {
    val lower = url.lowercase()
    if (!lower.contains("youtube.com") && !lower.contains("youtu.be")) return null
    return Regex("""[?&]list=([A-Za-z0-9_-]+)""").find(url)?.groupValues?.get(1)
        ?.takeIf { it.length >= 8 }
}

/** Extracts a Kuwo playlist id from a Kuwo share URL/text, or a bare numeric id. */
fun extractKuwoPlaylistId(url: String): String? {
    val trimmed = url.trim()
    if (trimmed.isNotEmpty() && trimmed.all { it.isDigit() }) return trimmed
    // The host check and the [?&] boundary keep foreign links such as m.kugou.com's ?uid= from matching.
    if (!trimmed.lowercase().contains("kuwo.cn")) return null
    return Regex("(?i)(?:[?&])(?:playlistid|pid|id)=(\\d+)|/playlists?/(\\d+)")
        .find(trimmed)?.let { m ->
            // Unmatched groups surface as "" (not null), so skip blanks.
            listOfNotNull(m.groupValues.getOrNull(1), m.groupValues.getOrNull(2))
                .firstOrNull { it.isNotEmpty() }
        }
}

/** Extracts a Kugou songlist gcid from a share URL (`m.kugou.com/songlist/gcid_...`). */
fun extractKugouPlaylistId(url: String): String? {
    val trimmed = url.trim()
    if (!trimmed.lowercase().contains("kugou.com")) return null
    return Regex("""songlist/(gcid_[A-Za-z0-9]+)""").find(trimmed)?.groupValues?.get(1)
        ?: Regex("""[?&](?:gcid|global_collection_id)=([A-Za-z0-9_]+)""").find(trimmed)?.groupValues?.get(1)
}
