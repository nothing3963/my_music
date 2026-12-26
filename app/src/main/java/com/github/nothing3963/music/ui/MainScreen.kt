package com.github.nothing3963.music.ui

import android.app.Activity
import android.content.ComponentName
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.compose.AsyncImage
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.network.DEFAULT_CATEGORIES_ENABLED_SOURCES
import com.github.nothing3963.music.network.DEFAULT_RANKINGS_ENABLED_SOURCES
import com.github.nothing3963.music.network.RECOMMENDATION_CAPABLE_SOURCES
import com.github.nothing3963.music.network.ParsedLyrics
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.playback.MediaItemFactory
import com.github.nothing3963.music.playback.MusicService
import com.github.nothing3963.music.playback.StreamPrefetcher
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.loadLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import com.github.nothing3963.music.db.entities.Song as DbSong

/**
 * Rolling current lyric for the wide mini player bar (wraps to at most two
 * lines; the caller reserves fixed cover / song-info / transport zones and
 * gives this segment only the leftover middle blank, so the transport
 * buttons and title/artist never shift when a lyric appears or wraps).
 *
 * On wide/landscape windows the mini bar otherwise shows only cover, title
 * and transport buttons with a large empty middle. This fetches lyrics for
 * the current track (same path as the full player) and shows the line at
 * the current playback position; tapping the text opens the full player.
 * Hidden entirely on compact windows and while the full player is showing.
 */
