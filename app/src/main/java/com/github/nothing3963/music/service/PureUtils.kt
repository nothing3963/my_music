package com.github.nothing3963.music.service

import com.github.nothing3963.music.db.normalizeKeyPart
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.network.KugouDescriptor
import com.github.nothing3963.music.network.KuwoDescriptor
import com.github.nothing3963.music.network.NetEaseDescriptor
import com.github.nothing3963.music.network.QqDescriptor
import com.github.nothing3963.music.network.YoutubeDescriptor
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
fun extractNetEasePlaylistId(url: String): String? = NetEaseDescriptor.playlistIdExtractor(url)

/** Extracts a QQ Music playlist (diss) id from a share URL. */
fun extractQqPlaylistId(url: String): String? = QqDescriptor.playlistIdExtractor(url)

/** Extracts a YouTube playlist id (list= parameter) from a share URL. */
fun extractYtPlaylistId(url: String): String? = YoutubeDescriptor.playlistIdExtractor(url)

/** Extracts a Kuwo playlist id from a Kuwo share URL/text, or a bare numeric id. */
fun extractKuwoPlaylistId(url: String): String? = KuwoDescriptor.playlistIdExtractor(url)

/** Extracts a Kugou songlist gcid from a share URL (`m.kugou.com/songlist/gcid_...`). */
fun extractKugouPlaylistId(url: String): String? = KugouDescriptor.playlistIdExtractor(url)
