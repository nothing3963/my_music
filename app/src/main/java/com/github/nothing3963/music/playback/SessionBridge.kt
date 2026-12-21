package com.github.nothing3963.music.playback

import android.content.Context
import android.webkit.CookieManager
import androidx.datastore.preferences.core.stringPreferencesKey
import com.github.nothing3963.music.network.SourceSession
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.flow.Flow

/**
 * Android-side persistence/capture for the pure [SourceSession] holders:
 * DataStore under `session.prefName` plus WebView cookie capture. Plugins
 * only read the held value via `session.current()`.
 */
object SessionBridge {
    private fun key(session: SourceSession) = stringPreferencesKey(session.prefName)

    fun observe(session: SourceSession, ctx: Context): Flow<String> = Prefs.flow(ctx, key(session), "")

    suspend fun load(session: SourceSession, ctx: Context) {
        session.setValue(Prefs.readAsync(ctx, key(session), ""))
    }

    /** Persists the cookie (null/blank clears the session) and updates the held value. */
    suspend fun update(session: SourceSession, ctx: Context, raw: String?) {
        val clean = SourceSession.sanitize(raw)
        Prefs.write(ctx, key(session), clean.orEmpty())
        session.setValue(clean)
    }

    /** Captures cookies from the embedded login WebView, stores them, and returns them. */
    suspend fun capture(session: SourceSession, ctx: Context): String {
        val cm = CookieManager.getInstance()
        val merged = SourceSession.mergeCookies(*session.cookieHosts.map { cm.getCookie(it) }.toTypedArray())
        update(session, ctx, merged)
        return merged
    }
}
