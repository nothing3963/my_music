package com.github.nothing3963.music.playback

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.github.nothing3963.music.App
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.db.SongDao
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.db.entities.Song
import com.github.nothing3963.music.db.entities.SongArtistMap
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.network.DEFAULT_CATEGORIES_ENABLED_SOURCES
import com.github.nothing3963.music.network.DEFAULT_RANKINGS_ENABLED_SOURCES
import com.github.nothing3963.music.network.HostHooks
import com.github.nothing3963.music.network.LYRICS_CAPABLE_SOURCES
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.network.RECOMMENDATION_CAPABLE_SOURCES
import com.github.nothing3963.music.network.SongSource
import com.github.nothing3963.music.network.SongSourceDescriptor
import com.github.nothing3963.music.network.SourceConfig
import com.github.nothing3963.music.network.SourceSession
import com.github.nothing3963.music.network.effectiveQualities
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseQualityMap
import com.github.nothing3963.music.network.parseSourceOrder
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.network.qualityDegradationChain
import com.github.nothing3963.music.playback.MusicService.Companion.MIN_MEASURE_SECONDS
import com.github.nothing3963.music.utils.Prefs
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.util.Calendar
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import com.github.nothing3963.music.db.entities.Event as DbEvent

/**
 * Stream URL resolution shared by the playback service and downloads.
 * YouTube: innertube player -> best audio format. Kuwo: DES mobi play-url.
 */
object StreamResolver {
    @Volatile var http: OkHttpClient = buildHttp(null)
        private set

    /** Artwork URI of the currently playing item (drives the dynamic theme seed). */
    val nowArtworkUri = MutableStateFlow<String?>(null)

    /** Logical "play next" bookmark (mediaId to playlist index at selection time); queue order is unchanged. */
    val pendingNext = MutableStateFlow<Pair<String, Int>?>(null)

    /**
     * Playback-visibility view over the underlying queue (see [QueueView]).
     * The underlying ExoPlayer timeline is never trimmed: closing a source
     * parks its songs out of this view, reopening it brings them back at
     * their original positions. Rebuilt on every source-config push (the
     * settings switches) and on timeline changes; the queue panel renders
     * only these indices and maps all row actions back through them.
     */
    val queueView = MutableStateFlow<QueueView.View>(QueueView.View(emptyList()))

    /**
     * Random playback mode (the fourth repeat cycle position): the queue
     * panel keeps the playlist order; [queueView] becomes an invisible
     * snapshot holding only the smallest-today-count batch, shuffled with
     * the current song pinned first. Progression follows snapshot
     * positions (see [QueueView.View.nextAfterPosition]); the snapshot is
     * regenerated only when the batch tail is reached, when the current
     * song leaves it (manual jump), or when the timeline/source config
     * invalidates it — never on ordinary transitions.
     */
    val randomMode = MutableStateFlow(false)

    /**
     * Today-play-count cache backing random mode, keyed by library song key
     * ([metadataQueueSongKey]). Loaded once at service start and refreshed
     * by a background query whenever a new random batch is generated and
     * incremented in place as each play event is recorded; null while
     * unloaded (random mode then treats every count as 0).
     */
    @Volatile var todayCounts: ConcurrentHashMap<String, Int>? = null

    /** Day start [todayCounts] was loaded for; a stale day is treated as empty. */
    @Volatile var todayCountsDayStart: Long = -1L

    /** Stored random-mode snapshot (playlist indices in play order), or null when absent. */
    @Volatile var randomSnapshot: List<Int>? = null

    /** Media ids parallel to [randomSnapshot], recorded at generation for validity checks. */
    @Volatile var randomSnapshotMediaIds: List<String>? = null

    /** Local midnight today (the `since` bound for today's play counts). */
    fun startOfToday(): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** Reloads [todayCounts] from the event table; must run off the main thread. */
    suspend fun loadTodayCounts(ctx: Context) {
        val day = startOfToday()
        try {
            val stats = (ctx.applicationContext as App).database.eventDao().statsSince(day, 100000)
            todayCounts = ConcurrentHashMap(stats.associate { it.songId to it.playCount })
            todayCountsDayStart = day
        } catch (e: Exception) {
            // Keep the previous (possibly stale-day) cache; generation falls back to zeros.
        }
    }

    /**
     * Generates a fresh random snapshot anchored at [anchorIndex] (pinned
     * first), stores it in [randomSnapshot]/[randomSnapshotMediaIds], and
     * returns the order; null when nothing is eligible. Main thread only
     * (touches the player timeline).
     */
    fun generateRandomBatch(p: Player, anchorIndex: Int): List<Int>? {
        val n = p.mediaItemCount
        if (n <= 0 || anchorIndex !in 0 until n) return null
        val counts = if (todayCountsDayStart == startOfToday()) todayCounts else null
        val minima = HashMap<String, Int>(n)
        for (idx in 0 until n) {
            val mi = p.getMediaItemAt(idx)
            minima[idx.toString()] = mi?.let {
                counts?.get(
                    metadataQueueSongKey(
                        it.mediaMetadata.title?.toString(),
                        it.mediaMetadata.artist?.toString(),
                        it.mediaMetadata.albumTitle?.toString()
                    )
                ) ?: 0
            } ?: 0
        }
        val order = QueueView.randomBatchOrder(
            size = n,
            minima = minima,
            qualifies = { idx ->
                idx == anchorIndex ||
                    (p.getMediaItemAt(idx)?.let { QueueView.isPlayable(it.mediaId, globalEnabled) } ?: false)
            },
            currentIndex = anchorIndex
        ) ?: return null
        randomSnapshot = order
        randomSnapshotMediaIds = order.map { p.getMediaItemAt(it)?.mediaId ?: "" }
        return order
    }

    /**
     * Rebuilds [queueView] from the player's current timeline; call on the
     * main thread. In random mode the stored snapshot is reused while it
     * stays valid (current song inside it, every entry still at its
     * recorded song and playable); otherwise a fresh batch is generated
     * anchored at the current song.
     */
    fun rebuildQueueView(player: Player?) {
        val p = player ?: return
        val mediaIds = (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId }
        val cur = p.currentMediaItemIndex
        if (!randomMode.value) {
            randomSnapshot = null
            randomSnapshotMediaIds = null
            queueView.value = QueueView.build(mediaIds, globalEnabled, cur)
            return
        }
        val snap = randomSnapshot
        val snapIds = randomSnapshotMediaIds
        val valid = snap != null && snapIds != null && snap.size == snapIds.size && snap.isNotEmpty() &&
            cur in snap &&
            snap.indices.all { pos ->
                val idx = snap[pos]
                idx in mediaIds.indices && mediaIds[idx] == snapIds[pos] &&
                    (idx == cur || QueueView.isPlayable(mediaIds[idx], globalEnabled))
            }
        queueView.value = if (valid) {
            QueueView.View(snap)
        } else {
            val order = generateRandomBatch(p, cur)
            if (order != null) QueueView.View(order) else QueueView.build(mediaIds, globalEnabled, cur)
        }
    }

    /** Upper bound of one play-url attempt; a hung request fails fast so the next source can be tried. */
    private const val PLAY_ATTEMPT_TIMEOUT_MS = 10_000L

    /** Drawable resource for the media notification small icon (lock screen / island).
     *  Notification small icons are rendered monochrome by the system, and all
     *  launcher variants share the same note glyph, so a single silhouette
     *  resource is used regardless of the selected color variant. */
    @Volatile var notificationIconRes: Int = R.drawable.ic_stat_music

    fun iconResForKey(key: String): Int = R.drawable.ic_stat_music

    /** Unified semantic registry built by [SourceClients] (each client implements
     *  SongSource and declares its capabilities). Rebuilt on proxy changes. */
    /** Host hooks handed to source descriptors (Kuwo Bodian toggle, YouTube visitor-data readiness). */
    @Volatile var hooks: HostHooks = HostHooks(
        kuwoUseBodian = { kuwoUseBodian },
        kugouUse7aApi = { kugouUse7aApi },
        qqUse7aApi = { qqUse7aApi },
        kugouIgnoreWhenLoggedOut = { kugouIgnoreWhenLoggedOut },
        qqIgnoreWhenLoggedOut = { qqIgnoreWhenLoggedOut },
        ensureReady = { ensureVisitorData() }
    )

    /** Login sessions shared across proxy rebuilds, created once from the descriptor registry. */
    @Volatile var sessions: Map<Source, SourceSession> = SourceClients.buildSessions()

    @Volatile var sources: List<SongSource> = SourceClients.create(http, emptyList(), sessions, hooks)

    init {
        SourceClients.syncLoadedClients(sources)
    }

    fun sourceOf(source: Source): SongSource = sources.first { it.source == source }

    /** The loaded client for [source], or null when the source is unloaded (disabled). */
    fun sourceOrNull(source: Source): SongSource? = sources.firstOrNull { it.source == source }

    /** Whether [source]'s plugin client is currently loaded. */
    fun isSourceLoaded(source: Source): Boolean = sources.any { it.source == source }

    /** Cross-source playback fallback configuration (enabled set + priority order),
     *  pushed from persisted settings via AppViewModel.refreshSourceConfig(). */
    @Volatile var candidatesEnabled: Set<Source> = ALL_SOURCES.toSet()

    /** Sources for which explicit-flagged songs are hidden. */
    @Volatile var explicitHiddenSources: Set<Source> = emptySet()

