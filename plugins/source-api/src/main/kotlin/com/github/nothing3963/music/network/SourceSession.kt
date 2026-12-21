package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.Source

/**
 * User-supplied login session for one source (cookie/token), as a plain
 * value holder. Persistence (DataStore), WebView capture and observation
 * live in the host (SessionBridge); plugins only read [current].
 * Protocol-level cookies (for example Kuwo's hardcoded web token or
 * NetEase's client cookie) stay private to their client and are
 * deliberately not exposed here.
 */
class SourceSession(
    val source: Source,
    /** DataStore preference name the host persists this session under. */
    val prefName: String,
    val loginUrl: String,
    val cookieHosts: List<String>,
    /** Whether the source settings page exposes this session to the user. */
    val showInSettings: Boolean = true
) {
    @Volatile
    private var value: String? = null

    fun current(): String? = value

    /** Replaces the held value (the host persists it separately); null/blank clears. */
    fun setValue(raw: String?) {
        value = sanitize(raw)
    }

    companion object {
        fun sanitize(value: String?): String? =
            value?.replace('\r', ' ')?.replace('\n', ' ')?.trim()?.takeIf { it.isNotEmpty() }

        /** Merges cookie strings (e.g. from several hosts); last value per name wins. */
        fun mergeCookies(vararg values: String?): String =
            values.filterNotNull().flatMap { it.split(';') }
                .map { it.trim() }.filter { it.contains('=') }
                .associateBy { it.substringBefore('=').trim() }
                .values.joinToString("; ")
    }
}
