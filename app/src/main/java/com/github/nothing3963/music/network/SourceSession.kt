package com.github.nothing3963.music.network

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.flow.Flow

/**
 * User-supplied login session for one source (cookie/token). A source owns
 * its instance and decides how to use it. Protocol-level cookies (for example
 * Kuwo's hardcoded web token or NetEase's client cookie) stay private to their
 * client and are deliberately not exposed here.
 */
class SourceSession(
    val source: Source,
    private val prefKey: Preferences.Key<String>,
    val loginUrl: String,
    private val cookieHosts: List<String>,
    /** Whether the source settings page exposes this session to the user. */
    val showInSettings: Boolean = true
) {
    @Volatile
    private var value: String? = null

    fun current(): String? = value

    fun observe(ctx: Context): Flow<String> = Prefs.flow(ctx, prefKey, "")

    suspend fun load(ctx: Context) {
        value = sanitize(Prefs.readAsync(ctx, prefKey, ""))
    }

    /** Replaces the stored cookie; null/blank clears the session. */
    suspend fun update(ctx: Context, raw: String?) {
        val clean = sanitize(raw)
        Prefs.write(ctx, prefKey, clean.orEmpty())
        value = clean
    }

    /** Captures cookies from the embedded login WebView, stores them, and returns them. */
    suspend fun capture(ctx: Context): String {
        val cm = android.webkit.CookieManager.getInstance()
        val merged = mergeCookies(*cookieHosts.map { cm.getCookie(it) }.toTypedArray())
        update(ctx, merged)
        return merged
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
