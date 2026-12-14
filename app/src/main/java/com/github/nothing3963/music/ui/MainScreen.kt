package com.github.nothing3963.music.ui

import android.app.Activity
import android.content.ComponentName
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.GridView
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.github.nothing3963.music.network.RECOMMENDATION_CAPABLE_SOURCES
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.playback.MediaItemFactory
import com.github.nothing3963.music.playback.MusicService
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
        album = albumId?.let { AlbumRef(it, albumName) } ?: albumName?.let { AlbumRef(null, it) },
        source = src,
        dbKey = id,
        trackNumber = trackNumber,
        albumArtist = albumArtist,
        releaseYear = releaseYear
    )
}

fun artistTextOf(item: SongItem): String =
    item.artists.joinToString(", ") { it.name }.ifBlank { item.artistText ?: "" }

sealed interface Route {
    data object Player : Route
    data object SearchPage : Route
    data object HistoryPage : Route
    data object ArtistBlacklist : Route
    data object StatsPage : Route
    data object LocalSongs : Route
    data object ImportPlaylist : Route
    data object QueuePage : Route
    data class SettingsPage(val page: String) : Route
    data class Album(val id: String, val title: String?) : Route
    data class Artist(val id: String, val name: String) : Route
    data class YtPlaylist(val id: String, val title: String?) : Route
    data class KuwoPlaylist(val id: String, val title: String?) : Route
    data class KuwoRanking(val id: String, val title: String?) : Route
    data class KuwoArtist(val id: String, val name: String) : Route
    data class KugouArtist(val name: String) : Route
    data class QqArtist(val id: String, val name: String) : Route
    data class QqAlbum(val id: String, val title: String?) : Route
    data class QqPlaylist(val id: String, val title: String?) : Route
    data class NetEaseArtist(val id: String, val name: String) : Route
    data class NetEaseAlbum(val id: String, val title: String?) : Route
    data class NetEasePlaylist(val id: String, val title: String?) : Route
    data class DbPlaylistRoute(val id: String, val name: String) : Route
}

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
    var routeStack by remember { mutableStateOf<List<Route>>(emptyList()) }
    val route = routeStack.lastOrNull()
    fun pushRoute(r: Route) { routeStack = routeStack + r }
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
    // Home tab follows recommendation sources, Categories tab follows rankings:
    // hide the tab when every source has it switched off (or globally disabled).
    val recEnabledRaw by Prefs.flow(ctx, Settings.SourceRecommendationsEnabled, formatSources(RECOMMENDATION_CAPABLE_SOURCES)).collectAsState(initial = formatSources(RECOMMENDATION_CAPABLE_SOURCES))
    val rankingsEnabledRaw by Prefs.flow(ctx, Settings.SourceRankingsEnabled, formatSources(setOf(Source.KUWO))).collectAsState(initial = formatSources(setOf(Source.KUWO)))
    val globalEnabledRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(ALL_SOURCES.toSet())).collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val globalNow = parseSourceSet(globalEnabledRaw, ALL_SOURCES.toSet())
    val showHomeTab = parseSourceSet(recEnabledRaw, RECOMMENDATION_CAPABLE_SOURCES).intersect(globalNow).isNotEmpty()
    val showCategoriesTab = parseSourceSet(rankingsEnabledRaw, setOf(Source.KUWO)).intersect(globalNow).isNotEmpty()
    LaunchedEffect(showHomeTab, showCategoriesTab, tab) {
        if ((tab == 0 && !showHomeTab) || (tab == 3 && !showCategoriesTab)) {
            tab = listOf(1, 2, 4, 0, 3).first { t -> (t != 0 || showHomeTab) && (t != 3 || showCategoriesTab) }
        }
    }

    LaunchedEffect(Unit) {
        try {
            tab = when (Prefs.readAsync(ctx, Settings.DefaultOpenTab, "Home")) {
                "Songs" -> 1
                "Playlists" -> 2
                "Categories" -> 3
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
                is Route.Album, is Route.Artist, is Route.YtPlaylist, is Route.KuwoPlaylist,
                is Route.KuwoRanking, is Route.KuwoArtist, is Route.KugouArtist, is Route.QqArtist,
                is Route.QqAlbum, is Route.QqPlaylist, is Route.NetEaseArtist, is Route.NetEaseAlbum,
                is Route.NetEasePlaylist, is Route.DbPlaylistRoute -> {
                    val title = when (r) {
                        is Route.Album -> r.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
                        is Route.Artist -> r.name
                        is Route.YtPlaylist -> r.title ?: stringResource(com.github.nothing3963.music.R.string.playlists)
                        is Route.KuwoPlaylist -> r.title ?: stringResource(com.github.nothing3963.music.R.string.playlist_details)
                        is Route.KuwoRanking -> r.title ?: stringResource(com.github.nothing3963.music.R.string.chart)
                        is Route.KuwoArtist -> r.name
                        is Route.KugouArtist -> r.name
                        is Route.QqArtist -> r.name
                        is Route.QqAlbum -> r.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
                        is Route.QqPlaylist -> r.title ?: stringResource(com.github.nothing3963.music.R.string.playlists)
                        is Route.NetEaseArtist -> r.name
                        is Route.NetEaseAlbum -> r.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
                        is Route.NetEasePlaylist -> r.title ?: stringResource(com.github.nothing3963.music.R.string.playlists)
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
                        NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Filled.MusicNote, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.songs)) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                        NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Filled.QueueMusic, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.now_playing), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                        if (showCategoriesTab) {
                            NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Filled.GridView, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.tab_categories), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                        }
                        NavigationBarItem(selected = tab == 4, onClick = { tab = 4 }, icon = { Icon(Icons.Filled.Person, null) }, label = { Text(stringResource(com.github.nothing3963.music.R.string.tab_profile)) }, colors = androidx.compose.material3.NavigationBarItemDefaults.colors(indicatorColor = ind))
                    }
                }
            }
        }
    ) { padding ->
        val tickNow = tick // subscribe the whole screen to playback ticks (mini bar / row states)
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (routeStack.contains(Route.SearchPage)) {
                // SearchScreen stays in this fixed slot (same composition
                // position) whether visible or hidden under a detail screen,
                // so its state survives push/pop and back returns to the
                // same search results instead of Home.
                Box(if (route == Route.SearchPage) Modifier.fillMaxSize() else Modifier.size(0.dp)) {
                    SearchScreen(vm, onOpen = { pushRoute(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller, onBack = { popRoute() })
                }
            }
            when (val r = route) {
                Route.Player -> PlayerScreen(vm, controller, tick, onShowQueueTab = { routeStack = emptyList(); tab = 2 }) { pushRoute(it) }
                Route.SearchPage -> { /* rendered in the fixed slot above */ }
                Route.HistoryPage -> HistoryScreen(vm, controller, { items, i -> playSongs(items, i) }) { popRoute() }
                Route.ArtistBlacklist -> ArtistBlacklistScreen(vm) { popRoute() }
                Route.StatsPage -> StatsScreen(vm, controller, { popRoute() }, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                Route.LocalSongs -> LocalSongsScreen(vm, controller, { items, i -> playSongs(items, i) }) { popRoute() }
                Route.ImportPlaylist -> ImportPlaylistScreen(vm, { popRoute() }) { pushRoute(it) }
                Route.QueuePage -> QueueScreen(vm, controller, tick) { popRoute() }
                is Route.SettingsPage -> SettingsPageScreen(vm, r.page) { popRoute() }
                is Route.Album -> AlbumScreen(vm, r.id, controller, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                is Route.Artist -> ArtistScreen(vm, r.id, controller, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                is Route.YtPlaylist -> YtPlaylistScreen(vm, r.id, controller, { items, i -> playSongs(items, i) }) { pushRoute(it) }
                is Route.KuwoPlaylist -> KuwoPlaylistScreen(vm, r.id, r.title, controller) { items, i -> playSongs(items, i) }
                is Route.KuwoRanking -> KuwoRankingScreen(vm, r.id, r.title, controller) { items, i -> playSongs(items, i) }
                is Route.KuwoArtist -> KuwoArtistScreen(vm, r.id, r.name, controller) { items, i -> playSongs(items, i) }
                is Route.KugouArtist -> KugouArtistScreen(vm, r.name, controller) { items, i -> playSongs(items, i) }
                is Route.QqArtist -> QqArtistScreen(vm, r.id, r.name, controller) { items, i -> playSongs(items, i) }
                is Route.QqAlbum -> QqAlbumScreen(vm, r.id, r.title, controller) { items, i -> playSongs(items, i) }
                is Route.QqPlaylist -> QqPlaylistScreen(vm, r.id, r.title, controller) { items, i -> playSongs(items, i) }
                is Route.NetEaseArtist -> NetEaseArtistScreen(vm, r.id, r.name, controller) { items, i -> playSongs(items, i) }
                is Route.NetEaseAlbum -> NetEaseAlbumScreen(vm, r.id, r.title, controller) { items, i -> playSongs(items, i) }
                is Route.NetEasePlaylist -> NetEasePlaylistScreen(vm, r.id, r.title, controller) { items, i -> playSongs(items, i) }
                is Route.DbPlaylistRoute -> DbPlaylistScreen(vm, r.id, r.name, controller) { items, i -> playSongs(items, i) }
                null -> when (tab) {
                    0 -> HomeScreen(vm, onOpen = { pushRoute(it) }, onPlay = { playOne(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller)
                    1 -> SongsScreen(vm, onOpen = { pushRoute(it) }, onPlayList = { items, i -> playSongs(items, i) }, controller = controller, tabSeed = songsTabSeed, tabTarget = songsTabTarget)
                    2 -> QueueScreen(vm, controller, tick) { tab = 0 }
                    3 -> CategoriesScreen(vm, onOpen = { pushRoute(it) })
                    else -> ProfileScreen(vm, onOpen = { pushRoute(it) }, onSelectTab = { tab = it }, onOpenSongsTab = { target -> songsTabTarget = target; songsTabSeed++; tab = 1 })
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
