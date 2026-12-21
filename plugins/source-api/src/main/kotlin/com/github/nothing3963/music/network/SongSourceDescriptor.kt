package com.github.nothing3963.music.network

import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import okhttp3.OkHttpClient

/**
 * Plugin self-description badge: a one-letter mark, background and
 * foreground ARGB colors (0xAARRGGBB). Kept as plain data so plugins stay
 * pure JVM; the host renders it with Compose Color.
 */
data class SourceBadge(val letter: String, val backgroundArgb: Long, val foregroundArgb: Long)

/**
 * Plugin self-description for its identity and localized name.
 *
 * Identity: sourceId is the stable stored identifier (prefs / DB
 * sourceIds / quality maps), [mediaIdPrefix] is the playback mediaId
 * prefix (e.g. "YT"). Both are owned by the plugin: renaming a plugin's
 * identity requires an explicit migration by the host, never a rename
 * that silently orphans stored data.
 *
 * Names: a plugin answers exactly one display name per request, for the
 * language tag the host passes. The plugin keeps its full language table
 * private and never hands the host every language at once; after a
 * language switch the host simply asks again with the new tag. Plugins
 * never depend on Android resources.
 */
data class SourceIdentity(
    val sourceId: String,
    val mediaIdPrefix: String,
    val badge: SourceBadge? = null,
) {
    companion object {
        /**
         * Picks the best name from a plugin-internal language table for
         * [languageTag] ("en", "zh-Hans", ...): exact -> base language ->
         * any zh entry -> [defaultName]. Shared by plugin descriptors so
         * the fallback order is consistent; the table itself stays private
         * inside each plugin and only the single chosen name leaves it.
         */
        fun nameFor(names: Map<String, String>, defaultName: String, languageTag: String?): String {
            val tag = languageTag?.trim()?.takeIf { it.isNotEmpty() } ?: return defaultName
            val normalized = tag.replace('_', '-')
            names[normalized]?.let { return it }
            names.entries.firstOrNull { it.key.equals(normalized, ignoreCase = true) }?.let { return it.value }
            val base = normalized.substringBefore('-')
            names.entries.firstOrNull { it.key.equals(base, ignoreCase = true) }?.let { return it.value }
            // zh covers both scripts; prefer the plugin's own zh entry order.
            if (base.equals("zh", ignoreCase = true)) {
                names.entries.firstOrNull { it.key.startsWith("zh", ignoreCase = true) }?.let { return it.value }
            }
            return defaultName
        }
    }
}

/** A QR login ticket created by [QrLoginProvider.qrLoginCreate]. */
data class QrLogin(val key: String, val image: String?)

/** Poll result for a QR login (status 1 = waiting, 2 = scanned, 4 = success, 0 = expired). */
data class QrStatus(val status: Int, val token: String? = null, val userid: String? = null)

/** Optional QR-code login support a source client may offer (Kugou, QQ, NetEase). */
interface QrLoginProvider {
    suspend fun qrLoginCreate(): QrLogin?
    suspend fun qrLoginCheck(key: String): QrStatus?

    /** Cookie string the host should persist into the session on success; null when not applicable. */
    fun qrLoginCookie(status: QrStatus): String?
}

/** Host-provided callbacks handed to descriptors at client creation. */
class HostHooks(
    /** Kuwo Bodian fallback toggle, read live on each use. */
    val kuwoUseBodian: () -> Boolean = { true },
    /** Kugou playlist import via the third-party 7A API, read live on each use. */
    val kugouUse7aApi: () -> Boolean = { false },
    /** QQ playlist import via the third-party 7A API, read live on each use. */
    val qqUse7aApi: () -> Boolean = { false },
    /** Kugou import when not logged in: true = ignore the source entirely, read live. */
    val kugouIgnoreWhenLoggedOut: () -> Boolean = { false },
    /** QQ when not logged in: true = ignore the source entirely, read live. */
    val qqIgnoreWhenLoggedOut: () -> Boolean = { false },
    /** YouTube visitor-data readiness gate, invoked before innertube calls. */
    val ensureReady: suspend () -> Unit = {},
)

/**
 * Plugin descriptor for one song source: knows how to build its client,
 * where its login session persists, how to extract playlist ids from
 * share URLs, and the few source-specific operations the host previously
 * reached through concrete client types (YouTube home browse / next
 * queue / visitor-data lifecycle, Kugou QR login).
 */
interface SongSourceDescriptor {
    val source: Source

    /**
     * Plugin-owned identity + localized names (see [SourceIdentity]).
     * Every network plugin must provide one; [sourceId] must agree with
     * the [Source] enum name the plugin is registered under (host asserts).
     */
    val identity: SourceIdentity

    /** Stable stored identifier of this source (prefs / DB). */
    val sourceId: String get() = identity.sourceId

    /** Prefix used in playback mediaIds (e.g. "YT", "KUWO"). */
    val mediaIdPrefix: String get() = identity.mediaIdPrefix

    /** Optional one-letter badge rendered by the host (import page, lists). */
    val badge: SourceBadge? get() = identity.badge

    /**
     * Display name for exactly one language: the host passes its current
     * UI language tag ("en", "zh-Hans", ...) and the plugin returns the
     * single matching name (falling back internally as it sees fit). The
     * host never receives the plugin's whole language table, and after a
     * language switch it calls this again with the new tag.
     */
    fun localizedName(languageTag: String?): String

    /** DataStore preference name for the login cookie, or null when the source has no login session. */
    val sessionPrefName: String?

    /** Web login page URL for cookie capture (session sources only). */
    val loginUrl: String?

    /** Hosts whose WebView cookies are merged into the session (session sources only). */
    val cookieHosts: List<String>

    /** Whether the source settings page exposes this session to the user. */
    val showSessionInSettings: Boolean get() = true

    /** Lyrics resolve through the shared LyricsClient.fetch instead of the client's own lyrics(). */
    val lyricsViaFetchClient: Boolean get() = false

    /** Builds the client. [previous] is this source's prior instance (state carry-over on proxy rebuild). */
    fun create(http: OkHttpClient, previous: SongSource?, session: SourceSession?, hooks: HostHooks): SongSource

    /** Post-creation hook (runs on every rebuild). */
    fun configure(client: SongSource, hooks: HostHooks) {}

    /** Releases client resources (e.g. YouTube's ktor HttpClient) before a rebuild replaces it. */
    fun close(client: SongSource) {}

    /** Extracts a playlist id (for import) from a share URL/text. */
    fun playlistIdExtractor(url: String): String? = null

    /** QR login provider for this source's client, when supported. */
    fun qrLogin(client: SongSource): QrLoginProvider? = null

    /** Home browse fill (YouTube); null = host uses its generic fill. */
    suspend fun homeFill(client: SongSource): List<SongItem>? = null

    /** Next-queue/related songs (YouTube); null = none. */
    suspend fun nextQueue(client: SongSource, videoId: String, playlistId: String?): List<SongItem>? = null

    /** Fetches a fresh session token (YouTube visitorData). */
    suspend fun fetchSessionToken(client: SongSource): String? = null

    /** Current session token (YouTube visitorData). */
    fun sessionToken(client: SongSource): String? = null

    /** Applies a session token (YouTube visitorData). */
    fun applySessionToken(client: SongSource, token: String?) {}

    /** Applies host-loaded credentials (YouTube visitorData/cookie/account). */
    fun applyCredentials(client: SongSource, visitorData: String?, cookie: String?, accountName: String?) {}
}