@Composable
private fun MiniPlayerLyric(
    vm: AppViewModel,
    controller: MediaController?,
    mediaId: String?,
    title: String,
    artist: String,
    artwork: String?,
    album: String?,
    durationMs: Long,
    position: Long,
    show: Boolean,
) {
    if (!show || mediaId.isNullOrBlank()) return
    val (source, rawId) = SongItem.fromMediaId(mediaId)
    // Mirror PlayerScreen's fetch item exactly (real duration + album): the
    // lyrics service picks a version by duration, so a placeholder duration
    // can return a different, misaligned lyric timeline than the full player.
    val songItem = remember(mediaId, title, artist, album, durationMs) {
        SongItem(
            id = rawId, title = title, duration = if (durationMs > 0) durationMs / 1000 else -1,
            artists = com.github.nothing3963.music.db.artistRefsFrom(artist),
            album = album?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
            thumbnailUrl = artwork, source = source,
            artistText = com.github.nothing3963.music.db.normalizeArtistText(artist)
        )
    }
    val minibSong by vm.db.songDao().observeById(com.github.nothing3963.music.db.dbKeyOf(songItem)).collectAsState(initial = null)
    val sourceOverride = minibSong?.lyricsSource
    var lyrics by remember(mediaId, sourceOverride) { mutableStateOf<ParsedLyrics?>(null) }
    var loading by remember(mediaId, sourceOverride) { mutableStateOf(false) }
    // See PlayerScreen: a fetch made before the player reported the real
    // duration may carry a wrong-version timeline; refetch once known.
    var lyricsKnown by remember(mediaId, sourceOverride) { mutableStateOf(false) }
    LaunchedEffect(mediaId, sourceOverride, durationMs > 0) {
        // No in-flight guard (see PlayerScreen): the restart when the
        // duration becomes known must fetch even if the cancelled
        // predecessor has not cleared its loading flag yet.
        if (lyrics != null && !(durationMs > 0 && !lyricsKnown)) return@LaunchedEffect
        loading = true
        try {
            // Same short retry as the full player: a null result is not
            // cached, but nothing would re-run this effect on its own, so
            // the bar would stay blank until the full lyrics view loaded.
            var fetched = try { vm.loadLyrics(songItem, sourceOverride) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            var attempt = 0
            while (fetched == null && isActive && attempt < 4) {
                attempt++
                delay(2000L * attempt)
                if (!isActive) break
                fetched = try { vm.loadLyrics(songItem, sourceOverride) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
            }
            if (!isActive) return@LaunchedEffect
            lyrics = fetched
            lyricsKnown = songItem.duration > 0
        } finally {
            loading = false
        }
    }
    // The bar's coarse 500ms tick quantizes position to up to 0.5s late, so
    // the lyric lagged the full player. Sample the controller at 100ms
    // while playing (position-derived only; no extra recomposition churn
    // beyond the text change itself). A Player.Listener refreshes the
    // position the instant it jumps — most importantly the auto-resume
    // seek to the persisted position on cold start, which the 100ms poll
    // would otherwise show as the opening line for one poll cycle (and
    // the line then "jumps" out of sync with the full player). Seeks,
    // media-item transitions and play/pause transitions all refresh;
    // the poll stays as the steady-state fallback while playing.
    var livePosition by remember(mediaId, controller) { mutableLongStateOf(position) }
    DisposableEffect(controller, mediaId) {
        val c = controller
        if (c == null) {
            onDispose { }
        } else {
            fun refresh() {
                livePosition = if (c.mediaItemCount > 0) c.currentPosition else 0L
            }
            val listener = object : Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    refresh()
                }

                override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                    refresh()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    refresh()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    refresh()
                }
            }
            c.addListener(listener)
            refresh()
            onDispose { c.removeListener(listener) }
        }
    }
    LaunchedEffect(controller, mediaId) {
        val c = controller ?: return@LaunchedEffect
        while (true) {
            livePosition = if (c.mediaItemCount > 0) c.currentPosition else 0L
            delay(100)
        }
    }
    val effectivePosition = if (controller != null) livePosition else position
    // Same per-song lyrics offset as the full player (song row column).
    val lyricPosition = (effectivePosition + (minibSong?.lyricsOffsetMs ?: 0).toLong()).coerceAtLeast(0L)
    val text = lyrics?.let { parsed ->
        val idx = parsed.lineIndexAt(lyricPosition)
        parsed.lines.getOrNull(idx)?.text?.takeIf { it.isNotBlank() }
    }
    // No lyric line yet (loading done, nothing found): don't leave an empty
    // icon floating in the middle of the bar.
    if (text.isNullOrBlank() && !loading) return
    // Text only (no leading icon): the whole reserved middle width is
    // available for the lyric line(s). Only inside the caller's reserved
    // middle segment: fill that width and wrap within it; the caller
    // already padded gutters between the zones.
    Box(Modifier.fillMaxWidth()) {
        AnimatedContent(
                targetState = text,
                transitionSpec = {
                    (fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 2 }) togetherWith
                        (fadeOut(tween(300)) + slideOutVertically(tween(300)) { -it / 2 })
                },
                label = "miniLyric"
            ) { line ->
                Text(
                    line ?: if (loading) "…" else "",
                    // Wrap instead of truncating inside the reserved middle
                    // width: an over-long lyric line wraps (at most two
                    // lines, then ellipsizes) and never squeezes the song
                    // info or transport buttons out of the bar. Two lines
                    // of titleSmall fit inside the 48dp cover height, so
                    // the bar height stays stable while playing.
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2,
                    softWrap = true,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
}

fun fmtDuration(sec: Long): String {
    if (sec <= 0) return ""
    val m = sec / 60; val s = sec % 60
    return if (m >= 60) "%d:%02d:%02d".format(m / 60, m % 60, s) else "%d:%02d".format(m, s)
}

fun DbSong.toItem(): SongItem {
    // Local file first: a merged row with a LOCAL sourceId plays the on-device file.
    val preferred = defaultSource?.let { Source.fromStoredId(it) }
    val picked = com.github.nothing3963.music.db.pickSourceArtistId(
        sourceIds,
        listOfNotNull(preferred, Source.LOCAL) + DEFAULT_CANDIDATE_ORDER
    )
    val (src, rawId) = picked ?: ((if (id.isNotEmpty() && id.all { it.isDigit() }) Source.KUWO else Source.YOUTUBE) to id)
    return SongItem(
        id = rawId, title = title, duration = duration, thumbnailUrl = thumbnailUrl,
        // albumId is the library album key (artist|title), not a per-source raw id;
        // never expose it as AlbumRef.id or re-saving would poison album.sourceIds.
        album = albumName?.let { AlbumRef(null, it) },
        source = src,
        dbKey = id,
        trackNumber = trackNumber,
        albumArtist = albumArtist,
        releaseYear = releaseYear
    )
}

fun artistTextOf(item: SongItem): String =
    com.github.nothing3963.music.db.artistDisplayText(item.artists, item.artistText)

sealed interface Route {
    data object Player : Route
    data object SearchPage : Route
    data object HistoryStatsPage : Route
    data object ArtistBlacklist : Route
    data object LocalSongs : Route
    data object ImportPlaylist : Route
    data object QueuePage : Route
    data class SettingsPage(val page: String) : Route
    data class Album(val id: String, val title: String?) : Route
    /** Album detail backed by the local library (songs saved in the DB), not a remote source. */
    data class LibraryAlbum(val id: String, val title: String?) : Route
    data class Artist(val id: String, val name: String) : Route
    data class LibraryArtist(val name: String) : Route
    data class OnlineArtist(val source: Source, val id: String, val name: String, val thumbnailUrl: String? = null, val songCount: Int? = null) : Route
    data class KuwoArtist(val id: String, val name: String) : Route
    data class KugouArtist(val name: String) : Route
    data class QqArtist(val id: String, val name: String) : Route
    data class QqAlbum(val id: String, val title: String?) : Route
    data class NetEaseArtist(val id: String, val name: String) : Route
    data class NetEaseAlbum(val id: String, val title: String?) : Route
    /** Capability-driven playlist detail: the source declares PLAYLISTS;
     *  the generic screen resolves it through SongSource.playlistDetail. */
    data class SourcePlaylist(val source: Source, val id: String, val title: String?) : Route
    /** Capability-driven chart detail: the source declares RANKINGS;
     *  the generic screen resolves it through SongSource.rankingSongs.
     *  [thumbnailUrl] carries the chart cover from the list item so the
     *  detail header can show it without re-fetching the ranking list. */
    data class Ranking(val source: Source, val id: String, val title: String?, val thumbnailUrl: String? = null) : Route
    data class DbPlaylistRoute(val id: String, val name: String) : Route
}

/** Process-memory record of the sub-tab each page had selected. The bottom
 *  tabs are composed conditionally (when (tab)), so switching away disposes
 *  a page's composition and its plain `remember` state; selections kept here
 *  (owned by MainScreen, which never leaves composition) survive the switch. */
class PageSelectionMemory {
    val homePage = mutableIntStateOf(0)
    val searchTypeTab = mutableIntStateOf(0)
    val recommendedOrder = mutableStateOf("new")
    val categoryBySource = mutableStateMapOf<Source, CategorySelection>()
}

data class CategorySelection(val group: Int, val tagId: String?, val tagName: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(vm: AppViewModel = viewModel()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var controller by remember { mutableStateOf<MediaController?>(null) }
    DisposableEffect(Unit) {
        val token = SessionToken(ctx, ComponentName(ctx, MusicService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        val listener = Runnable { controller = future.get() }
        future.addListener(listener, ContextCompat.getMainExecutor(ctx))
        onDispose {
            controller = null
            MediaController.releaseFuture(future)
        }
    }

    var tab by remember { mutableIntStateOf(0) }
    var songsTabSeed by remember { mutableIntStateOf(0) }
    var songsTabTarget by remember { mutableStateOf(SongsTab.LIBRARY) }
    // Sub-tab selections of search/home pages, kept in memory across bottom-tab switches.
    val pageMemory = remember { PageSelectionMemory() }
    // Per-song selected/current state, keyed by song identity, so the same
    // song stays selected when a list is re-entered after a detail round trip.
    val songSelectionMemory = remember { mutableStateMapOf<String, Boolean>() }
    var routeStack by remember { mutableStateOf<List<Route>>(emptyList()) }
    // Pages stay composed after being visited (hidden at alpha 0 while not
    // active). This preserves scroll position, sub-tabs, sort order and row
    // selection, and avoids re-fetching detail data when returning via back.
    val cachedRoutes = remember { mutableStateListOf<Route>() }
    val cachedTabs = remember { mutableStateListOf<Int>(tab) }
    val route = routeStack.lastOrNull()
    fun pushRoute(r: Route) {
        routeStack = routeStack + r
        if (r !in cachedRoutes) cachedRoutes.add(r)
    }
    fun popRoute() { routeStack = routeStack.dropLast(1) }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(controller) {
        while (true) { tick++; delay(500) }
    }
    // Opening the app with a non-empty queue (live or restored via
    // PersistentQueue) goes straight to the player instead of Home.
    // Poll briefly because queue restore runs asynchronously in the service.
    LaunchedEffect(controller) {
        val c = controller ?: return@LaunchedEffect
        var waitedMs = 0
        while (waitedMs < 3000 && routeStack.isEmpty()) {
            if (c.mediaItemCount > 0) {
                pushRoute(Route.Player)
                break
            }
            delay(250)
            waitedMs += 250
        }
    }
    // Home tab hosts recommended playlists / rankings / category playlists:
    // hide it only when all three kinds of sources are switched off (or
    // globally disabled); any one kind still on keeps the tab visible.
    val recEnabledRaw by Prefs.flow(ctx, Settings.SourceRecommendationsEnabled, formatSources(RECOMMENDATION_CAPABLE_SOURCES)).collectAsState(initial = formatSources(RECOMMENDATION_CAPABLE_SOURCES))
    val rankingsEnabledRaw by Prefs.flow(ctx, Settings.SourceRankingsEnabled, formatSources(DEFAULT_RANKINGS_ENABLED_SOURCES)).collectAsState(initial = formatSources(DEFAULT_RANKINGS_ENABLED_SOURCES))
    val categoriesEnabledRaw by Prefs.flow(ctx, Settings.SourceCategoriesEnabled, formatSources(DEFAULT_CATEGORIES_ENABLED_SOURCES)).collectAsState(initial = formatSources(DEFAULT_CATEGORIES_ENABLED_SOURCES))
    val globalEnabledRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(ALL_SOURCES.toSet())).collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    val globalNow = if (sourcesMasterOn) parseSourceSet(globalEnabledRaw, ALL_SOURCES.toSet()) else emptySet()
    val showHomeTab = parseSourceSet(recEnabledRaw, RECOMMENDATION_CAPABLE_SOURCES).intersect(globalNow).isNotEmpty() ||
        parseSourceSet(rankingsEnabledRaw, DEFAULT_RANKINGS_ENABLED_SOURCES).intersect(globalNow).isNotEmpty() ||
        parseSourceSet(categoriesEnabledRaw, DEFAULT_CATEGORIES_ENABLED_SOURCES).intersect(globalNow).isNotEmpty()
    LaunchedEffect(showHomeTab, tab) {
        if (tab == 0 && !showHomeTab) tab = 1
        if (tab == 3) tab = 0
    }

    LaunchedEffect(Unit) {
        try {
            tab = when (Prefs.readAsync(ctx, Settings.DefaultOpenTab, "Home")) {
                "Songs" -> 1
                "Playlists" -> 2
                "Categories" -> 0
                "Profile" -> 4
                else -> 0
            }
        } catch (e: Exception) { }
    }

    fun playSongs(items: List<SongItem>, index: Int) {
        if (items.isEmpty()) return
        val c = controller ?: return
        // Blacklisted artists' songs stay out of batch queues; an explicitly tapped song still plays.
        val target = items.getOrNull(index)
        val filtered = items.filter { it === target || !StreamResolver.isBlacklisted(it) }
        val newIndex = filtered.indexOf(target).coerceAtLeast(0)
        c.setMediaItems(filtered.map { MediaItemFactory.fromSongItem(it) }, newIndex, 0L)
        // Warm the first stream URLs in the background while the queue starts.
        StreamPrefetcher.prefetchSongs(filtered, newIndex)
        c.prepare(); c.play()
        // Stay on the current page; the mini player above
        // the tab bar opens the full player.
    }

    fun playOne(item: SongItem) = playSongs(listOf(item), 0)

    BackHandler(route != null) { popRoute() }

    // Privacy gate on first launch (no splash screen).
    val privacyAgreed by Prefs.flow(ctx, Settings.PrivacyAgreed, false).collectAsState(initial = null)

    AdaptiveLayoutRoot {
    val adaptive = LocalWindowAdaptive.current
    val statusTop = statusBarTopDp()
    val navBottom = navigationBarBottomDp()
    val edgeInsetPx by Prefs.flow(ctx, Settings.EdgeInsetPx, 0).collectAsState(initial = 0)
    val density = LocalDensity.current
    val edgeInset = with(density) { edgeInsetPx.coerceIn(0, 60).toDp() }
    val landscapeNavSide by Prefs.flow(ctx, Settings.LandscapeNavSide, "LEFT").collectAsState(initial = "LEFT")
    // Content host shared by the compact (bottom-bar) and wide (rail) shells:
    // every visited tab/route stays composed, so scroll offsets, filters and
    // loaded data survive rotation and navigation.
    @Composable
    fun RailContent() {
        LaunchedEffect(tab, route) {
            if (route == null && tab !in cachedTabs) cachedTabs.add(tab)
        }
        cachedTabs.forEach { t ->
            val active = route == null && t == tab
            Box(
                Modifier.fillMaxSize()
                    .zIndex(if (active) 1f else 0f)
                    .then(if (active) Modifier else Modifier.graphicsLayer(alpha = 0f))
            ) {
                when (t) {
                    0 -> HomeScreen(vm, onOpen = { pushRoute(it) }, onPlay = { playOne(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller, pageMemory = pageMemory)
                    1 -> SongsScreen(vm, onOpen = { pushRoute(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller, tabSeed = songsTabSeed, tabTarget = songsTabTarget, songSelectionMemory = songSelectionMemory)
                    2 -> QueueScreen(vm, controller, tick, onBack = { tab = 0 }, onOpen = { pushRoute(it) }, active = active)
                    else -> ProfileScreen(vm, onOpen = { pushRoute(it) }, onSelectTab = { tab = it }, onOpenSongsTab = { target -> songsTabTarget = target; songsTabSeed++; tab = 1 }, active = active)
                }
            }
        }
        Box(
            Modifier.fillMaxSize().zIndex(0.5f).clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
        )
        cachedRoutes.forEach { r ->
            val active = r == route
            Box(
                Modifier.fillMaxSize()
                    .zIndex(if (active) 2f else 0f)
                    .then(if (active) Modifier else Modifier.graphicsLayer(alpha = 0f))
            ) {
                when (r) {
                    Route.Player -> PlayerScreen(vm, controller, tick, onShowQueueTab = { routeStack = emptyList(); tab = 2 }) { pushRoute(it) }
                    Route.SearchPage -> SearchScreen(vm, onOpen = { pushRoute(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller, onBack = { popRoute() }, pageMemory = pageMemory)
                    Route.HistoryStatsPage -> HistoryStatsScreen(vm, controller, { popRoute() }, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                    Route.ArtistBlacklist -> ArtistBlacklistScreen(vm) { popRoute() }
                    Route.LocalSongs -> LocalSongsScreen(vm, controller, { items, i -> playSongs(items, i) }) { popRoute() }
                    Route.ImportPlaylist -> ImportPlaylistScreen(vm, { popRoute() }) { pushRoute(it) }
                    Route.QueuePage -> QueueScreen(vm, controller, tick, onBack = { popRoute() }, onOpen = { pushRoute(it) })
                    is Route.SettingsPage -> SettingsPageScreen(vm, r.page) { popRoute() }
                    is Route.Album -> AlbumScreen(vm, r.id, controller, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                    is Route.LibraryAlbum -> LibraryAlbumScreen(vm, r.id, r.title, controller, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                    is Route.Artist -> ArtistScreen(vm, r.id, controller, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                    is Route.LibraryArtist -> LibraryArtistScreen(vm, r.name, controller, { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                    is Route.OnlineArtist -> OnlineArtistScreen(vm, r, controller, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                    is Route.SourcePlaylist -> SourcePlaylistScreen(vm, r.source, r.id, r.title, controller, onPlayList = { items, i -> playSongs(items, i) }) { pushRoute(it) }
                    is Route.Ranking -> RankingScreen(vm, r.source, r.id, r.title, controller, onPlayList = { items, i -> playSongs(items, i) }, routeThumbnailUrl = r.thumbnailUrl) { pushRoute(it) }
                    is Route.KuwoArtist -> KuwoArtistScreen(vm, r.id, r.name, controller, onPlayList = { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                    is Route.KugouArtist -> KugouArtistScreen(vm, r.name, controller, onPlayList = { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                    is Route.QqArtist -> QqArtistScreen(vm, r.id, r.name, controller, onPlayList = { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                    is Route.QqAlbum -> QqAlbumScreen(vm, r.id, r.title, controller, onPlayList = { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                    is Route.NetEaseArtist -> NetEaseArtistScreen(vm, r.id, r.name, controller, onPlayList = { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                    is Route.NetEaseAlbum -> NetEaseAlbumScreen(vm, r.id, r.title, controller, onPlayList = { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                    is Route.DbPlaylistRoute -> DbPlaylistScreen(vm, r.id, r.name, controller, onPlayList = { items, i -> playSongs(items, i) }, onOpen = { pushRoute(it) })
                }
            }
        }
    }

    // Mini player bar, shared by both shells whenever a queue exists and
    // the full player isn't showing. Compact shell: it sits in Scaffold's
    // bottomBar above the NavigationBar. Wide/rail shell: it sits inside
    // the content pane beside the rail, so the rail runs the full height
    // to the bottom edge and the bar never covers it.
    @Composable
    fun MiniPlayerBar() {
        val tickNow = tick // subscribe to playback ticks (progress / lyric)
        val miniCoverStyle by Prefs.flow(ctx, Settings.PlayCoverStyle, "CIRCLE").collectAsState(initial = "CIRCLE")
        val c = controller
        if (c == null || c.mediaItemCount == 0 || route == Route.Player) return
        val item = c.currentMediaItem
        val pos = if (tick >= 0) c.currentPosition else 0L
        val dur = c.duration.takeIf { it > 0 } ?: 1L
        // Landscape: no side cutout avoidance (small punch-hole on a
        // short edge looks fine under the bar; tested 2026-12-25) —
        // the Surface and content row draw edge to edge, only the
        // gesture-bar bottom inset is owned here when this bar is the
        // lowest element. Portrait: a top punch-hole never reaches
        // this bottom strip either, so sides stay at the 12dp gutter.
        val miniAtBottom = adaptive.useRail || route != null
        val miniBottomPad = if (miniAtBottom) navBottom else 0.dp
        // In rail mode the bar shares the content pane with the rail, so
        // its usable width is the window width minus the ~80dp rail.
        // Landscape phones (660-800dp wide) fall below the 840dp expanded
        // class yet still have room for the rolling lyric: cover 48dp +
        // paddings ~24dp + narrow title 148dp + transport 3x48dp = ~364dp,
        // leaving >=296dp of lyric at a 660dp window. Show the lyric when
        // the bar's own width is at least 660dp (or the window is expanded
        // outright) instead of gating on the tablet class alone.
        val showMiniLyric = adaptive.expanded || adaptive.widthDp >= if (adaptive.useRail) 740f else 660f
        Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable { pushRoute(Route.Player) }
                        .padding(start = 12.dp, top = 8.dp, end = 12.dp, bottom = 8.dp + miniBottomPad),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(48.dp).clip(if (miniCoverStyle == "SQUARE") RoundedCornerShape(8.dp) else CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                        AsyncImage(
                            model = item?.mediaMetadata?.artworkUri?.toString(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    // Fixed song-info reservation: on lyric windows the
                    // title/artist column takes a deliberately narrow fixed
                    // width (148dp on landscape phones, 280dp on expanded)
                    // instead of flexing, so the lyric segment keeps the
                    // widest possible middle. Row measures unweighted children (cover,
                    // this fixed column, transport buttons) first, so
                    // the weighted lyric segment below receives only the
                    // leftover middle blank and can never squeeze the
                    // song info or buttons. Compact keeps weight(1f).
                    Column(Modifier.then(if (showMiniLyric) Modifier.width(if (adaptive.expanded) 280.dp else 148.dp) else Modifier.weight(1f))) {
                        Text(item?.mediaMetadata?.title?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(item?.mediaMetadata?.artist?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    // Middle blank only: weighted to whatever width the
                    // fixed zones left over (always reserved on lyric
                    // windows, so the transport buttons stay pinned to
                    // the right edge whether a lyric is showing or not),
                    // with gutter padding separating it from the song
                    // info and the buttons. The lyric text wraps inside
                    // this width (see MiniPlayerLyric).
                    Box(Modifier.then(if (showMiniLyric) Modifier.weight(1f).padding(horizontal = 12.dp) else Modifier)) {
                        MiniPlayerLyric(
                            vm = vm,
                            controller = c,
                            mediaId = item?.mediaId,
                            title = item?.mediaMetadata?.title?.toString() ?: "",
                            artist = item?.mediaMetadata?.artist?.toString() ?: "",
                            artwork = item?.mediaMetadata?.artworkUri?.toString(),
                            album = item?.mediaMetadata?.albumTitle?.toString(),
                            durationMs = c.duration.takeIf { it > 0 } ?: 0L,
                            position = pos,
                            show = showMiniLyric
                        )
                    }
                    IconButton(onClick = { seekToVisibleIndex(c, -1) }) { Icon(Icons.Filled.SkipPrevious, stringResource(R.string.previous)) }
                    IconButton(onClick = { if (c.isPlaying) c.pause() else c.play() }) {
                        Icon(if (c.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(R.string.play_pause))
                    }
                    IconButton(onClick = { seekToVisibleIndex(c, 1) }) { Icon(Icons.Filled.SkipNext, stringResource(R.string.next)) }
                }
                LinearProgressIndicator(
                    progress = { (pos.toFloat() / dur).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(2.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }
    }

    Box(Modifier.fillMaxSize().padding(all = edgeInset)) {
    Scaffold(
        topBar = {
            when (val r = route) {
                is Route.Album, is Route.LibraryAlbum, is Route.Artist, is Route.LibraryArtist, is Route.OnlineArtist,
                is Route.SourcePlaylist, is Route.Ranking, is Route.KuwoArtist, is Route.KugouArtist, is Route.QqArtist,
                is Route.QqAlbum, is Route.NetEaseArtist, is Route.NetEaseAlbum,
                is Route.DbPlaylistRoute -> {
                    val title = when (r) {
                        is Route.Album -> r.title ?: stringResource(R.string.albums)
                        is Route.LibraryAlbum -> r.title ?: stringResource(R.string.albums)
                        is Route.Artist -> r.name
                        is Route.LibraryArtist -> r.name
                        is Route.OnlineArtist -> r.name
                        is Route.SourcePlaylist -> r.title ?: stringResource(R.string.playlist_details)
                        is Route.Ranking -> r.title ?: stringResource(R.string.chart)
                        is Route.KuwoArtist -> r.name
                        is Route.KugouArtist -> r.name
                        is Route.QqArtist -> r.name
                        is Route.QqAlbum -> r.title ?: stringResource(R.string.albums)
                        is Route.NetEaseArtist -> r.name
                        is Route.NetEaseAlbum -> r.title ?: stringResource(R.string.albums)
                        is Route.DbPlaylistRoute -> r.name
                        else -> ""
                    }
                    // Status-bar height only. Landscape side-edge
                    // punch-holes need no side push on this top bar
                    // (small hole, tested fine); a portrait top
                    // punch-hole is already covered because the
                    // status strip is at least its height on the
                    // tested device. Bottom safe area is owned by
                    // the bottom bar / mini player below.
                    Box(Modifier.padding(top = statusTop)) {
                        OrigTopBar(title) { popRoute() }
                    }
                }
                else -> {}
            }
        },
        bottomBar = {
            // Compact shell: the mini player sits above the NavigationBar.
            // Wide/rail shell with a visible rail (route == null): the mini
            // player moves into the content pane beside the rail (see the
            // content lambda), so this bottomBar stays empty there and the
            // rail reaches the bottom edge uncovered. On wide detail routes
            // (rail hidden) the mini player stays full-width here.
            val tickNow = tick // subscribe bottom bar to playback ticks (mini bar visibility)
            Column {
                if (!(adaptive.useRail && route == null)) {
                    MiniPlayerBar()
                }
                if (route == null && !adaptive.useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        val ind = MaterialTheme.colorScheme.surfaceVariant
                        if (showHomeTab) {
                            NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.Home, null) }, label = { Text(stringResource(R.string.tab_home)) }, colors = NavigationBarItemDefaults.colors(indicatorColor = ind))
                        }
                        NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.MusicNote, null) }, label = { Text(stringResource(R.string.now_playing), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }, colors = NavigationBarItemDefaults.colors(indicatorColor = ind))
                        NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.QueueMusic, null) }, label = { Text(stringResource(R.string.tab_library)) }, colors = NavigationBarItemDefaults.colors(indicatorColor = ind))
                    NavigationBarItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Filled.Person, null) }, label = { Text(stringResource(R.string.tab_profile)) }, colors = NavigationBarItemDefaults.colors(indicatorColor = ind))
                    }
                }
            }
        },
        // Wide windows (tablet / landscape): tab navigation moves to a rail
        // whose side is user-configurable (default LEFT), but the mini player
        // lives beside the rail inside the content pane, not under it, so
        // the full-width bottomBar never covers the rail. The rail only
        // shows on top-level tabs (route == null), mirroring the bottom
        // navigation bar.
        floatingActionButton = {},
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        modifier = Modifier.fillMaxSize()
    ) { padding ->
        val tickNow = tick // subscribe the whole screen to playback ticks (mini bar / row states)
        val showMini = controller?.let { it.mediaItemCount > 0 } == true && route != Route.Player
        // In-pane placement is only for the rail shell's top-level tabs
        // (beside the rail, never under it). Detail routes hide the rail
        // but keep the mini player in Scaffold's bottomBar, so must not
        // also render it here — that produced two mini bars on settings
        // and other detail pages in wide windows.
        val showMiniInPane = showMini && adaptive.useRail && route == null
        // Layered scheme: content/backgrounds draw full-bleed to the
        // side edges (pages keep their own 16-20dp horizontal padding,
        // heroes and the player art reach the edges under the punch-
        // hole instead of being shrunk away from it). The only inset
        // kept here is the TOP system strip, and only where no bar
        // above this pane already owns it — the Scaffold top bar (its
        // height is already in `padding`) and the full player (art
        // bleeds to the top edge, its controls own the bottom). The
        // strip is status-bar height extended by the real cutout
        // rectangles overlapping a top-span target, so a portrait
        // waterdrop pushes first-row controls down without touching
        // the sides, and a landscape side-edge cutout adds nothing.
        // Bottom stays owned by the mini player / NavigationBar /
        // NavigationRail below. The rail does NOT sit under this top
        // pad (it owns a symmetric top/bottom edge pad instead, see
        // the railInsets below):
        // landscape side-edge punch-holes get NO side avoidance
        // (small hole mid-edge, tested 2026-12-25 — the wide rail
        // items clear it visually), unlike the old Start+End shrink.
        val isScaffoldTopBarRoute = route is Route.Album || route is Route.LibraryAlbum ||
            route is Route.Artist || route is Route.LibraryArtist || route is Route.OnlineArtist ||
            route is Route.SourcePlaylist || route is Route.Ranking || route is Route.KuwoArtist ||
            route is Route.KugouArtist || route is Route.QqArtist || route is Route.QqAlbum ||
            route is Route.NetEaseArtist || route is Route.NetEaseAlbum || route is Route.DbPlaylistRoute
        val contentTopPad = when {
            route == Route.Player -> 0.dp
            isScaffoldTopBarRoute -> 0.dp
            else -> statusTop
        }
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (adaptive.useRail) {
                val railOnRight = landscapeNavSide.uppercase() == "RIGHT"
                val railLowH = adaptive.lowHeight
                // Symmetric top/bottom edge pad inside the rail. The
                // content top pad must not also shrink the rail: it
                // stacked the status-bar inset twice on top (outer pad
                // + the rail's own Top inset) while the bottom got one,
                // so the first/last icons sat at different distances
                // from the screen edges. Max of the two system bars
                // keeps the icons clear of both bars and makes the
                // first/last edge distances equal; side punch-holes
                // still get no avoidance (tested fine 2026-12-25).
                val railEdgePadPx = with(LocalDensity.current) { maxOf(statusTop, navBottom).toPx().toInt() }
                val railInsets = WindowInsets(0, railEdgePadPx, 0, railEdgePadPx)
                Row(Modifier.fillMaxSize()) {
                    if (!railOnRight && route == null) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface, windowInsets = railInsets) {
                            val ind = MaterialTheme.colorScheme.surfaceVariant
                            // Landscape rail: divide the free height evenly
                            // around the destinations instead of clustering
                            // them all at the top of the rail.
                            Spacer(Modifier.weight(1f))
                            if (showHomeTab) {
                                NavigationRailItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.Home, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.tab_home), maxLines = 1) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                                Spacer(Modifier.weight(1f))
                            }
                            NavigationRailItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.MusicNote, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.now_playing), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                            Spacer(Modifier.weight(1f))
                            NavigationRailItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.QueueMusic, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.tab_library), maxLines = 1) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                            Spacer(Modifier.weight(1f))
                            NavigationRailItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Filled.Person, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.tab_profile), maxLines = 1) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                            Spacer(Modifier.weight(1f))
                        }
                    }
                    Column(Modifier.weight(1f).fillMaxSize().padding(top = contentTopPad)) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            RailContent()
                        }
                        // Beside the rail, not under it: only the content
                        // pane's width, so the rail runs full-height to the
                        // bottom edge uncovered by the mini player.
                        if (showMiniInPane) MiniPlayerBar()
                    }
                    if (railOnRight && route == null) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface, windowInsets = railInsets) {
                            val ind = MaterialTheme.colorScheme.surfaceVariant
                            // Landscape rail: divide the free height evenly
                            // around the destinations instead of clustering
                            // them all at the top of the rail.
                            Spacer(Modifier.weight(1f))
                            if (showHomeTab) {
                                NavigationRailItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.Home, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.tab_home), maxLines = 1) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                                Spacer(Modifier.weight(1f))
                            }
                            NavigationRailItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.MusicNote, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.now_playing), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                            Spacer(Modifier.weight(1f))
                            NavigationRailItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.QueueMusic, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.tab_library), maxLines = 1) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                            Spacer(Modifier.weight(1f))
                            NavigationRailItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Filled.Person, null) }, label = if (railLowH) ({}) else ({ Text(stringResource(R.string.tab_profile), maxLines = 1) }), colors = NavigationRailItemDefaults.colors(indicatorColor = ind))
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxSize().padding(top = contentTopPad)) {
                    RailContent()
                }
            }
        }
    }
    } // AdaptiveLayoutRoot
    } // edge-inset root

    if (privacyAgreed == false) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(R.string.privacy_title)) },
            text = {
                Column(Modifier.heightIn(max = if (LocalWindowAdaptive.current.lowHeight) 260.dp else 360.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.privacy_welcome), color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.privacy_body1))
                    Spacer(Modifier.height(8.dp))
                    Text("• 存储权限\n用于扫描和管理本地音乐文件")
                    Spacer(Modifier.height(6.dp))
                    Text("• 网络权限\n用于在线音乐播放和歌单同步")
                    Spacer(Modifier.height(6.dp))
                    Text("• 后台服务\n用于后台播放音乐和保持播放状态")
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.privacy_body2), color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.privacy_body3))
                }
            },
            confirmButton = {
                TextButton(onClick = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.PrivacyAgreed, true) } }) { Text(stringResource(R.string.agree_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { (ctx as? Activity)?.finish() }) { Text(stringResource(R.string.disagree)) }
            }
        )
    }
}


// ---------- shared components ----------

fun fmtPlayCountNet(c: Long): String = when {
    c >= 10000 -> {
        val v = c / 10000.0
        val s = if (v % 1.0 == 0.0) v.toLong().toString() else String.format(Locale.US, "%.1f", v)
        "♪ ${s}万"
    }
    c > 0 -> "♪ $c"
    else -> ""
}
