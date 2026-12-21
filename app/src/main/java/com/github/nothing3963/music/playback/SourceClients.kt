package com.github.nothing3963.music.playback

import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.HostHooks
import com.github.nothing3963.music.network.KugouDescriptor
import com.github.nothing3963.music.network.KuwoDescriptor
import com.github.nothing3963.music.network.NetEaseDescriptor
import com.github.nothing3963.music.network.QqDescriptor
import com.github.nothing3963.music.network.SongSource
import com.github.nothing3963.music.network.SongSourceDescriptor
import com.github.nothing3963.music.network.SourceBadge
import com.github.nothing3963.music.network.SourceSession
import com.github.nothing3963.music.network.YoutubeDescriptor
import com.github.nothing3963.music.network.Capability
import okhttp3.OkHttpClient
import java.util.Locale

/**
 * Host-cached snapshot of one plugin descriptor's static details.
 *
 * These fields never change at runtime (a plugin's identity, badge, session
 * wiring and lyrics routing are fixed by its code), so the host reads them
 * once from the descriptor and answers every later lookup from this
 * snapshot instead of re-reading the plugin object. Only the localized
 * [name] is language-dependent: it is refilled from the plugin when the
 * language tag changes (see [SourceClients.localizedNamePairs]).
 *
     * Behavioural hooks that take a live client (`create`, `configure`,
     * `playlistIdExtractor`, `qrLogin`, `homeFill`, token accessors, ...) are
     * deliberately NOT part of the snapshot — they stay on the descriptor.
     *
     * [capabilities] is the one exception: it lives on the live client, so the
     * snapshot records it only while the client is loaded. When the source is
     * disabled (globally or per-source), the client is unloaded and this
     * snapshot is trimmed to ID/name only — the remaining static identity data
     * the settings page still needs to render the source's on/off switch —
     * with capabilities empty, so a disabled source advertises nothing.
     */
data class SourceDescriptorInfo(
    /** Owning plugin descriptor (behavioral hooks stay here). */
    val descriptor: SongSourceDescriptor,
    /** Stored identifier (prefs / DB), e.g. "KUWO". */
    val sourceId: String,
    /** Source kind this plugin is registered under. */
    val source: Source,
    /** Playback mediaId prefix, e.g. "KUWO". */
    val mediaIdPrefix: String,
    /** One-letter badge rendered by the host, or null. */
    val badge: SourceBadge?,
    /** DataStore preference name for the login cookie, or null. */
    val sessionPrefName: String?,
    /** Web login page URL for cookie capture (session sources only). */
    val loginUrl: String?,
    /** Hosts whose WebView cookies are merged into the session. */
    val cookieHosts: List<String>,
    /** Whether the source settings page exposes this session. */
    val showSessionInSettings: Boolean,
    /** Lyrics resolve through the shared fetch client. */
    val lyricsViaFetchClient: Boolean,
    /** Localized display name for the language tag the cache was built for. */
    val name: String,
    /** Capabilities of the live client; empty while the source is unloaded. */
    val capabilities: Set<Capability> = emptySet(),
)

/**
 * Registry of the song-source plugin descriptors (one per network source,
 * from the :source-* modules). StreamResolver builds clients through
 * [create] and keeps the list; the rest of the app talks only to the
 * [SongSource] interface and [SongSourceDescriptor] hooks — never to
 * concrete client types.
 */
object SourceClients {
    /** Plugin descriptors in registry order (Kuwo, YouTube, Kugou, QQ, NetEase). */
    val descriptors: List<SongSourceDescriptor> = listOf(
        KuwoDescriptor, YoutubeDescriptor, KugouDescriptor, QqDescriptor, NetEaseDescriptor
    )

    /** Descriptors by lower-cased stored identifier, built once from the registry. */
    private val descriptorsById: Map<String, SongSourceDescriptor> =
        descriptors.associateBy { it.sourceId.lowercase(Locale.ROOT) }

    /** Descriptors by Source kind, built once (registry validated in init). */
    private val descriptorsBySource: Map<Source, SongSourceDescriptor> =
        descriptors.associateBy { it.source }

    /** All plugin-owned stored identifiers, in registry order. */
    val sourceIds: List<String> = descriptors.map { it.sourceId }

    /** All plugin-owned mediaId prefixes, in registry order. */
    val mediaIdPrefixes: List<String> = descriptors.map { it.mediaIdPrefix }