    /** Kuwo play-url chain: allow the Bodian signed-audioUrl fallback (default on). */
    @Volatile var kuwoUseBodian: Boolean = true

    /** Kugou import: prefer the third-party 7A API so imports work without login (default off). */
    @Volatile var kugouUse7aApi: Boolean = false

    /** QQ import: prefer the third-party 7A API so imports work without login (default off). */
    @Volatile var qqUse7aApi: Boolean = false

    /** Kugou import: skip the source entirely while not logged in (default off). */
    @Volatile var kugouIgnoreWhenLoggedOut: Boolean = false

    /** QQ: skip the source entirely while not logged in (default off). */
    @Volatile var qqIgnoreWhenLoggedOut: Boolean = false

    /** Normalized names of blacklisted artists (see Settings.ArtistBlacklist). */
    @Volatile var blacklistKeys: Set<String> = emptySet()

    /** Library DAO for local-first playback of merged rows; set at app startup. */
    @Volatile var librarySongDao: SongDao? = null

    /** App context for MediaStore existence checks; set at app startup. */
    @Volatile var appContext: Context? = null

    /** Whether a local file still exists (MediaStore id or file path); true when no context is available (no validation). */
    fun localFileExists(mediaStoreId: String): Boolean {
        if (mediaStoreId.isBlank()) return false
        if (mediaStoreId.contains('/') || mediaStoreId.contains('\\')) return File(mediaStoreId).isFile
        val resolver = appContext?.contentResolver ?: return true
        return try {
            val uri = Uri.withAppendedPath(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaStoreId
            )
            resolver.query(uri, arrayOf(MediaStore.Audio.Media._ID), null, null, null)?.use { it.moveToFirst() } ?: false
        } catch (e: Exception) {
            false
        }
    }

    fun isBlacklisted(artistNames: Collection<String?>): Boolean {
        if (blacklistKeys.isEmpty()) return false
        return artistNames.any { name ->
            !name.isNullOrBlank() && com.github.nothing3963.music.db.artistKey(name) in blacklistKeys
        }
    }

    fun isBlacklisted(item: SongItem): Boolean {
        if (blacklistKeys.isEmpty()) return false
        val names = mutableListOf<String?>()
        names += item.artists.map { it.name }
        names += com.github.nothing3963.music.db.splitArtistNames(item.artistText)
        return isBlacklisted(names)
    }
    @Volatile var candidateOrder: List<Source> = DEFAULT_CANDIDATE_ORDER

    fun updateCandidateConfig(
        enabled: Set<Source>,
        order: List<Source>
    ) {
        candidatesEnabled = enabled
        candidateOrder = order
    }

    /** Per-source effective listen/download qualities (defaults: global-derived). */
    @Volatile var listenQualities: Map<Source, String> = effectiveQualities(emptyMap(), null)
    @Volatile var downloadQualities: Map<Source, String> = effectiveQualities(emptyMap(), null)

    /** Sources allowed to retry a failed play-url request at a lower quality. */
    @Volatile var qualityRetryEnabled: Set<Source> = ALL_SOURCES.toSet()

    @Volatile var globalEnabled: Set<Source> = ALL_SOURCES.toSet()

    @OptIn(ExperimentalCoroutinesApi::class)
    fun updateSourceConfig(config: SourceConfig) {
        // Diff the wanted plugin set against the loaded one and rebuild
        // only what changed: newly disabled sources are unloaded (client
        // closed, stream cache dropped, descriptor snapshot trimmed to
        // ID/name by SourceClients.syncLoadedClients); newly enabled
        // sources are built fresh from their persisted session/credentials.
        // A config push that changes nothing loaded keeps the same clients.
        val wanted = config.globalEnabled
        val loadedBefore = sources.map { it.source }.toSet()
        if (loadedBefore != wanted) {
            synchronized(this) {
                val before = sources
                val rebuilt = SourceClients.createEnabled(http, before, sessions, hooks, wanted)
                before.forEach { old ->
                    if (old.source !in wanted) {
                        val d = SourceClients.descriptors.firstOrNull { it.source == old.source }
                        try { d?.close(old) } catch (e: Exception) { }
                        StreamCache.clearSource(old.source)
                    }
                }
                sources = rebuilt
                SourceClients.syncLoadedClients(rebuilt)
                // A source that was unloaded comes back with a blank client:
                // re-apply YouTube's persisted credentials (visitorData/
                // cookie/account) captured at init/applyVisitorData time —
                // its constructor only carries over from a previous client,
                // which an unloaded source no longer has.
                if (Source.YOUTUBE in wanted && Source.YOUTUBE !in loadedBefore) {
                    sourceOrNull(Source.YOUTUBE)?.let { client ->
                        descriptorOf(Source.YOUTUBE).applyCredentials(
                            client, storedVisitorData, storedCookie, storedAccountName
                        )
                    }
                    visitorLoaded = !storedVisitorData.isNullOrBlank()
                }
                if (Source.YOUTUBE !in wanted) visitorLoaded = false
            }
        }
        globalEnabled = config.globalEnabled
        candidatesEnabled = config.candidatesEnabled
        candidateOrder = config.candidateOrder
        explicitHiddenSources = config.explicitHiddenSources
        listenQualities = config.listenQualities
        downloadQualities = config.downloadQualities
        kuwoUseBodian = config.kuwoUseBodian
        kugouUse7aApi = config.kugouUse7aApi
        qqUse7aApi = config.qqUse7aApi
        kugouIgnoreWhenLoggedOut = config.kugouIgnoreWhenLoggedOut
        qqIgnoreWhenLoggedOut = config.qqIgnoreWhenLoggedOut
        qualityRetryEnabled = config.qualityRetryEnabled
        // Source switches rebuild the playback-visibility view: songs of a
        // just-closed source leave the view (parked, not removed), songs of
        // a reopened source come back at their original positions.
        // NOTE: queueView is a StateFlow — never call resetReplayCache()
        // on it (throws UnsupportedOperationException at runtime).
        MusicService.instance?.rebuildQueueView()
    }

    suspend fun buildSourceConfig(ctx: Context): SourceConfig {
        val all = ALL_SOURCES.toSet()
        // Master switch off => no effective sources anywhere (per-source config untouched).
        val masterOn = Prefs.readAsync(ctx, Settings.SourcesMasterEnabled, true)
        val global = if (masterOn) parseSourceSet(Prefs.readAsync(ctx, Settings.SourceGlobalEnabled, formatSources(all)), all) else emptySet()
        return SourceConfig(
            searchEnabled = parseSourceSet(Prefs.readAsync(ctx, Settings.SourceSearchEnabled, formatSources(all)), all) intersect global,
            rankingsEnabled = parseSourceSet(
                Prefs.readAsync(ctx, Settings.SourceRankingsEnabled, formatSources(DEFAULT_RANKINGS_ENABLED_SOURCES)),
                DEFAULT_RANKINGS_ENABLED_SOURCES
            ) intersect global,
            categoriesEnabled = parseSourceSet(
                Prefs.readAsync(ctx, Settings.SourceCategoriesEnabled, formatSources(DEFAULT_CATEGORIES_ENABLED_SOURCES)),
                DEFAULT_CATEGORIES_ENABLED_SOURCES
            ) intersect global,
            candidatesEnabled = global, // master switch doubles as the candidate switch
            candidateOrder = parseSourceOrder(Prefs.readAsync(ctx, Settings.SourceCandidateOrder, formatSources(DEFAULT_CANDIDATE_ORDER))),
            globalEnabled = global,
            lyricsEnabled = parseSourceSet(Prefs.readAsync(ctx, Settings.SourceLyricsEnabled, formatSources(LYRICS_CAPABLE_SOURCES)), LYRICS_CAPABLE_SOURCES) intersect global,
            recommendationsEnabled = parseSourceSet(Prefs.readAsync(ctx, Settings.SourceRecommendationsEnabled, formatSources(RECOMMENDATION_CAPABLE_SOURCES)), RECOMMENDATION_CAPABLE_SOURCES) intersect global,
            explicitHiddenSources = parseSourceSet(Prefs.readAsync(ctx, Settings.SourceHideExplicitEnabled, formatSources(emptySet())), emptySet()) intersect global,
            listenQualities = effectiveQualities(
                parseQualityMap(Prefs.readAsync(ctx, Settings.SourceListenQualities, "")),
                Prefs.readAsync(ctx, Settings.AudioQuality, "HIGH")
            ),
            downloadQualities = effectiveQualities(
                parseQualityMap(Prefs.readAsync(ctx, Settings.SourceDownloadQualities, "")),
                Prefs.readAsync(ctx, Settings.DownloadAudioQuality, "HIGH")
            ),
            kuwoUseBodian = Prefs.readAsync(ctx, Settings.KuwoUseBodian, true),
            kugouUse7aApi = Prefs.readAsync(ctx, Settings.KugouUse7aApi, false),
            qqUse7aApi = Prefs.readAsync(ctx, Settings.QqUse7aApi, false),
            kugouIgnoreWhenLoggedOut = Prefs.readAsync(ctx, Settings.KugouIgnoreWhenLoggedOut, false),
            qqIgnoreWhenLoggedOut = Prefs.readAsync(ctx, Settings.QqIgnoreWhenLoggedOut, false),
            qualityRetryEnabled = parseSourceSet(
                Prefs.readAsync(ctx, Settings.SourceQualityRetryEnabled, formatSources(all)),
                all
            ) intersect global
        )
    }

