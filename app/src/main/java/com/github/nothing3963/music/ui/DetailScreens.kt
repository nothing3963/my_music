package com.github.nothing3963.music.ui

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.db.SongArtistRow
import com.github.nothing3963.music.db.entities.Album
import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.ArtistRef
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.addToPlaylist
import com.github.nothing3963.music.vm.albumDetail
import com.github.nothing3963.music.vm.artistDetail
import com.github.nothing3963.music.vm.artistSongsPage
import com.github.nothing3963.music.vm.playlistDetail
import com.github.nothing3963.music.vm.rankingSongs
import com.github.nothing3963.music.vm.reorderPlaylist
import com.github.nothing3963.music.vm.removeSongFromPlaylist
import com.github.nothing3963.music.vm.renamePlaylist
import com.github.nothing3963.music.vm.saveSongs
import com.github.nothing3963.music.vm.withArtistNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OrigDetailScreen(
    vm: AppViewModel, controller: MediaController?,
    headerImage: String?, title: String, subtitle1: String?, subtitle2: String?,
    songs: List<SongItem>, loading: Boolean, failed: Boolean,
    errorLine1: String, errorLine2: String?,
    onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit, saveTitle: String,
    origin: Pair<Source, String>? = null,
    hideSaveAsLocal: Boolean = false,
    syncPlaylistId: String? = null,
    detachPlaylistId: String? = null,
    coverUrl: String? = null,
    overflowExtra: (() -> Unit)? = null,
    overflowExtraLabelRes: Int = R.string.add_artist_blacklist,
    onEditTitle: (() -> Unit)? = null,
    onRemoveSongFromPlaylist: ((SongItem) -> Unit)? = null,
    filterable: Boolean = false,
    /** Library playlist: enable "set all default source" bulk action. */
    playlistDefaultSourceId: String? = null,
    /** When the list is paginated, fetch all pages before batch actions. */
    onExpandAll: (suspend () -> List<SongItem>)? = null,
    /** Manual "fetch all pages" action, shown left of the filter button on paged screens. */
    onFetchAll: (() -> Unit)? = null,
    fetchingAll: Boolean = false,
    /** Show a progress/end-of-list row at the bottom while paginating. */
    loadMore: Boolean = false,
    loadingMore: Boolean = false,
    onLoadMore: (() -> Unit)? = null,
    /** Bumped after every page request, even when a page adds no new songs, to continue auto-loading. */
    loadMoreEpoch: Int = 0,
    /** Opened from a library list / local playlist / queue: album links stay inside the library. */
    libraryContext: Boolean = false,
    /** Library playlist: drag-handle reorder callback with the full new order. Null disables dragging. */
    onReorderSongs: ((List<SongItem>) -> Unit)? = null
) {
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var infoSongItem by remember { mutableStateOf<SongItem?>(null) }
    var filtering by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val query = filter.trim()
    // Drag-reorder (library playlists only): local preview copy while
    // dragging; persisted once on drag end. Disabled while filtering --
    // a filtered subset dragged back would corrupt the full order.
    var dragOrder by remember { mutableStateOf<List<SongItem>?>(null) }
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val dragEnabled = onReorderSongs != null && query.isBlank()
    val currentDragOrder by rememberUpdatedState(dragOrder)
    val density = LocalDensity.current
    val dragItemHeightPx = with(density) { 68.dp.toPx() }
    val visibleSongs = if (query.isBlank()) (dragOrder ?: songs) else songs.filter { songMatches(it, query) }
    val listState = rememberLazyListState()
    val wideColumns = LocalWindowAdaptive.current.songListColumns
    val adaptive = LocalWindowAdaptive.current
    // Materialize the cover at roughly the on-screen size (cap ~640px).
    // Row: the parallel Column and LazyColumn. The column stacks: cover,
    // title row, subtitle texts, action row, filter field. In the
    // low-height branch the cover block uses an aspectRatio modifier:
    // see the modifier order note below.
    val shortLandscape = adaptive.lowHeight
    val coverSize = if (shortLandscape) 104.dp else 208.dp
    // Start fetching the next page once the visible area passes the midpoint of the loaded list
    // (instead of waiting until the bottom row scrolls into view).
    val reachedHalf by remember(loadMore) {
        derivedStateOf {
            if (!loadMore) return@derivedStateOf false
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: return@derivedStateOf false
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount / 2
        }
    }
    LaunchedEffect(reachedHalf, loadMoreEpoch, filtering, loading, failed) {
        if (reachedHalf && !filtering && !loading && !failed && visibleSongs.isNotEmpty()) onLoadMore?.invoke()
    }
    // Wide windows (tablet / landscape): cover + title + meta and the batch
    // actions stay pinned in a left info column while songs scroll in a
    // single list column on the right, so the header never scrolls away and
    // rows stay wide enough to read. Narrow windows keep the original
    // single-column LazyColumn so pagination and scroll anchoring are unchanged.
    if (wideColumns > 1) {
        Row(Modifier.fillMaxSize()) {
            // Left info column: a scrolling header (cover + title + meta) on
            // top and the batch action row pinned at the foot, so "play all"
            // stays visible even in a short landscape window; the song list
            // scrolls independently on the right.
            Column(
                Modifier
                    .widthIn(max = 320.dp)
                    .fillMaxHeight()
            ) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 16.dp)
                ) {
                    var headerFailed by remember(headerImage) { mutableStateOf(false) }
                    Box(
                        Modifier.size(coverSize).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        if (headerImage.isNullOrBlank() || headerFailed) {
                            Icon(Icons.Filled.MusicNote, null, Modifier.size(if (shortLandscape) 48.dp else 72.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            AsyncImage(
                                model = headerImage, contentDescription = null,
                                onError = { headerFailed = true },
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                    Spacer(Modifier.height(if (shortLandscape) 12.dp else 16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontSize = if (shortLandscape) 20.sp else 24.sp, fontWeight = FontWeight.Bold, maxLines = if (shortLandscape) 2 else 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (onEditTitle != null) {
                            IconButton(onClick = onEditTitle) { Icon(Icons.Filled.Edit, stringResource(R.string.rename_playlist)) }
                        }
                    }
                    subtitle1?.let { Spacer(Modifier.height(10.dp)); Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    subtitle2?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    Spacer(Modifier.height(16.dp))
                }
                if (songs.isNotEmpty() || overflowExtra != null) {
                    Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                        ListActionRow(
                            songs, saveTitle, vm, controller,
                            overflowExtra = overflowExtra,
                            overflowExtraLabelRes = overflowExtraLabelRes,
                            origin = origin,
                            hideSaveAsLocal = hideSaveAsLocal,
                            syncPlaylistId = syncPlaylistId,
                            detachPlaylistId = detachPlaylistId,
                            playlistDefaultSourceId = playlistDefaultSourceId,
                            coverUrl = coverUrl,
                            filterActive = filtering,
                            onToggleFilter = if (filterable && songs.isNotEmpty()) {
                                {
                                    filtering = !filtering
                                    if (!filtering) filter = ""
                                }
                            } else null,
                            onExpandAll = onExpandAll,
                            onFetchAll = onFetchAll,
                            fetchingAll = fetchingAll,
                            onLoadMore = if (loadMore && onLoadMore != null) onLoadMore else null,
                            loadingMore = loadingMore,
                            onPlayAll = { full -> if (full.isNotEmpty()) onPlayList(full, 0) }
                        )
                        if (filterable && filtering) {
                            Spacer(Modifier.height(12.dp))
                            FilterTextField(value = filter, onValueChange = { filter = it })
                        }
                    }
                }
            }
            // Right song list: one readable column, own scroll state, same
            // midpoint pagination trigger as the narrow layout.
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxSize()) {
                if (failed) {
                    item {
                        Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(errorLine1, style = MaterialTheme.typography.bodyLarge)
                            errorLine2?.let { Spacer(Modifier.height(12.dp)); Text(it, style = MaterialTheme.typography.bodyLarge) }
                        }
                    }
                } else if (loading) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                } else if (songs.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_songs_yet)) }
                    }
                } else if (visibleSongs.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_results)) }
                    }
                } else {
                    itemsIndexed(visibleSongs, key = { _, it -> if (dragEnabled) com.github.nothing3963.music.db.dbKeyOf(it) else it.mediaId() }) { i, item ->
                        Box(
                            Modifier.fillMaxWidth().then(
                                if (dragIndex == i) Modifier.offset { IntOffset(0, dragOffsetY.toInt()) }.zIndex(1f)
                                else Modifier
                            ).then(if (dragIndex == i) Modifier.alpha(0.7f) else Modifier)
                        ) {
                            OrigSongRow(
                                item, vm, controller, SongRowVariant.Play, SUB_ARTIST_ALBUM,
                                onClick = {
                                    val mid = item.mediaId()
                                    if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                                },
                                onOpen = onOpen,
                                selected = selectedKey == item.mediaId(),
                                onRemoveFromPlaylist = onRemoveSongFromPlaylist?.let { cb -> { cb(item) } },
                                libraryContext = libraryContext,
                                // 68dp rows keep the drag step math exact (same as queue).
                                compact = false,
                                showDragHandle = dragEnabled,
                                dragHandleModifier = if (!dragEnabled) Modifier else Modifier.pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragStart = {
                                            val src = dragOrder ?: songs
                                            dragOrder = src.toMutableList()
                                            dragIndex = i
                                            dragOffsetY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            val cur = dragIndex
                                            val list = currentDragOrder
                                            if (cur != null && list != null) {
                                                dragOffsetY += dragAmount.y
                                                val target = (cur + (dragOffsetY / dragItemHeightPx).let { kotlin.math.round(it).toInt() })
                                                    .coerceIn(0, list.lastIndex)
                                                if (target != cur) {
                                                    val newList = list.toMutableList()
                                                    val moved = newList.removeAt(cur)
                                                    newList.add(target, moved)
                                                    dragOrder = newList
                                                    dragIndex = target
                                                    dragOffsetY -= (target - cur) * dragItemHeightPx
                                                }
                                            }
                                            change.consume()
                                        },
                                        onDragEnd = {
                                            onReorderSongs?.invoke(currentDragOrder ?: songs)
                                            dragOrder = null; dragIndex = null; dragOffsetY = 0f
                                        },
                                        onDragCancel = { dragOrder = null; dragIndex = null; dragOffsetY = 0f }
                                    )
                                }
                            )
                        }
                    }
                }
                // Bottom shows only the loading spinner; manual load-more is the icon in the action row.
                if (loadMore && loadingMore && !failed && !loading && visibleSongs.isNotEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
        val wideInfoTarget = infoSongItem
        if (wideInfoTarget != null) {
            SongInfoDialog(vm, wideInfoTarget, { infoSongItem = null }, onOpen, libraryContext = libraryContext)
        }
        return
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(16.dp)) {
                var headerFailed by remember(headerImage) { mutableStateOf(false) }
                Box(
                    Modifier.size(128.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (headerImage.isNullOrBlank() || headerFailed) {
                        Icon(Icons.Filled.MusicNote, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        AsyncImage(
                            model = headerImage, contentDescription = null,
                            onError = { headerFailed = true },
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (onEditTitle != null) {
                            IconButton(onClick = onEditTitle) { Icon(Icons.Filled.Edit, stringResource(R.string.rename_playlist)) }
                        }
                    }
                    subtitle1?.let { Spacer(Modifier.height(10.dp)); Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    subtitle2?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        if (songs.isNotEmpty() || overflowExtra != null) {
            item {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                    ListActionRow(
                        songs, saveTitle, vm, controller,
                        overflowExtra = overflowExtra,
                        overflowExtraLabelRes = overflowExtraLabelRes,
                        origin = origin,
                        hideSaveAsLocal = hideSaveAsLocal,
                        syncPlaylistId = syncPlaylistId,
                        detachPlaylistId = detachPlaylistId,
                        playlistDefaultSourceId = playlistDefaultSourceId,
                        coverUrl = coverUrl,
                        filterActive = filtering,
                        onToggleFilter = if (filterable && songs.isNotEmpty()) {
                            {
                                filtering = !filtering
                                if (!filtering) filter = ""
                            }
                        } else null,
                        onExpandAll = onExpandAll,
                        onFetchAll = onFetchAll,
                        fetchingAll = fetchingAll,
                        onLoadMore = if (loadMore && onLoadMore != null) onLoadMore else null,
                        loadingMore = loadingMore,
                        onPlayAll = { full -> if (full.isNotEmpty()) onPlayList(full, 0) }
                    )
                }
            }
        }
        if (filterable && filtering) {
            item { FilterTextField(value = filter, onValueChange = { filter = it }) }
        }
        item {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
        if (failed) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(errorLine1, style = MaterialTheme.typography.bodyLarge)
                    errorLine2?.let { Spacer(Modifier.height(12.dp)); Text(it, style = MaterialTheme.typography.bodyLarge) }
                }
            }
        } else if (loading) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        } else if (songs.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_songs_yet)) }
            }
        } else if (visibleSongs.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_results)) }
            }
        } else {
            itemsIndexed(visibleSongs, key = { _, it -> if (dragEnabled) com.github.nothing3963.music.db.dbKeyOf(it) else it.mediaId() }) { i, item ->
                Box(
                    Modifier.fillMaxWidth().then(
                        if (dragIndex == i) Modifier.offset { IntOffset(0, dragOffsetY.toInt()) }.zIndex(1f)
                        else Modifier
                    ).then(if (dragIndex == i) Modifier.alpha(0.7f) else Modifier)
                ) {
                    OrigSongRow(
                        item, vm, controller, SongRowVariant.Play, SUB_ARTIST_ALBUM,
                        onClick = {
                            val mid = item.mediaId()
                            if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                        },
                        onOpen = onOpen,
                        selected = selectedKey == item.mediaId(),
                        onRemoveFromPlaylist = onRemoveSongFromPlaylist?.let { cb -> { cb(item) } },
                        libraryContext = libraryContext,
                        // 68dp rows keep the drag step math exact (same as queue).
                        compact = false,
                        showDragHandle = dragEnabled,
                        dragHandleModifier = if (!dragEnabled) Modifier else Modifier.pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = {
                                    val src = dragOrder ?: songs
                                    dragOrder = src.toMutableList()
                                    dragIndex = i
                                    dragOffsetY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    val cur = dragIndex
                                    val list = currentDragOrder
                                    if (cur != null && list != null) {
                                        dragOffsetY += dragAmount.y
                                        val target = (cur + (dragOffsetY / dragItemHeightPx).let { kotlin.math.round(it).toInt() })
                                            .coerceIn(0, list.lastIndex)
                                        if (target != cur) {
                                            val newList = list.toMutableList()
                                            val moved = newList.removeAt(cur)
                                            newList.add(target, moved)
                                            dragOrder = newList
                                            dragIndex = target
                                            dragOffsetY -= (target - cur) * dragItemHeightPx
                                        }
                                    }
                                    change.consume()
                                },
                                onDragEnd = {
                                    onReorderSongs?.invoke(currentDragOrder ?: songs)
                                    dragOrder = null; dragIndex = null; dragOffsetY = 0f
                                },
                                onDragCancel = { dragOrder = null; dragIndex = null; dragOffsetY = 0f }
                            )
                        }
                    )
                }
            }
        }
        // Bottom shows only the loading spinner; manual load-more is the icon in the action row.
        if (loadMore && loadingMore && !failed && !loading && visibleSongs.isNotEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    val infoTarget = infoSongItem
    if (infoTarget != null) {
        SongInfoDialog(vm, infoTarget, { infoSongItem = null }, onOpen, libraryContext = libraryContext)
    }
}