    // Host-cached per-source descriptor details. Static fields are read
    // from each plugin exactly once per language tag (only `name` varies
    // with the tag); all later lookups are served from these snapshots.
    // Guarded by synchronization on this object: UI and services both read.
    private var cachedInfoTag: String? = null
    private var cachedInfos: List<SourceDescriptorInfo> = emptyList()
    private var cachedInfosBySource: Map<Source, SourceDescriptorInfo> = emptyMap()
    private var cachedInfosById: Map<String, SourceDescriptorInfo> = emptyMap()
    private var cachedCapabilities: Map<Source, Set<Capability>> = emptyMap()
    private var cachedLoadedSources: Set<Source> = emptySet()

    /**
     * All sources' descriptor details for [languageTag], in registry order.
     * First call for a tag builds the snapshots (reading each plugin's
     * static fields and its current-language name once); later calls with
     * the same tag return the cached snapshots.
     */
    fun descriptorInfos(languageTag: String?): List<SourceDescriptorInfo> =
        synchronized(this) {
            ensureInfosLocked(languageTag)
            cachedInfos
        }

    /**
     * Host-cached descriptor details for every source, trimmed by loaded
     * state: an unloaded (disabled) source keeps only ID/name plus the
     * static identity the switch row needs (mediaId prefix, badge), with
     * session wiring cleared and capabilities empty. Callers that render
     * settings rows read from here so a disabled source shows nothing but
     * its switch.
     */
    fun visibleInfos(languageTag: String?): List<SourceDescriptorInfo> =
        synchronized(this) {
            ensureInfosLocked(languageTag)
            cachedInfos.map { info ->
                if (info.source in cachedLoadedSources) info
                else info.copy(
                    sessionPrefName = null,
                    loginUrl = null,
                    cookieHosts = emptyList(),
                    showSessionInSettings = false,
                    lyricsViaFetchClient = false,
                    capabilities = emptySet(),
                )
            }
        }

    /** Visible (trimmed) details for one source; see [visibleInfos]. */
    fun visibleInfoOf(source: Source, languageTag: String?): SourceDescriptorInfo? =
        synchronized(this) {
            ensureInfosLocked(languageTag)
            cachedInfosBySource[source]?.let { info ->
                if (info.source in cachedLoadedSources) info
                else info.copy(
                    sessionPrefName = null,
                    loginUrl = null,
                    cookieHosts = emptyList(),
                    showSessionInSettings = false,
                    lyricsViaFetchClient = false,
                    capabilities = emptySet(),
                )
            }
        }

    /** Cached descriptor details for a source kind, or null for non-plugin kinds. */
    fun descriptorInfoOf(source: Source, languageTag: String?): SourceDescriptorInfo? =
        synchronized(this) {
            ensureInfosLocked(languageTag)
            cachedInfosBySource[source]
        }

    /** Cached descriptor details by stored identifier, or null when unknown/not a plugin. */
    fun descriptorInfoOfId(sourceId: String?, languageTag: String?): SourceDescriptorInfo? =
        synchronized(this) {
            ensureInfosLocked(languageTag)
            sourceId?.trim()?.lowercase(Locale.ROOT)?.let { cachedInfosById[it] }
        }

    /**
     * Records which clients are currently loaded, together with their
     * capabilities. Called by StreamResolver whenever the loaded set
     * changes (rebuild, unload); later lookups answer from this cache
     * without touching a live client, so unloaded sources report no
     * capabilities and show no session/settings wiring.
     */
    fun syncLoadedClients(clients: List<SongSource>) {
        synchronized(this) {
            cachedLoadedSources = clients.map { it.source }.toSet()
            cachedCapabilities = clients.associate { it.source to it.capabilities }
            if (cachedInfoTag != null) refreshCapabilitiesLocked()
        }
    }

    private fun refreshCapabilitiesLocked() {
        val updated = cachedInfos.map { info ->
            info.copy(capabilities = cachedCapabilities[info.source] ?: emptySet())
        }
        cachedInfos = updated
        cachedInfosBySource = updated.associateBy { it.source }
        cachedInfosById = updated.associateBy { it.sourceId.lowercase(Locale.ROOT) }
    }

    /** Localized name for [languageTag] from the cached details, or null when not a plugin. */
    fun localizedNameOf(sourceId: String?, languageTag: String?): String? =
        descriptorInfoOfId(sourceId, languageTag)?.name

