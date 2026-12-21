package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.ArtistRef
import com.luhuiguo.chinese.Converter
import java.util.Locale

/**
 * Identity-key helpers shared by the source plugins. [normalizeKeyPart] mirrors
 * `db.normalizeKeyPart` (same algorithm: halfwidth fold, whitespace drop,
 * traditional->simplified, uppercase) — keep the two in sync; the db package
 * cannot be depended on by pure-JVM plugin modules.
 */
fun normalizeKeyPart(s: String): String {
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