    suspend fun refreshConfigFromPrefs(ctx: Context) {
        updateSourceConfig(buildSourceConfig(ctx))
        blacklistKeys = try {
            (ctx.applicationContext as App).database.artistDao().blacklistedNames()
                .map { com.github.nothing3963.music.db.artistKey(it) }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
        val iconKey = Prefs.readAsync(ctx, Settings.AppIcon, "DEFAULT")
        notificationIconRes = iconResForKey(iconKey)
        MusicService.instance?.refreshNotificationIcon()
    }

    @Volatile private var currentProxy: Proxy? = null

    fun buildHttp(proxy: Proxy?): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .apply { if (proxy != null) proxy(proxy) }
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
            if (chain.request().header("User-Agent") == null) {
                req.header("User-Agent", "Mozilla/5.0 (Linux; Android 6.0; Nexus 5 Build/MRA58N) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/65.0.3325.181 Mobile Safari/537.36")
            }
            chain.proceed(req.build())
        }.build()

    /** Rebuild network clients with (or without) the user-configured proxy. */
    fun applyProxy(proxy: Proxy?) {
        synchronized(this) {
            if (proxy === currentProxy) return
            currentProxy = proxy
            val newHttp = buildHttp(proxy)
            val oldSources = sources
            val loadedBefore = oldSources.map { it.source }.toSet()
            // Proxy rebuild keeps only the currently loaded (enabled)
            // sources: a disabled source stays unloaded, no resurrection.
            // Key the rebuild off the actually-loaded set, not the volatile
            // config field (which may not yet have been published).
            val rebuilt = SourceClients.createEnabled(newHttp, oldSources, sessions, hooks, loadedBefore)
            SourceClients.descriptors.forEach { descriptor ->
                oldSources.firstOrNull { it.source == descriptor.source }?.let { old ->
                    try { descriptor.close(old) } catch (e: Exception) { }
                }
            }
            sources = rebuilt
            http = newHttp
            SourceClients.syncLoadedClients(rebuilt)
            // Same fresh-client caveat as updateSourceConfig: a rebuilt
            // YouTube client carries over from `previous`, so stored
            // credentials only need re-applying if it was newly created.
            if (Source.YOUTUBE in rebuilt.map { it.source } && Source.YOUTUBE !in loadedBefore) {
                sourceOrNull(Source.YOUTUBE)?.let { client ->
                    descriptorOf(Source.YOUTUBE).applyCredentials(
                        client, storedVisitorData, storedCookie, storedAccountName
                    )
                }
                visitorLoaded = !storedVisitorData.isNullOrBlank()
            }
        }
    }

    suspend fun applyProxyFromPrefs(context: Context) {
        try {
            val enabled = Prefs.readAsync(context, Settings.ProxyEnabled, false)
            val proxy = if (enabled) {
                val typeStr = Prefs.readAsync(context, Settings.ProxyType, "HTTP")
                val type = try { Proxy.Type.valueOf(typeStr.uppercase()) } catch (e: Exception) { Proxy.Type.HTTP }
                val url = Prefs.readAsync(context, Settings.ProxyUrl, "")
                val parts = url.split(":")
                if (parts.size >= 2 && parts[0].isNotBlank()) {
                    Proxy(type, InetSocketAddress.createUnresolved(parts[0].trim(), parts[1].trim().toInt()))
                } else null
            } else null
            applyProxy(proxy)
        } catch (e: Exception) {
            Timber.w(e, "applyProxyFromPrefs failed")
        }
    }

    @Volatile private var visitorLoaded = false

    // Persisted YouTube credentials, remembered so a source re-enabled after
    // being unloaded gets them re-applied to its fresh client (see
    // updateSourceConfig); refreshed whenever credentials are applied.
    @Volatile private var storedVisitorData: String? = null
    @Volatile private var storedCookie: String? = null
    @Volatile private var storedAccountName: String? = null

    fun init(app: App, visitorData: String?, cookie: String?, accountName: String?) {
        val descriptor = descriptorOf(Source.YOUTUBE)
        // YouTube may be disabled/unloaded at startup: only apply when loaded;
        // a later reload re-reads the persisted prefs via refreshConfigFromPrefs.
        sourceOrNull(Source.YOUTUBE)?.let { client ->
            descriptor.applyCredentials(client, visitorData, cookie, accountName)
        }
        storedVisitorData = visitorData
        storedCookie = cookie
        storedAccountName = accountName
        visitorLoaded = !visitorData.isNullOrBlank()
    }

    suspend fun ensureVisitorData() {
        if (visitorLoaded) return
        val descriptor = descriptorOf(Source.YOUTUBE)
        val client = sourceOrNull(Source.YOUTUBE) ?: return
        val v = descriptor.fetchSessionToken(client)
        if (!v.isNullOrBlank()) {
            descriptor.applySessionToken(client, v)
            visitorLoaded = true
        }
    }

    fun descriptorOf(source: Source): SongSourceDescriptor = SourceClients.descriptorOf(source)

    /** Plugin descriptor by its plugin-owned stored identifier, or null when unknown. */
    fun descriptorOfId(sourceId: String?): SongSourceDescriptor? = SourceClients.descriptorOfId(sourceId)

    /** Source kind by stored identifier (plugin registry first, then built-in kinds). */
    fun sourceOfId(sourceId: String?): Source? = SourceClients.sourceOfId(sourceId)

    /** Applies a persisted YouTube visitorData value (null/blank clears it). */
    fun applyVisitorData(value: String?) {
        val descriptor = descriptorOf(Source.YOUTUBE)
        sourceOrNull(Source.YOUTUBE)?.let { client ->
            descriptor.applySessionToken(client, value)
        }
        storedVisitorData = value
        visitorLoaded = !value.isNullOrBlank()
    }

    /** Current YouTube visitorData held by the client, if any. */
    fun visitorData(): String? =
        sourceOrNull(Source.YOUTUBE)?.let { client ->
            descriptorOf(Source.YOUTUBE).sessionToken(client)
        }

    /** Clears the YouTube visitorData (settings "clear visitorData" action). */
    fun clearVisitorData() = applyVisitorData(null)

    // Track loudness corrections (dB) keyed by full mediaId. Sources (probed):
    // YouTube innertube player loudnessDb (correction to -14 LUFS), and
    // ReplayGain tags on local files (see ReplayGainReader). Kuwo / Kugou /
    // QQ / NetEase responses expose no loudness/gain fields, so those
    // sources keep unity gain.
    private val loudnessByMediaId = ConcurrentHashMap<String, Double>()

    fun recordLoudness(mediaId: String, loudnessDb: Double?) {
        if (loudnessDb == null || loudnessDb.isNaN() || loudnessDb.isInfinite()) return
        if (loudnessByMediaId.size > 512) loudnessByMediaId.clear()
        loudnessByMediaId[mediaId] = loudnessDb
    }

    /** Linear playback gain for audio normalization; 1.0 when no loudness is known. */
    fun normalizationGainFor(mediaId: String?): Float {
        val db = mediaId?.let { loudnessByMediaId[it] } ?: return 1f
        return gainLinearForDb(db)
    }

    /** Recorded loudness correction in dB for [mediaId], or null when unknown. */
    fun loudnessCorrectionDb(mediaId: String?): Double? = mediaId?.let { loudnessByMediaId[it] }

    /** dB correction -> linear gain, clamped to [-12, +6] dB to limit clipping when boosting quiet tracks. */
    internal fun gainLinearForDb(loudnessDb: Double): Float {
        if (loudnessDb.isNaN() || loudnessDb.isInfinite()) return 1f
        val clamped = loudnessDb.coerceIn(-12.0, 6.0)
        return Math.pow(10.0, clamped / 20.0).toFloat()
    }

    suspend fun resolve(
        mediaId: String,
        title: String? = null,
        artist: String? = null,
        album: String? = null
    ): String? = resolveInternal(mediaId, { listenQualities[it] }, title, artist, album, preferLocal = true)

    /** Download-path resolution using per-source download qualities. */
    suspend fun resolveForDownload(
        mediaId: String,
        title: String? = null,
        artist: String? = null,
        album: String? = null
    ): String? = resolveInternal(mediaId, { downloadQualities[it] }, title, artist, album, preferLocal = false)

    /**
     * Resolves one source's stream and records the loudness correction it reports.
     * When the request fails (no URL, exception or timeout) and the source has the
     * quality-downgrade retry enabled, lower quality tiers are tried immediately.
     */
    private suspend fun resolveStreamFrom(
        source: Source,
        rawId: String,
        mediaId: String,
        quality: String?
    ): String? {
        val client = sourceOrNull(source) ?: return null
        val qualities = listOf(quality) +
            if (source in qualityRetryEnabled) qualityDegradationChain(source, quality) else emptyList()
        for (q in qualities) {
            // A prefetched URL for this source/quality is reused while it is fresh.
            StreamCache.get(source, rawId, q)?.let { return it }
            val resolved = try {
                withTimeoutOrNull(PLAY_ATTEMPT_TIMEOUT_MS) { client.resolveStream(rawId, q) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "resolveStream %s q=%s failed", source.name, q)
                null
            } ?: continue
            recordLoudness(mediaId, resolved.loudnessDb)
            StreamCache.put(source, rawId, q, resolved.url)
            return resolved.url
        }
        return null
    }