    /** (sourceId, localized name) pairs for [languageTag], served from the cached details. */
    fun localizedNamePairs(languageTag: String?): List<Pair<String, String>> =
        descriptorInfos(languageTag).map { it.sourceId to it.name }

    /** Rebuilds the cached snapshots when [languageTag] no longer matches. Caller holds the lock. */
    private fun ensureInfosLocked(languageTag: String?) {
        val tag = languageTag ?: ""
        if (tag == cachedInfoTag) return
        val infos = descriptors.map { d ->
            SourceDescriptorInfo(
                descriptor = d,
                sourceId = d.sourceId,
                source = d.source,
                mediaIdPrefix = d.mediaIdPrefix,
                badge = d.badge,
                sessionPrefName = d.sessionPrefName,
                loginUrl = d.loginUrl,
                cookieHosts = d.cookieHosts,
                showSessionInSettings = d.showSessionInSettings,
                lyricsViaFetchClient = d.lyricsViaFetchClient,
                name = d.localizedName(languageTag),
                capabilities = cachedCapabilities[d.source] ?: emptySet(),
            )
        }
        cachedInfos = infos
        cachedInfosBySource = infos.associateBy { it.source }
        cachedInfosById = infos.associateBy { it.sourceId.lowercase(Locale.ROOT) }
        cachedInfoTag = tag
    }

    init {
        // Plugins own their stored identity; it must agree with the registered
        // Source kind, otherwise stored prefs/DB rows would silently orphan.
        descriptors.forEach { d ->
            check(d.sourceId == d.source.storedId) {
                "plugin ${d.javaClass.simpleName}: sourceId '${d.sourceId}' != registered ${d.source.storedId}"
            }
        }
        check(descriptors.map { it.source }.distinct().size == descriptors.size) {
            "duplicate source kind in plugin registry"
        }
        check(descriptors.map { it.sourceId }.distinct().size == descriptors.size) {
            "duplicate sourceId in plugin registry"
        }
        check(descriptors.map { it.mediaIdPrefix }.distinct().size == descriptors.size) {
            "duplicate mediaIdPrefix in plugin registry"
        }
    }

    fun descriptorOf(source: Source): SongSourceDescriptor =
        descriptorsBySource.getValue(source)

    /** Descriptor by plugin-owned stored identifier, or null when unknown/not a plugin. */
    fun descriptorOfId(sourceId: String?): SongSourceDescriptor? =
        descriptorsById[sourceId?.trim()?.lowercase(Locale.ROOT)]

    /** Source kind by stored identifier (plugin registry first, then built-in kinds). */
    fun sourceOfId(sourceId: String?): Source? =
        descriptorOfId(sourceId)?.source ?: Source.fromStoredId(sourceId)

    /**
     * Session holders built from the cached descriptor details (language
     * tag irrelevant — session wiring is static), created once and reused
     * across proxy rebuilds.
     */
    @Volatile private var cachedSessions: Map<Source, SourceSession>? = null

    fun buildSessions(): Map<Source, SourceSession> {
        cachedSessions?.let { return it }
        return synchronized(this) {
            cachedSessions ?: descriptorInfos(null).mapNotNull { info ->
                info.sessionPrefName?.let { prefName ->
                    info.source to SourceSession(
                        info.source, prefName, info.loginUrl ?: "", info.cookieHosts, info.showSessionInSettings
                    )
                }
            }.toMap().also { cachedSessions = it }
        }
    }

    /** Builds one client per descriptor, carrying state over from [previous] on proxy rebuilds. */
    fun create(
        http: OkHttpClient,
        previous: List<SongSource>,
        sessions: Map<Source, SourceSession>,
        hooks: HostHooks
    ): List<SongSource> = descriptors.map { d ->
        d.create(http, previous.firstOrNull { it.source == d.source }, sessions[d.source], hooks)
            .also { d.configure(it, hooks) }
    }

    /**
     * Builds clients only for [enabled] sources (state carry-over from
     * [previous]); disabled sources are not instantiated at all — that is
     * the unload. Re-enabling simply includes the source again and the
     * constructor re-reads its persisted session/credentials.
     */
    fun createEnabled(
        http: OkHttpClient,
        previous: List<SongSource>,
        sessions: Map<Source, SourceSession>,
        hooks: HostHooks,
        enabled: Set<Source>
    ): List<SongSource> = descriptors.filter { it.source in enabled }.map { d ->
        d.create(http, previous.firstOrNull { it.source == d.source }, sessions[d.source], hooks)
            .also { d.configure(it, hooks) }
    }
}
