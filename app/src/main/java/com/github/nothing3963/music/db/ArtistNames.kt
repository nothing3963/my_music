package com.github.nothing3963.music.db

import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.SongItem

/**
 * Multi-artist text handling shared by network parsing, local tags, library
 * persistence and display.
 *
 * Some sources concatenate singers with `&` (e.g. "周杰伦&林俊杰"). A literal
 * `&` is meaningful inside all-Latin artist names ("Simon & Garfunkel"), so it
 * is kept only when **none** of the parts is a Chinese name. If any part is a
 * Chinese name — all-Chinese ("周杰伦&林俊杰"), Chinese&Latin ("周杰伦&Jay") or
 * Latin&Chinese ("Jay&周杰伦") — the `&` is treated as a separator. Once split,
 * the display form always uses the fullwidth comma `，` and the song is linked
 * to each artist separately in the library DB.
 */
private val CJK_CHAR = Regex("[\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF]")
private val LATIN_LETTER = Regex("[A-Za-z]")

/** True for names made of Chinese characters (no Latin letters), e.g. 周杰伦 / 五月天. */
fun isChineseArtistName(name: String): Boolean {
    val trimmed = name.trim()
    return trimmed.isNotEmpty() && CJK_CHAR.containsMatchIn(trimmed) && !LATIN_LETTER.containsMatchIn(trimmed)
}

/**
 * Splits a raw artist string into individual names.
 * `&`/`＆` split when at least one segment is a Chinese name; the comma
 * separators (`,`, `，`, `、`) always split. An all-Latin string such as
 * "Simon & Garfunkel" keeps its literal ampersand.
 */
fun splitArtistNames(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    val text = raw.trim()
    val ampParts = text.split('&', '＆').map { it.trim() }
    val ampIsSeparator = ampParts.size > 1 && ampParts.any { isChineseArtistName(it) }
    val pieces = if (ampIsSeparator) {
        ampParts.flatMap { it.split(',', '，', '、') }
    } else {
        text.split(',', '，', '、')
    }
    return pieces.map { it.trim() }
        .filter { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
}

/** Canonical display form: individual names joined by `，`; `&` never leaks through for Chinese names. */
fun normalizeArtistText(raw: String?): String {
    val names = splitArtistNames(raw)
    return if (names.isEmpty()) raw?.trim().orEmpty() else names.joinToString("，")
}

/** Splits raw text into id-less ArtistRefs (one per name). */
fun artistRefsFrom(raw: String?): List<ArtistRef> =
    splitArtistNames(raw).map { ArtistRef(null, it) }

/** Display text for a song item, preferring its artist list and falling back to the raw text. */
fun artistDisplayText(artists: List<ArtistRef>, fallback: String?): String {
    val names = artists.flatMap { splitArtistNames(it.name) }
    return if (names.isEmpty()) normalizeArtistText(fallback) else names.joinToString("，")
}

/**
 * Returns a copy whose artist list and raw text are split/normalized.
 * A source artist id is kept only when its name did not split into several
 * artists (one id cannot address several artist pages).
 */
fun SongItem.withNormalizedArtists(): SongItem {
    val split = artists.flatMap { ref ->
        val names = splitArtistNames(ref.name)
        if (names.isEmpty()) listOf(ref)
        else names.map { name -> ArtistRef(if (names.size == 1) ref.id else null, name) }
    }
    val normalizedText = normalizeArtistText(artistText)
    return if (split == artists && normalizedText == artistText) this
    else copy(artists = split, artistText = normalizedText.ifBlank { artistText })
}
