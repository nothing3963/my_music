package com.github.nothing3963.music.utils

import java.util.Locale

/**
 * Central mapping between the persisted language code (Settings.Language)
 * and the Locale used to pick Android string resources.
 *
 * Keeping this in one place matters for Chinese: both Simplified and
 * Traditional have language == "zh", so a bare language check cannot tell
 * them apart (and would refuse to recreate the Activity when switching).
 */
object AppLocale {
    const val FOLLOW_SYSTEM = ""
    const val SIMPLIFIED = "ZH"
    const val TRADITIONAL = "TW"
    const val ENGLISH = "EN"

    /** Resolve a stored code to a Locale. A blank code follows [fallback]. */
    fun from(code: String, fallback: Locale): Locale = when (code.trim().uppercase(Locale.ROOT)) {
        ENGLISH -> Locale.ENGLISH
        TRADITIONAL -> Locale.TRADITIONAL_CHINESE
        SIMPLIFIED -> Locale.SIMPLIFIED_CHINESE
        else -> when {
            fallback.language != "zh" -> Locale.ENGLISH
            fallback.script.equals("Hant", ignoreCase = true) ||
                fallback.country in setOf("TW", "HK", "MO") -> Locale.TRADITIONAL_CHINESE
            else -> Locale.SIMPLIFIED_CHINESE
        }
    }

    /** Normalize a Locale to one of the persisted codes so 简/繁 can be compared. */
    fun codeOf(locale: Locale): String = when {
        locale.language == "en" -> ENGLISH
        locale.language == "zh" -> if (
            locale.script.equals("Hant", ignoreCase = true) ||
            locale.country in setOf("TW", "HK", "MO")
        ) TRADITIONAL else SIMPLIFIED
        else -> locale.language.uppercase(Locale.ROOT)
    }
}
