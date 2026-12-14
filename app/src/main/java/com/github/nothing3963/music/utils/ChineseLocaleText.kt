package com.github.nothing3963.music.utils

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import com.luhuiguo.chinese.Converter
import java.util.Locale

/**
 * Dynamic (non-string-resource) Chinese text follows the app's display
 * language: Simplified stays Simplified, Traditional is converted from
 * Simplified source text (and already-Traditional text is left alone).
 * English and other locales return the input unchanged.
 *
 * Conversion is intentionally display-only: never apply it to DB keys,
 * search/normalization keys, file paths or network ids.
 */
object ChineseLocaleText {
    private data class CacheKey(val text: String, val traditional: Boolean)

    /** Small LRU cache: long lists repeat names, and the converter allocates
     *  StringReader/StringWriter per call. Bounded so it cannot grow without limit. */
    private val cache = object : LinkedHashMap<CacheKey, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, String>?): Boolean = size > 512
    }

    /** True when [locale] is a Chinese locale that should use Traditional characters. */
    fun isTraditional(locale: Locale): Boolean = AppLocale.codeOf(locale) == AppLocale.TRADITIONAL

    /** True when [locale] is either Simplified or Traditional Chinese. */
    fun isChinese(locale: Locale): Boolean = when (locale.language) {
        "zh" -> true
        else -> locale.script.equals("Hant", ignoreCase = true) ||
            locale.script.equals("Hans", ignoreCase = true)
    }

    /** Convert [text] for display under [locale]. */
    fun convert(text: String?, locale: Locale): String? {
        if (text.isNullOrEmpty()) return text
        val traditional = isTraditional(locale)
        if (!traditional && !isChinese(locale)) return text

        val key = CacheKey(text, traditional)
        synchronized(cache) {
            cache[key]?.let { return it }
        }
        val converted = if (traditional) {
            Converter.TRADITIONAL.convert(text)
        } else {
            // Simplified display: normalize any Traditional-only content back.
            Converter.SIMPLIFIED.convert(text)
        }
        synchronized(cache) { cache[key] = converted }
        return converted
    }

    /** Non-null variant for Compose Text / common display call sites. */
    fun orEmpty(text: String?, locale: Locale): String = convert(text, locale) ?: ""
}

/** Remember-free helper: current locale from the localized CompositionLocal context. */
@Composable
@ReadOnlyComposable
fun displayText(text: String?): String =
    ChineseLocaleText.orEmpty(text, LocalContext.current.resources.configuration.locales[0])

/** Convert a whole list for chained display, keeping nulls as empty strings. */
@Composable
@ReadOnlyComposable
fun displayTexts(items: List<String?>): List<String> = items.map { displayText(it) }

/** Convert text for a Text composable while preserving annotations if needed later. */
@Composable
@ReadOnlyComposable
fun displayAnnotated(text: AnnotatedString): AnnotatedString =
    AnnotatedString(displayText(text.text))