    /** Local file URL of the merged library row for this song, when one exists. */
    private suspend fun mergedLocalUrl(title: String?, artist: String?, album: String?): String? {
        val dao = librarySongDao ?: return null
        if (title.isNullOrBlank() || isBlacklisted(listOf(artist))) return null
        val primary = com.github.nothing3963.music.db.splitArtistNames(artist).firstOrNull()
        val existing = try {
            com.github.nothing3963.music.db.resolveExistingSong(dao, title, primary, album, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        } ?: return null
        val localId = com.github.nothing3963.music.db.parseSourceIds(existing.sourceIds)["LOCAL"] ?: return null
        if (!localFileExists(localId)) return null
        if (localId.contains('/') || localId.contains('\\')) {
            return Uri.fromFile(File(localId)).toString()
        }
        return "content://media/external/audio/media/$localId"
    }

    /** Network stream of the merged library row, used when the local file vanished. */
    private suspend fun mergedNetworkUrl(
        mediaId: String,
        title: String?,
        artist: String?,
        album: String?,
        qualityFor: (Source) -> String?,
        exclude: Set<Source>? = null
    ): String? {
        val dao = librarySongDao ?: return null
        if (title.isNullOrBlank() || isBlacklisted(listOf(artist))) return null
        val primary = com.github.nothing3963.music.db.splitArtistNames(artist).firstOrNull()
        val existing = try {
            com.github.nothing3963.music.db.resolveExistingSong(dao, title, primary, album, null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        } ?: return null
        val ids = com.github.nothing3963.music.db.parseSourceIds(existing.sourceIds)
        val picked = existing.defaultSource?.let { com.github.nothing3963.music.models.Source.fromStoredId(it) }
        val order = if (exclude == null) {
            // Playback order: default source first, then the remaining candidates
            // in order (the local file is already handled by mergedLocalUrl).
            ((listOfNotNull(picked) + candidateOrder + DEFAULT_CANDIDATE_ORDER).distinct() - Source.LOCAL)
        } else {
            ((candidateOrder + DEFAULT_CANDIDATE_ORDER).distinct() - Source.LOCAL - exclude)
        }
        for (src in order) {
            if (src !in globalEnabled) continue
            val rawId = ids[src.name]?.takeIf { it.isNotBlank() } ?: continue
            resolveStreamFrom(src, rawId, mediaId, qualityFor(src))?.let { return it }
        }
        return null
    }

    private suspend fun resolveInternal(
        mediaId: String,
        qualityFor: (Source) -> String?,
        title: String?,
        artist: String?,
        album: String?,
        preferLocal: Boolean
    ): String? {
        val (source, id) = SongItem.fromMediaId(mediaId)
        if (!preferLocal) {
            // Download path: keep the clicked network source first.
            if (source == Source.LOCAL) {
                localPlayUrl(id)?.let { return it }
                return mergedNetworkUrl(mediaId, title, artist, album, qualityFor)
                    ?: fallbackByTitle(mediaId, title, artist, source, qualityFor, alreadyTried = emptySet())
            }
            val direct = if (source in globalEnabled) resolveStreamFrom(source, id, mediaId, qualityFor(source)) else null
            if (direct != null) return direct
            mergedNetworkUrl(mediaId, title, artist, album, qualityFor)?.let { return it }
            return fallbackByTitle(mediaId, title, artist, source, qualityFor, alreadyTried = setOfNotNull(source))
        }
        if (source == Source.LOCAL) {
            localPlayUrl(id)?.let { return it }
        } else {
            mergedLocalUrl(title, artist, album)?.let { return it }
        }
        // Playback order after the local file: the song's default source, then
        // the remaining candidates (excluding the default, already tried).
        val dao = librarySongDao
        val existing = if (dao != null && !title.isNullOrBlank()) {
            val primary = com.github.nothing3963.music.db.splitArtistNames(artist).firstOrNull()
            try {
                com.github.nothing3963.music.db.resolveExistingSong(dao, title, primary, album, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        } else null
        val picked = existing?.defaultSource?.let { com.github.nothing3963.music.models.Source.fromStoredId(it) }
        val alreadyTried = mutableSetOf<Source>()
        if (picked != null && picked != Source.LOCAL && picked in globalEnabled) {
            val raw = com.github.nothing3963.music.db.parseSourceIds(existing!!.sourceIds)[picked.name]?.takeIf { it.isNotBlank() }
            val fromDb = if (raw != null) resolveStreamFrom(picked, raw, mediaId, qualityFor(picked)) else null
            val url = fromDb ?: if (source == picked) resolveStreamFrom(picked, id, mediaId, qualityFor(picked)) else null
            if (url != null) return url
            alreadyTried += picked
        } else if (picked != null) {
            alreadyTried += picked
        }
        // The clicked source itself must always get a direct attempt (the
        // pre-picker behaviour): a queue item built from a search result may
        // not exist in the library yet, so mergedNetworkUrl returns null and
        // fallbackByTitle skips the own source. Without this the song fails
        // with "No stream" and playback stops instead of advancing.
        if (source != Source.LOCAL && source != picked && source in globalEnabled) {
            resolveStreamFrom(source, id, mediaId, qualityFor(source))?.let { return it }
            alreadyTried += source
        }
        val network = mergedNetworkUrl(mediaId, title, artist, album, qualityFor, exclude = alreadyTried)
        if (network != null) return network
        return fallbackByTitle(mediaId, title, artist, source, qualityFor, alreadyTried = alreadyTried + source)
    }

    /** Playable URI for a local id (MediaStore id or file path), when the file still exists. */
    private fun localPlayUrl(id: String): String? {
        if (id.isBlank() || !localFileExists(id)) return null
        return if (id.contains('/') || id.contains('\\')) {
            Uri.fromFile(File(id)).toString()
        } else {
            "content://media/external/audio/media/$id"
        }
    }

    /** Cross-source fallback by title/artist search, following the configured candidate
     *  order from the top while skipping the song's own source (already tried). */
    private suspend fun fallbackByTitle(
        mediaId: String,
        title: String?, artist: String?,
        exclude: Source,
        qualityFor: (Source) -> String?,
        alreadyTried: Set<Source> = emptySet()
    ): String? {
        val cleanTitle = title?.takeIf { it.isNotBlank() } ?: return null
        val base = (candidateOrder + DEFAULT_CANDIDATE_ORDER).distinct() - exclude - Source.LOCAL
        val order = com.github.nothing3963.music.network.streamSourceOrder(
            exclude, base, candidatesEnabled
        ) - alreadyTried
        for (src in order) {
            try {
                val s = sourceOrNull(src) ?: continue
                // The source matches its own search results; the resolver only picks the source order.
                val song = s.searchBest(cleanTitle, artist) ?: continue
                val u = resolveStreamFrom(src, song.id, mediaId, qualityFor(src)) ?: continue
                NetLog.log("fallback ${src.name.lowercase()} q=$cleanTitle url=${u.take(60)}")
                return u
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                NetLog.log("fallback ${src.name.lowercase()} EXC ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        return null
    }

    fun resolveBlocking(mediaId: String, title: String? = null, artist: String? = null, album: String? = null): String? =
        runBlocking(Dispatchers.IO) { resolve(mediaId, title, artist, album) }
}

object MediaItemFactory {
    fun uriFor(mediaId: String, title: String? = null, artist: String? = null, album: String? = null): Uri {
        val base = Uri.parse("mymusic://play/" + Uri.encode(mediaId))
        val b = base.buildUpon()
        if (!title.isNullOrBlank()) b.appendQueryParameter("t", title)
        if (!artist.isNullOrBlank()) b.appendQueryParameter("a", artist)
        if (!album.isNullOrBlank()) b.appendQueryParameter("al", album)
        return b.build()
    }

    fun titleFromUri(uri: Uri): String? = uri.getQueryParameter("t")
    fun artistFromUri(uri: Uri): String? = uri.getQueryParameter("a")
    fun albumFromUri(uri: Uri): String? = uri.getQueryParameter("al")

    fun mediaIdFromUri(uri: Uri): String =
        uri.lastPathSegment?.let { Uri.decode(it) } ?: uri.toString()

    fun fromSongItem(item: SongItem): MediaItem = fromMedia(
        mediaId = item.mediaId(),
        title = item.title,
        artist = item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" },
        album = item.album?.title,
        artwork = item.thumbnailUrl,
        durationMs = if (item.duration > 0) item.duration * 1000 else C.TIME_UNSET
    )

    fun fromMedia(
        mediaId: String, title: String?, artist: String? = null, album: String? = null,
        artwork: String? = null, durationMs: Long = C.TIME_UNSET
    ): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(title ?: mediaId)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(artwork?.takeIf { it.isNotBlank() }?.let { runCatching { Uri.parse(it) }.getOrNull() })
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(uriFor(mediaId, title, artist, album))
            .setMediaMetadata(meta)
            .build()
    }
}

@OptIn(UnstableApi::class)
class MusicService : MediaLibraryService() {
    companion object {
        @Volatile var instance: MusicService? = null
            private set
        const val ROOT_ID = "root"
        private const val MIN_MEASURE_SECONDS = 20
        /** Reconnect-resume window after a Bluetooth-disconnect auto-pause. */
        private const val BLUETOOTH_RESUME_WINDOW_MS = 5 * 60 * 1000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var session: MediaLibrarySession? = null
    private var notifProvider: DefaultMediaNotificationProvider? = null
    private var player: ExoPlayer? = null
    private var cache: SimpleCache? = null
    private var lastMediaId: String? = null
    /** Position already credited to the current play event/song total. */
    private var flushedPosMs: Long = 0L
    /** Latest observed position of the current item (updated while playing). */
    private var lastObservedPosMs: Long = 0L
    /** Row id of the currently open history event, if any. */
    @Volatile private var currentEventId: Long? = null
    /** Library key of the currently open play (for play-time accounting). */
    private var currentSongKey: String? = null

    @Volatile private var artworkEnrichRunning = false
    @Volatile private var artworkRerunRequested = false

    private val loudnessProcessor = LoudnessProcessor()
    private var normalizationJob: Job? = null

    private val mediaEvictor = MutableLruEvictor(1024L * 1024L * 1024L)

    private var audioManager: AudioManager? = null
    private var bluetoothAudioCallback: AudioDeviceCallback? = null
    /** True once a Bluetooth audio sink has been seen since service start. */
    @Volatile private var hasSeenBluetoothAudioDevice = false
    /** Elapsed-realtime time of the Bluetooth auto-pause awaiting a reconnect
     *  resume; -1 when nothing is owed. Cleared when playback becomes ready
     *  again by any other means (manual play, auto-resume) so a manual pause
     *  after a disconnect is never mistaken for ours. */
    @Volatile private var bluetoothAutoPausedAtMs = -1L

    @Volatile private var stopOnTaskClearVolatile: Boolean = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        ArtworkCache.init(this)
        val app = application as App
        scope.launch {
            val visitor = Prefs.readAsync(this@MusicService, Settings.VisitorData, "")
            val cookie = Prefs.readAsync(this@MusicService, Settings.InnerTubeCookie, "")
            val account = Prefs.readAsync(this@MusicService, Settings.AccountName, "")
            StreamResolver.init(app, visitor.takeIf { it.isNotBlank() }, cookie.takeIf { it.isNotBlank() }, account.takeIf { it.isNotBlank() })
            StreamResolver.applyProxyFromPrefs(this@MusicService)
            StreamResolver.refreshConfigFromPrefs(this@MusicService)
            StreamResolver.loadTodayCounts(this@MusicService)
            EqualizerManager.load(this@MusicService)
            withContext(Dispatchers.Main) { player?.let { EqualizerManager.applyTo(it.audioSessionId) } }
            stopOnTaskClearVolatile = Prefs.readAsync(this@MusicService, Settings.StopMusicOnTaskClear, false)
            val skipSilence = Prefs.readAsync(this@MusicService, Settings.SkipSilence, false)
            kotlinx.coroutines.withContext(Dispatchers.Main) { player?.skipSilenceEnabled = skipSilence }
            val songCacheMb = Prefs.readAsync(this@MusicService, Settings.MaxSongCacheSize, 1024)
            mediaEvictor.maxBytes = songCacheMb.coerceAtLeast(50) * 1024L * 1024L
        }

        val cacheDir = File(cacheDir, "media_cache").apply { mkdirs() }
        // Evictor starts at the 1 GiB default; the stored size is applied
        // asynchronously below once the preference has been read.
        cache = SimpleCache(cacheDir, mediaEvictor, StandaloneDatabaseProvider(this))

        val upstream = DefaultDataSource.Factory(
            this,
            OkHttpDataSource.Factory(object : okhttp3.Call.Factory {
                override fun newCall(request: okhttp3.Request) = StreamResolver.http.newCall(request)
            })
        )
        val resolving = ResolvingDataSource.Factory(upstream) { dataSpec ->
            val mediaId = MediaItemFactory.mediaIdFromUri(dataSpec.uri)
            val url = StreamResolver.resolveBlocking(
                mediaId,
                MediaItemFactory.titleFromUri(dataSpec.uri),
                MediaItemFactory.artistFromUri(dataSpec.uri),
                MediaItemFactory.albumFromUri(dataSpec.uri)
            )
                ?: throw IOException("No stream for $mediaId")
            if (url.startsWith("content://media/external/audio/media/")) {
                // ReplayGain loudness correction from file tags, when tagged.
                ReplayGainReader.probe(contentResolver, Uri.parse(url))?.let { StreamResolver.recordLoudness(mediaId, it) }
            }
            dataSpec.withUri(Uri.parse(url))
        }
        val cacheDs = CacheDataSource.Factory().setCache(cache!!).setUpstreamDataSourceFactory(resolving)
        val mediaSourceFactory = ProgressiveMediaSource.Factory(cacheDs)

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioOutputPlaybackParams: Boolean
            ): AudioSink =
                DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                    .setAudioProcessors(arrayOf(loudnessProcessor))
                    .build()
        }
        player = ExoPlayer.Builder(this, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true
            )
            .setMediaSourceFactory(mediaSourceFactory)
            .build().apply {
                // skipSilence applied async in init launch (see above)
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        Timber.e(error, "player error: %s", error.errorCodeName)
                        scope.launch {
                            try {
                                if (Prefs.readAsync(this@MusicService, Settings.AutoSkipNextOnError, false)) {
                                    withContext(Dispatchers.Main) {
                                        val p = player ?: return@withContext
                                        val ids = (0 until p.mediaItemCount).map { p.getMediaItemAt(it)?.mediaId ?: "" }
                                        val view = QueueView.build(ids, StreamResolver.globalEnabled, p.currentMediaItemIndex)
                                        val nextVisible = view.nextAfter(p.currentMediaItemIndex)
                                        when {
                                            nextVisible >= 0 -> { p.seekTo(nextVisible, 0L); p.play() }
                                            p.repeatMode == Player.REPEAT_MODE_ALL && view.visibleIndices.isNotEmpty() -> {
                                                p.seekTo(view.visibleIndices.first(), 0L); p.play()
                                            }
                                            p.hasNextMediaItem() -> p.seekToNextMediaItem()
                                        }
                                    }
                                }
                            } catch (e: Exception) { }
                        }
                    }

                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        if (!playWhenReady) {
                            flushPlayProgress(this@MusicService.player?.currentPosition ?: lastObservedPosMs)
                            saveQueue()
                        } else {
                            bluetoothAutoPausedAtMs = -1L
                        }
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_ENDED && StreamResolver.pendingNext.value != null) {
                            val p = this@MusicService.player
                            val target = pendingNextTargetIndex()
                            StreamResolver.pendingNext.value = null
                            if (p != null && target >= 0) {
                                p.seekTo(target, 0L)
                                p.play()
                            }
                        }
                        if (playbackState == Player.STATE_READY) {
                            EqualizerManager.applyTo(this@MusicService.player?.audioSessionId ?: 0)
                            this@MusicService.applyNormalization()
                            val p = this@MusicService.player
                            val mid = p?.currentMediaItem?.mediaId
                            val durMs = p?.duration ?: 0L
                            if (mid != null && durMs > 0) {
                                scope.launch {
                                    try {
                                        val db = (application as App).database
                                        db.songDao().setDurationIfUnknown(currentSongKey ?: SongItem.fromMediaId(mid).second, durMs / 1000)
                                    } catch (e: Exception) { }
                                }
                            }
                        }
                    }

                    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                        // Random mode: intercept AUTO advances BEFORE the
                        // rebuild below, while the previous index is still
                        // current — after a rebuild the timeline's natural
                        // successor becomes current, is outside the snapshot,
                        // and nextPositionAfter would misread it as "not the
                        // tail" (it falls back to the snapshot head). The
                        // snapshot successor of the *previous* song is the
                        // order; at the batch tail a fresh batch is generated
                        // (off-thread today-count refresh first) and playback
                        // jumps to its second entry, the just-finished song
                        // re-pinned at the new head. The seek below lands as a
                        // SEEK transition, so flushing/recording happens for
                        // the real next song only (as with pending-next).
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            item != null &&
                            StreamResolver.randomMode.value &&
                            this@MusicService.player?.repeatMode != Player.REPEAT_MODE_ONE &&
                            this@MusicService.player?.shuffleModeEnabled != true
                        ) {
                            val p = this@MusicService.player
                            if (p != null) {
                                val prev = lastMediaId?.let { pid ->
                                    (0 until p.mediaItemCount).firstOrNull { p.getMediaItemAt(it).mediaId == pid }
                                }
                                val view = StreamResolver.queueView.value
                                val next = if (prev != null) view.nextPositionAfter(prev) else -1
                                if (next >= 0 && next != prev) {
                                    p.seekTo(next, 0L)
                                    p.play()
                                    return
                                }
                                // Batch tail (or previous song outside the
                                // snapshot): regenerate, then continue.
                                scope.launch {
                                    StreamResolver.loadTodayCounts(this@MusicService)
                                    withContext(Dispatchers.Main) {
                                        val pp = this@MusicService.player ?: return@withContext
                                        if (!StreamResolver.randomMode.value) return@withContext
                                        val anchor = pp.currentMediaItemIndex
                                        val order = StreamResolver.generateRandomBatch(pp, anchor)
                                        if (order == null) return@withContext
                                        if (order.size > 1) {
                                            pp.seekTo(order[1], 0L)
                                        } else {
                                            pp.seekTo(anchor, 0L)
                                        }
                                        pp.play()
                                        StreamResolver.rebuildQueueView(pp)
                                        saveQueue()
                                    }
                                }
                                return
                            }
                        }
                        StreamResolver.rebuildQueueView(this@MusicService.player)
                        // Auto-advance onto a parked (source-off) item: jump
                        // to the next visible one, or to the last visible
                        // one when none follows, instead of letting the
                        // resolver fail with "No stream". Detect it via
                        // isPlayable — the view itself exempts the current
                        // index, so view membership would never flag it.
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            item != null &&
                            this@MusicService.player?.shuffleModeEnabled != true &&
                            this@MusicService.player?.repeatMode != Player.REPEAT_MODE_ONE
                        ) {
                            val p = this@MusicService.player ?: return
                            val cur = p.currentMediaItemIndex
                            if (!QueueView.isPlayable(item.mediaId, StreamResolver.globalEnabled)) {
                                val next = StreamResolver.queueView.value.nextOrLast(cur)
                                if (next >= 0) {
                                    p.seekTo(next, 0L)
                                    p.play()
                                    return
                                }
                            }
                        }
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                            StreamResolver.pendingNext.value = null
                        } else if (applyPendingNext(item, reason)) {
                            return
                        }
                        StreamResolver.nowArtworkUri.value = item?.mediaMetadata?.artworkUri?.toString()
                        // Finalize the previous play (credits its last segment
                        // to its event row), then open a new history event
                        // for this item - including same-song replays.
                        flushPlayProgress(lastObservedPosMs)
                        currentEventId = null
                        currentSongKey = null
                        lastMediaId = item?.mediaId
                        flushedPosMs = 0L
                        lastObservedPosMs = 0L
                        item?.mediaId?.let { mid ->
                            val meta = item.mediaMetadata
                            currentSongKey = com.github.nothing3963.music.db.songKey(
                                meta.title?.toString().orEmpty(),
                                com.github.nothing3963.music.db.splitArtistNames(meta.artist?.toString()).firstOrNull(),
                                meta.albumTitle?.toString()
                            )
                        scope.launch {
                            val newId = recordEvent(mid, meta)
                            currentEventId = newId
                            if (newId != null && currentSongKey != null) {
                                val key = currentSongKey!!
                                if (StreamResolver.todayCountsDayStart == StreamResolver.startOfToday()) {
                                    StreamResolver.todayCounts?.merge(key, 1) { old, inc -> old + inc }
                                }
                            }
                        }
                        }
                        saveQueue()
                        scheduleArtworkEnrichment()
                        // Warm the next items' stream URLs while this one plays.
                        this@MusicService.player?.let { StreamPrefetcher.prefetchNext(it) }
                        EqualizerManager.applyTo(this@MusicService.player?.audioSessionId ?: 0)
                        this@MusicService.applyNormalization(item?.mediaId)
                    }

                    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                        flushPlayProgress(old.positionMs)
                        if (old.mediaItem?.mediaId != null && old.mediaItem?.mediaId == new.mediaItem?.mediaId) {
                            // Seek within the same item: continue accounting from the seek target.
                            flushedPosMs = new.positionMs
                            lastObservedPosMs = new.positionMs
                        }
                    }

                    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                        StreamResolver.rebuildQueueView(this@MusicService.player)
                        saveQueue()
                    }
                })
            }

        val callback = object : MediaLibrarySession.Callback {
            override fun onGetLibraryRoot(
                session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
                params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<MediaItem>> =
                Futures.immediateFuture(
                    LibraryResult.ofItem(
                        MediaItemFactory.fromMedia(ROOT_ID, "音乐 Music"), params
                    )
                )

            override fun onGetChildren(
                session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
                parentId: String, page: Int, pageSize: Int, params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
                val items = mutableListOf<MediaItem>()
                player?.let { pl ->
                    for (i in 0 until pl.mediaItemCount) {
                        pl.getMediaItemAt(i)?.let { items.add(it) }
                    }
                }
                return Futures.immediateFuture(LibraryResult.ofItemList(items, params))
            }

            override fun onGetItem(
                session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
                mediaId: String
            ): ListenableFuture<LibraryResult<MediaItem>> {
                val found = (0 until (player?.mediaItemCount ?: 0)).firstNotNullOfOrNull { i ->
                    player?.getMediaItemAt(i)?.takeIf { it.mediaId == mediaId }
                }
                val item = found ?: MediaItemFactory.fromMedia(mediaId, mediaId)
                return Futures.immediateFuture(LibraryResult.ofItem(item, null))
            }

            override fun onSearch(
                session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
                query: String, params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<Void>> =
                Futures.immediateFuture(LibraryResult.ofVoid(params))

            override fun onGetSearchResult(
                session: MediaLibrarySession, browser: MediaSession.ControllerInfo,
                query: String, page: Int, pageSize: Int, params: MediaLibraryService.LibraryParams?
            ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
                Futures.immediateFuture(LibraryResult.ofItemList(emptyList(), params))
        }

        val provider = DefaultMediaNotificationProvider(this)
        provider.setSmallIcon(StreamResolver.notificationIconRes)
        notifProvider = provider
        setMediaNotificationProvider(provider)
        session = MediaLibrarySession.Builder(this, player!!, callback).build()
        startBluetoothAudioWatch()
        restoreQueue()
        // Persist playback position periodically so a process killed while
        // playing still resumes near the right spot instead of track start.
        scope.launch {
            while (true) {
                delay(3000)
                val text = withContext(Dispatchers.Main) {
                    val p = player ?: return@withContext null
                    if (p.isPlaying) {
                        lastObservedPosMs = p.currentPosition
                        flushPlayProgress(p.currentPosition)
                        runCatching { buildQueueJson(p) }.getOrNull()
                    } else null
                }
                if (text != null) {
                    withContext(Dispatchers.IO) {
                        runCatching { queueFile().writeText(text) }
                    }
                }
            }
        }
    }

    /** Rebuilds the playback-visibility view from the live player.
     *  The player is bound to the main thread (built in onCreate without a
     *  custom playback looper), so any caller off the main thread (e.g.
     *  updateSourceConfig reached from Dispatchers.IO via refreshSourceConfig)
     *  must hop back, or touching the player throws
     *  CalledFromWrongThreadException and crashes the process. */
    fun rebuildQueueView() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            StreamResolver.rebuildQueueView(player)
        } else {
            Handler(Looper.getMainLooper()).post { StreamResolver.rebuildQueueView(player) }
        }
    }

    /**
     * Manual next/previous in random mode, following the invisible
     * snapshot's positions. Off the batch tail the next snapshot entry
     * plays (forward) or the previous one (backward); forward at the
     * tail regenerates a fresh batch off-thread (with refreshed today
     * counts) and seeks to its second entry — the current song is
     * re-pinned at the new head, so it never replays from a manual next
     * (a single-entry batch replays the same song instead). Backward at
     * the head is a no-op. Must be called on the main thread (the
     * Compose skip buttons already are).
     */
    fun seekInRandom(direction: Int) {
        val p = player ?: return
        if (p.mediaItemCount == 0) return
        StreamResolver.rebuildQueueView(p)
        val cur = p.currentMediaItemIndex
        val view = StreamResolver.queueView.value
        if (direction < 0) {
            val target = view.prevPositionBefore(cur)
            if (target >= 0 && target != cur) {
                p.seekTo(target, 0L)
                p.play()
            }
            return
        }
        val next = view.nextPositionAfter(cur)
        if (next >= 0 && next != cur) {
            p.seekTo(next, 0L)
            p.play()
            return
        }
        // Batch tail: refresh today's counts off-thread, then regenerate
        // anchored at the current song and jump to the new second entry.
        scope.launch {
            StreamResolver.loadTodayCounts(this@MusicService)
            withContext(Dispatchers.Main) {
                val pp = player ?: return@withContext
                if (!StreamResolver.randomMode.value) return@withContext
                val anchor = pp.currentMediaItemIndex
                val order = StreamResolver.generateRandomBatch(pp, anchor)
                if (order == null) return@withContext
                if (order.size > 1) {
                    pp.seekTo(order[1], 0L)
                } else {
                    pp.seekTo(anchor, 0L)
                }
                pp.play()
                StreamResolver.rebuildQueueView(pp)
                saveQueue()
            }
        }
    }

    /** Raises the audio cache cap immediately; shrinkages apply from next launch. */
    fun applySongCacheSizeMb(mb: Int) {
        val bytes = mb.coerceAtLeast(50) * 1024L * 1024L
        if (bytes > mediaEvictor.maxBytes) mediaEvictor.maxBytes = bytes
    }

    /** Re-reads the stop-on-task-clear preference. */
    fun refreshStopOnTaskClear() {
        scope.launch {
            stopOnTaskClearVolatile = Prefs.readAsync(this@MusicService, Settings.StopMusicOnTaskClear, false)
        }
    }

    /** Re-reads the skip-silence preference and applies it immediately. */
    fun applySkipSilence() {
        scope.launch {
            val v = Prefs.readAsync(this@MusicService, Settings.SkipSilence, false)
            withContext(Dispatchers.Main) { player?.skipSilenceEnabled = v }
        }
    }

    /** Re-reads proxy preferences and rebuilds the network clients. */
    fun applyProxyNow() {
        scope.launch { StreamResolver.applyProxyFromPrefs(this@MusicService) }
    }

    /**
     * Applies audio normalization for [mediaId] (defaults to the current
     * item) through the [LoudnessProcessor] in the audio pipeline:
     * - setting off: processor disabled, unity player volume;
     * - known loudness correction (YouTube/ReplayGain/session cache):
     *   static gain inside the processor;
     * - unknown: dynamic mode - LUFS is measured live (short-term early,
     *   cumulative gated integrated as it converges) and the smoothed
     *   gain follows it; after >= [MIN_MEASURE_SECONDS] the measured
     *   correction is cached in [StreamResolver] for later plays.
     * The preference is read fresh so UI toggles take effect immediately.
     */
    fun applyNormalization(mediaId: String? = null) {
        val targetId = mediaId ?: player?.currentMediaItem?.mediaId ?: return
        normalizationJob?.cancel()
        normalizationJob = scope.launch {
            val enabled = Prefs.readAsync(this@MusicService, Settings.AudioNormalization, false)
            if (!enabled) {
                loudnessProcessor.setMode(LoudnessProcessor.Mode.DISABLED)
                setPlayerVolume(targetId, 1f)
                return@launch
            }
            val knownDb = StreamResolver.loudnessCorrectionDb(targetId)
            if (knownDb != null) {
                loudnessProcessor.setMode(LoudnessProcessor.Mode.STATIC, knownDb)
                setPlayerVolume(targetId, 1f)
                return@launch
            }
            loudnessProcessor.setMode(LoudnessProcessor.Mode.DYNAMIC)
            setPlayerVolume(targetId, 1f)
            var lastSnapshot: LoudnessProcessor.Snapshot? = null
            try {
                while (true) {
                    val currentId = withContext(Dispatchers.Main) { player?.currentMediaItem?.mediaId }
                    if (currentId != targetId) break
                    loudnessProcessor.snapshot()?.let { lastSnapshot = it }
                    delay(1000)
                }
            } catch (e: CancellationException) {
                finalizeMeasured(targetId, lastSnapshot)
                throw e
            }
            finalizeMeasured(targetId, lastSnapshot)
        }
    }

    private fun finalizeMeasured(mediaId: String, snap: LoudnessProcessor.Snapshot?) {
        val integrated = snap?.integratedLufs ?: return
        val sampleRate = snap.sampleRate
        if (sampleRate <= 0) return
        if (snap.frames < sampleRate * MIN_MEASURE_SECONDS) return
        StreamResolver.recordLoudness(mediaId, LoudnessProcessor.TARGET_LUFS - integrated)
    }

    private suspend fun setPlayerVolume(mediaId: String, gain: Float) {
        withContext(Dispatchers.Main) {
            val p = player ?: return@withContext
            if (p.currentMediaItem?.mediaId != mediaId) return@withContext
            p.volume = gain
        }
    }

    /**
     * Embeds locally cached artwork bytes into the current item's metadata
     * only, so session consumers that read the metadata bitmap (media
     * notification, Bluetooth/AVRCP, Android Auto) get image data instead of
     * only the remote artwork URI. Queue/list items other than the current
     * one carry no image bytes (artworkUri strings only) to keep the queue
     * parcel small for Bluetooth browsing stacks. Items are replaced by
     * mediaId match only, at most once per item.
     */
    private fun scheduleArtworkEnrichment() {
        if (artworkEnrichRunning) {
            artworkRerunRequested = true
            return
        }
        artworkEnrichRunning = true
        scope.launch {
            try {
                val targets: List<Pair<Int, MediaItem>> = withContext(Dispatchers.Main) {
                    val p = player ?: return@withContext emptyList()
                    if (p.mediaItemCount == 0) return@withContext emptyList()
                    val current = p.currentMediaItemIndex
                    val indexes = listOf(current)
                    indexes.mapNotNull { i -> p.getMediaItemAt(i)?.let { i to it } }
                }
                for ((index, item) in targets) {
                    val metadata = item.mediaMetadata
                    if (metadata.artworkData != null) continue
                    val artUrl = metadata.artworkUri?.toString() ?: continue
                    val bytes = ArtworkCache.jpegBytesFor(artUrl) ?: continue
                    withContext(Dispatchers.Main) {
                        val p = player ?: return@withContext
                        if (index !in 0 until p.mediaItemCount) return@withContext
                        val now = p.getMediaItemAt(index) ?: return@withContext
                        if (now.mediaId != item.mediaId) return@withContext
                        if (now.mediaMetadata.artworkData != null) return@withContext
                        val wasCurrent = index == p.currentMediaItemIndex
                        val pos = if (wasCurrent) p.currentPosition else 0L
                        val enriched = now.buildUpon()
                            .setMediaMetadata(
                                now.mediaMetadata.buildUpon()
                                    .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                                    .build()
                            )
                            .build()
                        p.replaceMediaItem(index, enriched)
                        if (wasCurrent && kotlin.math.abs(p.currentPosition - pos) > 1000L) {
                            p.seekTo(index, pos)
                        }
                    }
                }
            } finally {
                artworkEnrichRunning = false
                if (artworkRerunRequested) {
                    artworkRerunRequested = false
                    scheduleArtworkEnrichment()
                }
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    private fun isBluetoothAudioType(type: Int): Boolean = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_HEARING_AID -> true
        else -> false
    }

    private fun startBluetoothAudioWatch() {
        val manager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = manager
        // A Bluetooth sink already connected at service start counts as seen:
        // only the added-callback runs later when it disconnects.
        runCatching {
            if (manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isBluetoothAudioType(it.type) }) {
                hasSeenBluetoothAudioDevice = true
            }
        }
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                if (!addedDevices.any { isBluetoothAudioType(it.type) }) return
                hasSeenBluetoothAudioDevice = true
                // Resume only playback we auto-paused on the last disconnect,
                // still inside the reconnect window, and only when the player
                // is merely paused (not ended / not already playing).
                val sincePause = SystemClock.elapsedRealtime() - bluetoothAutoPausedAtMs
                if (bluetoothAutoPausedAtMs >= 0L &&
                    sincePause >= 0L && sincePause < BLUETOOTH_RESUME_WINDOW_MS) {
                    bluetoothAutoPausedAtMs = -1L
                    val p = player
                    if (p != null && !p.isPlaying && p.playbackState != Player.STATE_ENDED) {
                        p.play()
                        Timber.i("Resumed playback: Bluetooth audio reconnected")
                    }
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                val removedBluetooth = removedDevices.filter { isBluetoothAudioType(it.type) }
                if (removedBluetooth.isEmpty()) return
                if (!hasSeenBluetoothAudioDevice) return
                // The removed set can be stale during transitions: re-read the
                // live device list and only pause when no Bluetooth audio sink
                // remains at all (another device still connected, or quickly
                // reconnected, keeps playback running).
                val anyBluetoothLeft = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    .any { isBluetoothAudioType(it.type) }
                if (!anyBluetoothLeft) {
                    hasSeenBluetoothAudioDevice = false
                    val p = player
                    if (p != null && p.isPlaying) {
                        bluetoothAutoPausedAtMs = SystemClock.elapsedRealtime()
                        p.pause()
                        Timber.i("Paused playback: last Bluetooth audio device disconnected")
                    }
                }
            }
        }
        bluetoothAudioCallback = callback
        // audioDeviceCallback needs the main looper; ExoPlayer is confined to
        // the main/application thread, so callbacks land on the right thread.
        runCatching { manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }
            .onFailure { Timber.w(it, "Bluetooth audio watch registration failed") }
    }

    private fun stopBluetoothAudioWatch() {
        val callback = bluetoothAudioCallback ?: return
        runCatching { audioManager?.unregisterAudioDeviceCallback(callback) }
        bluetoothAudioCallback = null
        audioManager = null
        hasSeenBluetoothAudioDevice = false
        bluetoothAutoPausedAtMs = -1L
    }

    override fun onDestroy() {
        stopBluetoothAudioWatch()
        flushPlayProgress(lastObservedPosMs)
        saveQueue()
        session?.run { player.release(); release() }
        session = null
        player = null
        cache?.release()
        cache = null
        scope.cancel()
        instance = null
        super.onDestroy()
    }

    /**
     * Credits listened time up to [endPosMs] for the current play to its
     * history event row and the song's total play time. Called on pause,
     * seek, track transitions (with the previous track's last observed
     * position) and periodically while playing, so the final segment of
     * a track is not lost on auto-advance.
     */
    private fun flushPlayProgress(endPosMs: Long) {
        val mediaId = lastMediaId ?: return
        val delta = (endPosMs - flushedPosMs).coerceAtLeast(0L)
        if (delta < 1000L) return
        flushedPosMs = endPosMs
        val eventId = currentEventId
        val dbId = currentSongKey ?: SongItem.fromMediaId(mediaId).second
        scope.launch {
            try {
                if (Prefs.readAsync(this@MusicService, Settings.PauseListenHistory, false)) return@launch
                if (StreamResolver.isBlacklisted(listOfNotNull(currentSongKey?.split("|")?.getOrNull(1)))) return@launch
                val db = (application as App).database
                eventId?.let { db.eventDao().addPlayTime(it, delta) }
                db.songDao().addPlayTime(dbId, delta)
            } catch (e: Exception) { }
        }
    }

    /** Playlist index of the pending "play next" song, or -1 when absent/stale. */
    private fun pendingNextTargetIndex(): Int {
        val (pendingId, pendingIndex) = StreamResolver.pendingNext.value ?: return -1
        val p = player ?: return -1
        if (p.mediaItemCount == 0) return -1
        if (pendingIndex in 0 until p.mediaItemCount && p.getMediaItemAt(pendingIndex).mediaId == pendingId) {
            return pendingIndex
        }
        val cur = p.currentMediaItemIndex
        for (k in 1..p.mediaItemCount) {
            val idx = (cur + k) % p.mediaItemCount
            if (p.getMediaItemAt(idx).mediaId == pendingId) return idx
        }
        return -1
    }

    /**
     * Redirects an automatic/manual advance to the pending "play next" song
     * without reordering the queue. Returns true when a redirect seek was
     * issued (caller should skip handling the briefly-current item).
     */
    private fun applyPendingNext(item: MediaItem?, reason: Int): Boolean {
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
            reason != Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
        ) return false
        val pending = StreamResolver.pendingNext.value ?: return false
        val p = player ?: return false
        if (item?.mediaId == pending.first) {
            StreamResolver.pendingNext.value = null
            return false
        }
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && p.repeatMode == Player.REPEAT_MODE_ONE) {
            return false
        }
        val target = pendingNextTargetIndex()
        StreamResolver.pendingNext.value = null
        if (target < 0) return false
        p.seekTo(target, 0L)
        p.play()
        return true
    }

    /**
     * Opens a history event for this play (one per play, including
     * same-song replays) and ensures the song (+artists) exist in the
     * library DB. [meta] is snapshotted synchronously at transition
     * time by the caller. Returns the new event row id, or null when
     * listening-history recording is paused / on failure.
     */
    private suspend fun recordEvent(mediaId: String, meta: MediaMetadata?): Long? {
        try {
            if (Prefs.readAsync(this, Settings.PauseListenHistory, false)) return null
            val db = (application as App).database
            val (source, id) = SongItem.fromMediaId(mediaId)
            val now = System.currentTimeMillis()
            val title = meta?.title?.toString()?.takeIf { it.isNotBlank() } ?: id
            val artistText = meta?.artist?.toString()
            val albumTitle = meta?.albumTitle?.toString()?.takeIf { it.isNotBlank() }
            val artwork = meta?.artworkUri?.toString()
            val artistNames = com.github.nothing3963.music.db.splitArtistNames(artistText)
            if (StreamResolver.isBlacklisted(artistNames)) return null
            val primaryArtist = artistNames.firstOrNull()
            val effectiveAlbum = albumTitle?.takeIf { !com.github.nothing3963.music.db.isMissingAlbum(it) }
            val existing = com.github.nothing3963.music.db.resolveExistingSong(db.songDao(), title, primaryArtist, albumTitle, source.name)
            val dbKey = existing?.id ?: com.github.nothing3963.music.db.songKey(title, primaryArtist, effectiveAlbum)
            if (existing == null) {
                db.songDao().insert(
                    Song(
                        id = dbKey, title = title,
                        duration = -1L,
                        thumbnailUrl = artwork,
                        albumName = effectiveAlbum,
                        trackNumber = meta?.trackNumber ?: 0,
                        albumArtist = com.github.nothing3963.music.db.firstAlbumArtist(meta?.albumArtist?.toString()),
                        releaseYear = meta?.recordingYear ?: 0,
                        createDate = now, modifyDate = now,
                        sourceIds = com.github.nothing3963.music.db.mergeSourceIds(null, source.name, id)
                    )
                )
            } else {
                db.songDao().update(
                    existing.copy(
                        thumbnailUrl = existing.thumbnailUrl ?: artwork,
                        albumName = existing.albumName?.takeIf { !com.github.nothing3963.music.db.isMissingAlbum(it) } ?: effectiveAlbum,
                        trackNumber = (meta?.trackNumber ?: 0).takeIf { it > 0 } ?: existing.trackNumber,
                        albumArtist = com.github.nothing3963.music.db.firstAlbumArtist(meta?.albumArtist?.toString())
                            ?: existing.albumArtist?.let { com.github.nothing3963.music.db.firstAlbumArtist(it) },
                        releaseYear = (meta?.recordingYear ?: 0).takeIf { it > 0 } ?: existing.releaseYear,
                        sourceIds = com.github.nothing3963.music.db.mergeSourceIds(existing.sourceIds, source.name, id),
                        modifyDate = now
                    )
                )
            }
            if (artistNames.isNotEmpty()) {
                artistNames.forEachIndexed { index, artistName ->
                        val key = com.github.nothing3963.music.db.artistKey(artistName)
                        val existingArtist = db.artistDao().getById(key)
                        db.artistDao().insert(
                            Artist(
                                id = key,
                                name = existingArtist?.name ?: artistName,
                                sourceIds = com.github.nothing3963.music.db.mergeSourceIds(existingArtist?.sourceIds, source.name, null),
                                thumbnailUrl = existingArtist?.thumbnailUrl,
                                bannerUrl = existingArtist?.bannerUrl,
                                description = existingArtist?.description,
                                createDate = existingArtist?.createDate ?: now,
                                lastUpdateTime = now
                            )
                        )
                        db.mapDao().insertSongArtists(
                            listOf(
                                SongArtistMap(
                                    songId = dbKey, artistId = key, position = index
                                )
                            )
                        )
                    }
            }
            val inserted = db.eventDao().insert(DbEvent(songId = dbKey, timestamp = now, playTime = 0L))
            return inserted
        } catch (e: Exception) {
            Timber.w(e, "recordEvent failed")
            return null
        }
    }

    private fun queueFile(): File = File(filesDir, "queue.json")

    fun saveQueue() {
        val p = player ?: return
        val text = try {
            buildQueueJson(p)
        } catch (e: Exception) {
            Timber.w(e, "saveQueue failed")
            return
        }
        scope.launch(Dispatchers.IO) {
            try {
                queueFile().writeText(text)
            } catch (e: Exception) {
                Timber.w(e, "saveQueue failed")
            }
        }
    }

    private fun buildQueueJson(p: Player): String {
        val arr = JSONArray()
        for (i in 0 until p.mediaItemCount) {
            val item = p.getMediaItemAt(i) ?: continue
            val o = JSONObject()
            o.put("mediaId", item.mediaId)
            o.put("title", item.mediaMetadata.title?.toString() ?: "")
            o.put("artist", item.mediaMetadata.artist?.toString() ?: "")
            o.put("album", item.mediaMetadata.albumTitle?.toString() ?: "")
            o.put("artwork", item.mediaMetadata.artworkUri?.toString() ?: "")
            o.put("index", i)
            arr.put(o)
        }
            val root = JSONObject()
            root.put("items", arr)
            root.put("index", if (p.mediaItemCount > 0) p.currentMediaItemIndex else 0)
            root.put("position", p.currentPosition)
            root.put("shuffle", p.shuffleModeEnabled)
            root.put("repeat", p.repeatMode)
            root.put("randomMode", StreamResolver.randomMode.value)
            return root.toString()
        }

        fun refreshNotificationIcon() {
        notifProvider?.setSmallIcon(StreamResolver.notificationIconRes)
        // triggerNotificationUpdate must run on the application (main) thread;
        // callers may be on IO/background threads.
        if (Looper.myLooper() == Looper.getMainLooper()) {
            triggerNotificationUpdate()
        } else {
            Handler(Looper.getMainLooper()).post { triggerNotificationUpdate() }
        }
    }

    private fun restoreQueue() {
        val p = player ?: return
        scope.launch {
            try {
                val persistent = Prefs.readAsync(this@MusicService, Settings.PersistentQueue, true)
                if (!persistent) return@launch
                val f = queueFile()
                if (!f.exists()) return@launch
                val root = JSONObject(f.readText())
                val arr = root.optJSONArray("items") ?: return@launch
                if (arr.length() == 0) return@launch
                val items = mutableListOf<MediaItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    items.add(
                        MediaItemFactory.fromMedia(
                            mediaId = o.optString("mediaId"),
                            title = o.optString("title"),
                            artist = o.optString("artist"),
                            album = o.optString("album"),
                            artwork = o.optString("artwork").takeIf { it.isNotBlank() }
                        )
                    )
                }
                val idx = root.optInt("index", 0).coerceIn(0, items.lastIndex)
        val pos = root.optLong("position", 0L)
        // ExoPlayer must be touched from the application thread.
        withContext(Dispatchers.Main) {
            val random = root.optBoolean("randomMode", false)
            if (random) {
                StreamResolver.randomMode.value = true
                StreamResolver.randomSnapshot = null
                StreamResolver.randomSnapshotMediaIds = null
            }
            p.setMediaItems(items, idx, pos)
            p.shuffleModeEnabled = root.optBoolean("shuffle", false)
            p.repeatMode = root.optInt("repeat", Player.REPEAT_MODE_OFF)
            if (random) p.repeatMode = Player.REPEAT_MODE_OFF
            p.prepare()
                    // Resume playback from the last position when the app reopens.
                    p.play()
                    scheduleArtworkEnrichment()
                }
            } catch (e: Exception) {
                Timber.w(e, "restoreQueue failed")
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        saveQueue()
        val stop = stopOnTaskClearVolatile
        if (stop) {
            player?.stop()
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }
}