@Composable
fun AlbumScreen(vm: AppViewModel, albumId: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    var failed by remember(albumId) { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val state by produceState<Pair<AlbumInfo?, List<SongItem>>?>(null, albumId) {
        value = try {
            vm.albumDetail(Source.YOUTUBE, albumId, "")
        } catch (e: Exception) { failed = true; null }
    }
    LaunchedEffect(state?.second) {
        state?.second?.takeIf { it.isNotEmpty() }?.let { vm.saveSongs(it) }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: stringResource(R.string.albums),
        subtitle1 = null,
        subtitle2 = state?.let { stringResource(R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(R.string.fail_album), errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = state?.first?.title ?: stringResource(R.string.albums),
        overflowExtra = { showDetails = true },
        overflowExtraLabelRes = R.string.album_details
    )
    if (showDetails) AlbumDetailsDialog(info = state?.first, onDismiss = { showDetails = false })
}

@Composable
fun ArtistScreen(vm: AppViewModel, artistId: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    val info by produceState<ArtistInfo?>(null, artistId) {
        value = try { vm.artistDetail(Source.YOUTUBE, artistId, "").first } catch (e: Exception) { null }
    }
    PagedArtistSongsScreen(
        vm, Source.YOUTUBE, artistId, info?.name ?: "", controller,
        onPlayList = onPlayList, initialInfo = info, onOpen = onOpen
    )
}

@Composable
fun OnlineArtistScreen(vm: AppViewModel, route: Route.OnlineArtist, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    // Show the artist row the user clicked immediately, before online data arrives.
    val initial = ArtistInfo(
        id = route.id,
        name = route.name,
        thumbnailUrl = route.thumbnailUrl,
        songCount = route.songCount,
        songCountText = route.songCount?.let { "${it}首歌曲" }
    )
    PagedArtistSongsScreen(
        vm, route.source, route.id, route.name, controller,
        headerImage = route.thumbnailUrl,
        initialInfo = initial,
        onPlayList = onPlayList, onOpen = onOpen,
        nameHint = route.name, totalOverride = route.songCount
    )
}

/** Capability-driven playlist detail: [source] declares PLAYLISTS and resolves
 *  the id through SongSource.playlistDetail. YT historically had a dedicated
 *  screen/route; it now uses this generic screen so every source follows the
 *  same navigation path. [onOpen] forwards follow-up navigation from the
 *  detail rows (e.g. artist/album taps) when the caller supplies it. */
@Composable
fun SourcePlaylistScreen(vm: AppViewModel, source: Source, playlistId: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    var failed by remember(source, playlistId) { mutableStateOf(false) }
    val state by produceState<Pair<PlaylistInfo?, List<SongItem>>?>(null, source, playlistId) {
        value = try {
            val r = vm.playlistDetail(source, playlistId, routeTitle ?: "")
            if (r.second.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; null }
    }
    val title = state?.first?.title ?: routeTitle ?: stringResource(R.string.playlist_details)
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = title,
        subtitle1 = state?.let { stringResource(R.string.playlist_contains_fmt, it.second.size) },
        subtitle2 = state?.let { stringResource(R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(R.string.fail_playlist), errorLine2 = stringResource(R.string.playlist_id_fmt, playlistId),
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = title,
        origin = source to playlistId,
        coverUrl = state?.first?.thumbnailUrl,
        filterable = true
    )
}

/** Capability-driven chart detail: [source] declares RANKINGS and resolves
 *  the id through SongSource.rankingSongs. */
@Composable
fun RankingScreen(vm: AppViewModel, source: Source, rankingId: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, routeThumbnailUrl: String? = null, onOpen: (Route) -> Unit = {}) {
    var failed by remember(source, rankingId) { mutableStateOf(false) }
    val songs by produceState<List<SongItem>>(emptyList(), source, rankingId) {
        value = try {
            val r = vm.rankingSongs(source, rankingId)
            if (r.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; emptyList() }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = routeThumbnailUrl ?: songs.firstOrNull()?.thumbnailUrl,
        title = routeTitle ?: stringResource(R.string.chart),
        subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(R.string.song_count_fmt, songs.size) else null,
        songs = songs,
        loading = songs.isEmpty() && !failed, failed = failed,
        errorLine1 = stringResource(R.string.fail_ranking), errorLine2 = stringResource(R.string.ranking_id_fmt, rankingId),
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = routeTitle ?: stringResource(R.string.chart),
        coverUrl = routeThumbnailUrl,
        filterable = true
    )
}

/**
 * Shared paged artist-songs screen for all non-YouTube sources.
 * Loads page 0, auto-loads more when the user reaches the bottom, and expands
 * every page before batch actions. Displays the source's total song count.
 */
@Composable
fun PagedArtistSongsScreen(
    vm: AppViewModel,
    source: Source,
    artistId: String?,
    artistName: String,
    controller: MediaController?,
    headerImage: String? = null,
    onPlayList: (List<SongItem>, Int) -> Unit,
    initialInfo: ArtistInfo? = null,
    onOpen: (Route) -> Unit = {},
    nameHint: String? = null,
    allSongs: List<SongItem> = emptyList(),
    totalOverride: Int? = null
) {
    var songs by remember(artistId, artistName) { mutableStateOf<List<SongItem>>(emptyList()) }
    var total by remember(artistId, artistName) { mutableStateOf<Int?>(null) }
    var continuation by remember(artistId, artistName) { mutableStateOf<String?>(null) }
    var nextPage by remember(artistId, artistName) { mutableStateOf(1) }
    var failed by remember(artistId, artistName) { mutableStateOf(false) }
    var loadingMore by remember(artistId, artistName) { mutableStateOf(false) }
    var fetchingAll by remember(artistId, artistName) { mutableStateOf(false) }
    var loadEpoch by remember(artistId, artistName) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    /**
     * Load every remaining page into the visible list and return the full list.
     * Pages already loaded are never requested again: paging resumes at [nextPage] with the
     * saved [continuation]; once the source is exhausted the continuation is null and later
     * scrolls/actions just reuse [songs]. Shared by the "fetch all" button and by the batch
     * actions (play all, add to queue, download, save as playlist, refresh).
     */
    suspend fun fetchAllIntoList(): List<SongItem> {
        if (allSongs.isNotEmpty()) return allSongs
        while (true) {
            if (fetchingAll || loadingMore) {
                delay(50)
                continue
            }
            val firstCont = continuation ?: return songs
            fetchingAll = true
            var cont: String? = firstCont
            var page = nextPage
            var acc = songs
            var knownTotal = (total ?: totalOverride)?.takeIf { it > 0 }
            try {
                while (page < 300 && cont != null) {
                    val p = vm.artistSongsPage(source, artistId, artistName, page, cont, nameHint)
                    acc = (acc + p.songs).distinctBy { it.mediaId() }
                    if (p.total != null) knownTotal = p.total
                    cont = p.continuation
                    page++
                    val merged = acc
                    val newTotal = p.total
                    withContext(Dispatchers.Main) {
                        songs = merged
                        total = newTotal ?: total
                        continuation = cont
                        nextPage = page
                        loadEpoch++
                    }
                    if (cont == null) break
                    val limit = knownTotal ?: 0
                    if (limit > 0 && merged.size >= limit) {
                        // Reached the source's total: stop paging even if the server still
                        // returns a continuation, otherwise scrolling would keep requesting.
                        withContext(Dispatchers.Main) { continuation = null }
                        break
                    }
                }
                return acc
            } catch (e: Exception) {
                Log.w("PagedArtistSongs", "fetch all artist songs failed source=$source", e)
                return songs
            } finally {
                withContext(Dispatchers.Main) { fetchingAll = false }
            }
        }
    }

    // Initial load (page 0) resets state for the artist.
    LaunchedEffect(artistId, artistName, source) {
        failed = false
        loadingMore = false
        loadEpoch = 0
        total = null
        songs = emptyList()
        nextPage = 1
        try {
            val p = vm.artistSongsPage(source, artistId, artistName, 0, null, nameHint)
            songs = p.songs
            total = p.total
            continuation = p.continuation
            loadEpoch++
            if (p.songs.isEmpty()) failed = true
        } catch (e: Exception) {
            failed = true
        }
    }

    fun loadNextPage() {
        val cont = continuation ?: return
        if (loadingMore || fetchingAll) return
        loadingMore = true
        scope.launch(Dispatchers.IO) {
            try {
                val page = nextPage
                val p = vm.artistSongsPage(source, artistId, artistName, page, cont, nameHint)
                withContext(Dispatchers.Main) {
                    songs = (songs + p.songs).distinctBy { it.mediaId() }
                    total = p.total ?: total
                    continuation = p.continuation
                    nextPage = page + 1
                    loadingMore = false
                    loadEpoch++
                }
            } catch (e: Exception) {
                Log.w("PagedArtistSongs", "load more artist songs failed source=$source", e)
                withContext(Dispatchers.Main) { loadingMore = false }
            }
        }
    }

    /** Click handler for the "fetch all" icon; shares [fetchAllIntoList]'s paging state. */
    fun fetchAllRemaining() {
        if (fetchingAll) return
        scope.launch(Dispatchers.IO) { fetchAllIntoList() }
    }

    OrigDetailScreen(
        vm, controller,
        headerImage = headerImage ?: initialInfo?.thumbnailUrl ?: songs.firstOrNull()?.thumbnailUrl,
        title = initialInfo?.name ?: artistName,
        subtitle1 = null,
        subtitle2 = run {
            val knownTotal = (total ?: totalOverride)?.takeIf { it > 0 }
            when {
                knownTotal != null -> stringResource(R.string.song_count_progress_fmt, songs.size, knownTotal)
                songs.isNotEmpty() -> stringResource(R.string.song_count_fmt, songs.size)
                else -> null
            }
        },
        songs = songs,
        loading = songs.isEmpty() && !failed,
        failed = failed,
        errorLine1 = stringResource(R.string.fail_artist_songs),
        errorLine2 = null,
        onPlayList = onPlayList,
        onOpen = onOpen,
        saveTitle = initialInfo?.name ?: artistName,
        overflowExtra = { blacklistArtistEverywhere(vm, controller, initialInfo?.name ?: artistName) },
        filterable = true,
        onExpandAll = { fetchAllIntoList() },
        onFetchAll = if (allSongs.isEmpty() && continuation != null) ({ fetchAllRemaining() }) else null,
        fetchingAll = fetchingAll,
        loadMore = allSongs.isEmpty() && continuation != null,
        loadingMore = loadingMore || fetchingAll,
        onLoadMore = { loadNextPage() },
        loadMoreEpoch = loadEpoch
    )
}

@Composable
fun KuwoArtistScreen(vm: AppViewModel, artistId: String, artistName: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    val dbThumb by produceState<String?>(null, artistName) {
        value = try { vm.db.artistDao().getByName(artistName)?.thumbnailUrl } catch (e: Exception) { null }
    }
    PagedArtistSongsScreen(vm, Source.KUWO, artistId, artistName, controller, dbThumb, onPlayList, onOpen = onOpen)
}

/** Artist page opened from the library "歌手" tab: only songs already in the local DB. */
/** Album detail for albums in the local library. Reads the album + its songs
 *  from the DB instead of a remote source, so every saved album (QQ/NetEase/
 *  YouTube/local) can be opened regardless of its id prefix. */
@Composable
fun LibraryAlbumScreen(
    vm: AppViewModel,
    albumId: String,
    routeTitle: String?,
    controller: MediaController?,
    onPlayList: (List<SongItem>, Int) -> Unit,
    onOpen: (Route) -> Unit = {}
) {
    val ctx = LocalContext.current
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    val albumRow by produceState<Album?>(null, albumId) {
        value = try { vm.db.albumDao().getById(albumId) } catch (e: Exception) { null }
    }
    val allSongs by (if (sourcesMasterOn) vm.db.songDao().observeAll() else vm.db.songDao().observeAllLocal())
        .collectAsState(initial = emptyList())
    val mappedSongs by vm.db.mapDao().songsByAlbum(albumId).collectAsState(initial = emptyList())
    // Prefer the explicit album map; fall back to the albumId stored on the song
    // for libraries saved before the map was populated.
    val dbSongs = (mappedSongs.ifEmpty { allSongs.filter { it.albumId == albumId } })
        .let { if (sourcesMasterOn) it else it.filter { s -> s.sourceIds.contains("\"LOCAL\"") } }
    val items by produceState<List<SongItem>>(emptyList(), dbSongs) {
        value = vm.withArtistNames(dbSongs.map { it.toItem() })
    }
    val title = albumRow?.title?.takeIf { it.isNotBlank() }
        ?: routeTitle ?: stringResource(R.string.albums)
    val cover = albumRow?.thumbnailUrl?.takeIf { it.isNotBlank() }
        ?: dbSongs.firstOrNull { !it.thumbnailUrl.isNullOrBlank() }?.thumbnailUrl
    var showDetails by remember { mutableStateOf(false) }
    val albumArtistNames = com.github.nothing3963.music.db.splitArtistNames(albumRow?.artist.orEmpty())
        .ifEmpty { items.flatMap { it.artists }.map { it.name }.distinct() }
    val albumInfo = AlbumInfo(
        id = albumId,
        title = title,
        artists = albumArtistNames
            .map { ArtistRef(null, it) },
        year = albumRow?.year?.takeIf { it > 0 } ?: items.firstOrNull { it.releaseYear > 0 }?.releaseYear,
        thumbnailUrl = cover,
        songCount = items.size,
        duration = items.sumOf { it.duration.coerceAtLeast(0L) }
    )
    OrigDetailScreen(
        vm, controller,
        headerImage = cover, title = title, subtitle1 = null,
        subtitle2 = if (items.isNotEmpty()) stringResource(R.string.song_count_fmt, items.size) else null,
        songs = items, loading = false, failed = false,
        errorLine1 = stringResource(R.string.no_songs_yet), errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen, saveTitle = title,
        hideSaveAsLocal = true, filterable = true,
        onExpandAll = { items },
        overflowExtra = { showDetails = true },
        overflowExtraLabelRes = R.string.album_details,
        libraryContext = true
    )
    if (showDetails) AlbumDetailsDialog(info = albumInfo, onDismiss = { showDetails = false })
}

@Composable
fun LibraryArtistScreen(vm: AppViewModel, artistName: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    val ctx = LocalContext.current
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    val dbSongs by (if (sourcesMasterOn) vm.db.songDao().observeAll() else vm.db.songDao().observeAllLocal())
        .collectAsState(initial = emptyList())
    val artistRows by produceState<List<SongArtistRow>>(emptyList()) {
        value = try { vm.db.mapDao().allSongArtists() } catch (e: Exception) { emptyList() }
    }
    val songIds = artistRows.filter { it.artistName.equals(artistName, ignoreCase = true) }.map { it.songId }.toSet()
    val items by produceState<List<SongItem>>(emptyList(), dbSongs, songIds) {
        value = vm.withArtistNames(dbSongs.filter { it.id in songIds }.map { it.toItem() })
    }
    val thumb = dbSongs.firstOrNull { it.id in songIds }?.thumbnailUrl
    OrigDetailScreen(
        vm, controller,
        headerImage = thumb, title = artistName, subtitle1 = null,
        subtitle2 = stringResource(R.string.song_count_fmt, items.size),
        songs = items, loading = false, failed = false,
        errorLine1 = stringResource(R.string.artists_empty), errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen, saveTitle = artistName,
        hideSaveAsLocal = true, filterable = true,
        onExpandAll = { items },
        libraryContext = true
    )
}

@Composable
fun DbPlaylistScreen(vm: AppViewModel, playlistId: String, name: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var showRename by remember { mutableStateOf(false) }
    var showAddSongs by remember { mutableStateOf(false) }
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    // Effective enabled sources; a disabled origin source hides the sync
    // action (its plugin is unloaded — PlaylistService also guards the sync).
    val globalEnabledRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(ALL_SOURCES.toSet())).collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val globalEnabled = if (sourcesMasterOn) parseSourceSet(globalEnabledRaw, ALL_SOURCES.toSet()) else emptySet()
    val songs by (if (sourcesMasterOn) vm.db.playlistDao().observeSongs(playlistId) else vm.db.playlistDao().observeSongsLocal(playlistId))
        .collectAsState(initial = emptyList())
    val items by produceState(songs.map { it.toItem() }, songs) {
        value = vm.withArtistNames(songs.map { it.toItem() })
    }
    val playlists by vm.db.playlistDao().observeAll().collectAsState(initial = emptyList())
    val currentPlaylist = playlists.firstOrNull { it.id == playlistId }
    val displayName = currentPlaylist?.name?.takeIf { it.isNotBlank() } ?: name
    val canSync = currentPlaylist?.originSource in globalEnabled.map { it.name } &&
        !currentPlaylist?.originId.isNullOrBlank()
    // Any stored origin (even from a currently disabled source) can be
    // detached offline; once cleared, origin label and sync disappear.
    val hasOrigin = !currentPlaylist?.originSource.isNullOrBlank() &&
        !currentPlaylist?.originId.isNullOrBlank()
    val originLabel = sourceLabelOf(currentPlaylist?.originSource)
    OrigDetailScreen(
        vm, controller,
        headerImage = currentPlaylist?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: songs.firstOrNull()?.thumbnailUrl,
        title = displayName,
        subtitle1 = originLabel?.let { stringResource(R.string.playlist_origin_fmt, it) },
        subtitle2 = if (items.isNotEmpty()) stringResource(R.string.song_count_fmt, items.size) else null,
        songs = items,
        loading = false, failed = false,
        errorLine1 = "歌单为空", errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = displayName,
        hideSaveAsLocal = true,
        syncPlaylistId = playlistId.takeIf { canSync },
        detachPlaylistId = playlistId.takeIf { hasOrigin },
        playlistDefaultSourceId = playlistId,
        overflowExtra = { showAddSongs = true },
        overflowExtraLabelRes = R.string.add_songs_to_playlist,
        onEditTitle = { showRename = true },
        onRemoveSongFromPlaylist = { item ->
            scope.launch(Dispatchers.IO) { vm.removeSongFromPlaylist(playlistId, item) }
        },
        filterable = true,
        libraryContext = true,
        // Reorder the full membership list; with the master switch off the
        // list is a local-only subset, so dragging there would scramble the
        // hidden songs' relative order.
        onReorderSongs = if (sourcesMasterOn) { ordered ->
            scope.launch(Dispatchers.IO) {
                vm.reorderPlaylist(playlistId, ordered.map { com.github.nothing3963.music.db.dbKeyOf(it) })
            }
        } else null
    )
    if (showRename) {
        var draft by remember(displayName) { mutableStateOf(displayName) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text(stringResource(R.string.rename_playlist)) },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text(stringResource(R.string.playlist_name)) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = draft.isNotBlank(), onClick = {
                    scope.launch(Dispatchers.IO) { vm.renamePlaylist(playlistId, draft.trim()) }
                    showRename = false
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
    if (showAddSongs) {
        AddSongsToPlaylistDialog(
            vm, playlistId,
            existingKeys = items.map { it.dbKey ?: com.github.nothing3963.music.db.dbKeyOf(it) }.toSet()
        ) { showAddSongs = false }
    }
}

@Composable
fun AddSongsToPlaylistDialog(vm: AppViewModel, playlistId: String, existingKeys: Set<String>, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    val allSongs by (if (sourcesMasterOn) vm.db.songDao().observeAll() else vm.db.songDao().observeAllLocal())
        .collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val candidates = allSongs.filter { it.id !in existingKeys }
    val filtered = if (filter.isBlank()) candidates else candidates.filter {
        it.title.contains(filter, ignoreCase = true) || (it.albumName?.contains(filter, ignoreCase = true) == true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_songs_to_playlist)) },
        text = {
            Column {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.search_library_hint)) },
                    singleLine = true, shape = RoundedCornerShape(28.dp)
                )
                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(stringResource(R.string.no_songs_to_add), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = if (LocalWindowAdaptive.current.lowHeight) 200.dp else 320.dp)) {
                        items(filtered) { s ->
                            val isSel = s.id in selected
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    selected = if (isSel) selected - s.id else selected + s.id
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(model = s.thumbnailUrl, contentDescription = null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(s.albumName ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                Checkbox(checked = isSel, onCheckedChange = { checked ->
                                    selected = if (checked) selected + s.id else selected - s.id
                                })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    val toAdd = candidates.filter { it.id in selected }.map { it.toItem() }
                    scope.launch(Dispatchers.IO) { vm.addToPlaylist(playlistId, toAdd) }
                    onDismiss()
                }
            ) { Text(stringResource(R.string.add_songs_to_playlist) + if (selected.isNotEmpty()) " (${selected.size})" else "") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}


@Composable
fun KugouArtistScreen(vm: AppViewModel, name: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    PagedArtistSongsScreen(vm, Source.KUGOU, null, name, controller, null, onPlayList, onOpen = onOpen)
}

@Composable
fun QqArtistScreen(vm: AppViewModel, mid: String, name: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    PagedArtistSongsScreen(vm, Source.QQ, mid, name, controller, null, onPlayList, onOpen = onOpen)
}

@Composable
fun QqAlbumScreen(vm: AppViewModel, albumMid: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    var failed by remember(albumMid) { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val state by produceState<Pair<AlbumInfo?, List<SongItem>>?>(null, albumMid) {
        value = try {
            val r = vm.albumDetail(Source.QQ, albumMid, routeTitle ?: "")
            if (r.second.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; null }
    }
    val songs = state?.second ?: emptyList()
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: routeTitle ?: stringResource(R.string.albums),
        subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(R.string.song_count_fmt, songs.size) else null,
        songs = songs, loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(R.string.fail_album), errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = state?.first?.title ?: routeTitle ?: stringResource(R.string.albums),
        overflowExtra = { showDetails = true },
        overflowExtraLabelRes = R.string.album_details
    )
    if (showDetails) AlbumDetailsDialog(info = state?.first, onDismiss = { showDetails = false })
}

@Composable
fun NetEaseArtistScreen(vm: AppViewModel, artistId: String, artistName: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    PagedArtistSongsScreen(vm, Source.NETEASE, artistId, artistName, controller, null, onPlayList, onOpen = onOpen)
}

@Composable
fun NetEaseAlbumScreen(vm: AppViewModel, albumId: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit = {}) {
    var failed by remember(albumId) { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    val state by produceState<Pair<AlbumInfo?, List<SongItem>>?>(null, albumId) {
        value = try {
            val r = vm.albumDetail(Source.NETEASE, albumId, routeTitle ?: "")
            if (r.second.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; null }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: routeTitle ?: stringResource(R.string.albums),
        subtitle1 = null,
        subtitle2 = state?.let { stringResource(R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(R.string.fail_album), errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = state?.first?.title ?: routeTitle ?: stringResource(R.string.albums),
        overflowExtra = { showDetails = true },
        overflowExtraLabelRes = R.string.album_details
    )
    if (showDetails) AlbumDetailsDialog(info = state?.first, onDismiss = { showDetails = false })
}
