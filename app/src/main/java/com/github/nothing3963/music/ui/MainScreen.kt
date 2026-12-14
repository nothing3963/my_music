package com.github.nothing3963.music.ui

import android.app.Activity
import android.content.ComponentName
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import coil3.compose.AsyncImage
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.network.DEFAULT_CATEGORIES_ENABLED_SOURCES
import com.github.nothing3963.music.network.DEFAULT_RANKINGS_ENABLED_SOURCES
import com.github.nothing3963.music.network.RECOMMENDATION_CAPABLE_SOURCES
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.playback.MediaItemFactory
import com.github.nothing3963.music.playback.MusicService
import com.github.nothing3963.music.playback.StreamPrefetcher
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import com.github.nothing3963.music.db.entities.Song as DbSong

fun fmtDuration(sec: Long): String {
    if (sec <= 0) return ""
    val m = sec / 60; val s = sec % 60
    return if (m >= 60) "%d:%02d:%02d".format(m / 60, m % 60, s) else "%d:%02d".format(m, s)
}

fun DbSong.toItem(): SongItem {
    // Local file first: a merged row with a LOCAL sourceId plays the on-device file.
    val picked = com.github.nothing3963.music.db.pickSourceArtistId(sourceIds, listOf(Source.LOCAL) + DEFAULT_CANDIDATE_ORDER)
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

    Scaffold(
        topBar = {
            when (val r = route) {
                is Route.Album, is Route.LibraryAlbum, is Route.Artist, is Route.LibraryArtist, is Route.OnlineArtist,
                is Route.SourcePlaylist, is Route.Ranking, is Route.KuwoArtist, is Route.KugouArtist, is Route.QqArtist,
                is Route.QqAlbum, is Route.NetEaseArtist, is Route.NetEaseAlbum,
                is Route.DbPlaylistRoute -> {
                    val title = when (r) {
                        is Route.Album -> r.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
                        is Route.LibraryAlbum -> r.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
                        is Route.Artist -> r.name
                        is Route.LibraryArtist -> r.name
                        is Route.OnlineArtist -> r.name
                        is Route.SourcePlaylist -> r.title ?: stringResource(com.github.nothing3963.music.R.string.playlist_details)
                        is Route.Ranking -> r.title ?: stringResource(com.github.nothing3963.music.R.string.chart)
                        is Route.KuwoArtist -> r.name
                        is Route.KugouArtist -> r.name
                        is Route.QqArtist -> r.name
                        is Route.QqAlbum -> r.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
                        is Route.NetEaseArtist -> r.name
                        is Route.NetEaseAlbum -> r.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
                        is Route.DbPlaylistRoute -> r.name
                        else -> ""
                    }
                    OrigTopBar(title) { popRoute() }
                }
                else -> {}
            }
        },
        bottomBar = {
            val tickNow = tick // subscribe bottom bar to playback ticks (mini bar visibility)
            Column {
                val miniCoverStyle by Prefs.flow(ctx, Settings.PlayCoverStyle, "CIRCLE").collectAsState(initial = "CIRCLE")
                val c = controller
                if (c != null && c.mediaItemCount > 0 && route != Route.Player) {
                    val item = c.currentMediaItem
                    val pos = if (tick >= 0) c.currentPosition else 0L
                    val dur = c.duration.takeIf { it > 0 } ?: 1L
                    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
                        Column {
                            Row(
                                Modifier.fillMaxWidth().clickable { pushRoute(Route.Player) }.padding(horizontal = 12.dp, vertical = 8.dp),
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
                                Column(Modifier.weight(1f)) {
                                    Text(item?.mediaMetadata?.title?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(item?.mediaMetadata?.artist?.toString() ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton(onClick = { c.seekToPreviousMediaItem() }) { Icon(Icons.Filled.SkipPrevious, stringResource(com.github.nothing3963.music.R.string.previous)) }
                                IconButton(onClick = { if (c.isPlaying) c.pause() else c.play() }) {
                                    Icon(if (c.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(com.github.nothing3963.music.R.string.play_pause))
                                }
                                IconButton(onClick = { c.seekToNextMediaItem() }) { Icon(Icons.Filled.SkipNext, stringResource(com.github.nothing3963.music.R.string.next)) }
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
                if (route == null) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        val ind = MaterialTheme.colorScheme.surfaceVariant
                        if (showHomeTab) {
                            NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Filled.Home, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.tab_home)) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                        }
                        NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.MusicNote, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.now_playing), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                        NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.QueueMusic, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.tab_library)) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                        NavigationBarItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Filled.Person, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.tab_profile)) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                    }
                }
            }
        }
    ) { padding ->
        val tickNow = tick // subscribe the whole screen to playback ticks (mini bar / row states)
        Box(Modifier.fillMaxSize().padding(padding)) {
            LaunchedEffect(tab, route) {
                if (route == null && tab !in cachedTabs) cachedTabs.add(tab)
            }
            // Base tabs: visited tabs remain composed so returning from a
            // detail restores the exact previous view (scroll, filters,
            // sub-tab and selected song) without reloading.
            cachedTabs.forEach { t ->
                val active = route == null && t == tab
                // Hidden pages stay in the same composition slot at full size,
                // painted transparent and below the active page, so remember
                // state AND LazyColumn scroll offsets survive navigation.
                Box(
                    Modifier.fillMaxSize()
                        .zIndex(if (active) 1f else 0f)
                        .then(if (active) Modifier else Modifier.graphicsLayer(alpha = 0f))
                ) {
                    when (t) {
                        0 -> HomeScreen(vm, onOpen = { pushRoute(it) }, onPlay = { playOne(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller, pageMemory = pageMemory)
                        1 -> SongsScreen(vm, onOpen = { pushRoute(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller, tabSeed = songsTabSeed, tabTarget = songsTabTarget, songSelectionMemory = songSelectionMemory)
                        2 -> QueueScreen(vm, controller, tick, onBack = { tab = 0 }, onOpen = { pushRoute(it) })
                        else -> ProfileScreen(vm, onOpen = { pushRoute(it) }, onSelectTab = { tab = it }, onOpenSongsTab = { target -> songsTabTarget = target; songsTabSeed++; tab = 1 }, active = active)
                    }
                }
            }
            // Absorb pointer events that fall through gaps in the active page
            // so the transparent cached pages underneath never receive clicks.
            Box(
                Modifier.fillMaxSize().zIndex(0.5f).clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
            )
            // Detail routes: every pushed route stays composed, so its loaded
            // data and scroll offset survive back navigation and re-opening
            // the same detail never re-fetches from the network.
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
    }

    if (privacyAgreed == false) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(com.github.nothing3963.music.R.string.privacy_title)) },
            text = {
                Column {
                    Text(stringResource(com.github.nothing3963.music.R.string.privacy_welcome), color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.privacy_body1))
                    Spacer(Modifier.height(8.dp))
                    Text("• 存储权限\n用于扫描和管理本地音乐文件")
                    Spacer(Modifier.height(6.dp))
                    Text("• 网络权限\n用于在线音乐播放和歌单同步")
                    Spacer(Modifier.height(6.dp))
                    Text("• 后台服务\n用于后台播放音乐和保持播放状态")
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.privacy_body2), color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.privacy_body3))
                }
            },
            confirmButton = {
                TextButton(onClick = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.PrivacyAgreed, true) } }) { Text(stringResource(com.github.nothing3963.music.R.string.agree_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { (ctx as? Activity)?.finish() }) { Text(stringResource(com.github.nothing3963.music.R.string.disagree)) }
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
