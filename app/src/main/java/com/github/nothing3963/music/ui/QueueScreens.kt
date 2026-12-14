package com.github.nothing3963.music.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.categoryPlaylists
import com.github.nothing3963.music.vm.rankingList
import com.github.nothing3963.music.vm.refreshSongInfo
import com.github.nothing3963.music.vm.tagGroups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun QueueScreen(vm: AppViewModel, controller: MediaController?, tick: Long, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = controller
    if (c == null || c.mediaItemCount == 0) {
        Column(Modifier.fillMaxSize()) {
            OrigTopBar(stringResource(com.github.nothing3963.music.R.string.now_playing), onBack)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(com.github.nothing3963.music.R.string.no_songs_yet)) }
        }
        return
    }
    val lockQueue by Prefs.flow(ctx, Settings.LockQueue, false).collectAsState(initial = false)
    var queueItems by remember { mutableStateOf((0 until c.mediaItemCount).map { c.getMediaItemAt(it) }) }
    val currentQueue by rememberUpdatedState(queueItems)
    var dragIndex by remember { mutableStateOf<Int?>(null) }
    var dragId by remember { mutableStateOf<String?>(null) }
    var dragOcc by remember { mutableIntStateOf(0) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var shuffling by remember { mutableStateOf(false) }
    var queueMenu by remember { mutableStateOf(false) }
    val pendingNext by StreamResolver.pendingNext.collectAsState()
    val refreshedAllFmt = stringResource(com.github.nothing3963.music.R.string.refreshed_all_fmt)
    val selectedKey = pendingNext?.first
    var showSaveQueue by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val itemHeightPx = with(density) { 68.dp.toPx() }
    LaunchedEffect(tick) {
        if (dragIndex == null && !shuffling) {
            val snap = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
            if (snap.map { it.mediaId } != queueItems.map { it.mediaId }) queueItems = snap
        }
    }
    val curIdx = if (tick >= 0) c.currentMediaItemIndex else 0
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(com.github.nothing3963.music.R.string.now_playing), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                val durText = c.duration.takeIf { it > 0 }?.let { fmtDuration(it / 1000) } ?: ""
                Text(
                    stringResource(com.github.nothing3963.music.R.string.song_count_unit, queueItems.size) + if (durText.isNotBlank()) " • $durText" else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!lockQueue) {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.drag_handle_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(
                onClick = {
                    // Shuffle the queue order in place; the currently playing
                    // song keeps its slot (selection/focus) and keeps playing.
                    // Each click re-shuffles.
                    if (shuffling) return@IconButton
                    shuffling = true
                    // MediaController must be used from the application thread.
                    scope.launch {
                        try {
                            val count = c.mediaItemCount
                            if (count > 1) {
                                val curIdx = c.currentMediaItemIndex
                                val items = (0 until count).map { c.getMediaItemAt(it) }
                                val curItem = items[curIdx]
                                val others = items.filterIndexed { idx, _ -> idx != curIdx }.shuffled()
                                val target = others.subList(0, curIdx) + curItem + others.subList(curIdx, others.size)
                                val working = items.toMutableList()
                                for (i in target.indices) {
                                    val from = working.indexOf(target[i])
                                    if (from != i) {
                                        c.moveMediaItem(from, i)
                                        working.add(i, working.removeAt(from))
                                    }
                                }
                                queueItems = target
                            }
                        } catch (e: Exception) {
                            com.github.nothing3963.music.network.NetLog.log("queue shuffle EXC ${e.javaClass.simpleName}: ${e.message}")
                        } finally {
                            shuffling = false
                        }
                    }
                },
                enabled = !lockQueue
            ) {
                Icon(Icons.Filled.Shuffle, stringResource(com.github.nothing3963.music.R.string.shuffle_order), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.LockQueue, !lockQueue) } }) {
                Icon(if (lockQueue) Icons.Filled.Lock else Icons.Filled.LockOpen, stringResource(com.github.nothing3963.music.R.string.lock_queue), tint = if (lockQueue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { queueMenu = true }) {
                    Icon(Icons.Filled.MoreVert, stringResource(com.github.nothing3963.music.R.string.list_actions), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = queueMenu, onDismissRequest = { queueMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.save_as_local_playlist)) }, onClick = {
                        queueMenu = false
                        showSaveQueue = true
                    })
                    DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.clear_queue)) }, onClick = {
                        queueMenu = false
                        StreamResolver.pendingNext.value = null
                        c.clearMediaItems()
                        queueItems = emptyList()
                    })
                    DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.refresh_all_song_info)) }, onClick = {
                        queueMenu = false
                        val snapshot = queueItems
                        scope.launch(Dispatchers.IO) {
                            val targets = snapshot.distinctBy { it.mediaId }.map { mi ->
                                val (src, rawId) = SongItem.fromMediaId(mi.mediaId)
                                SongItem(
                                    id = rawId,
                                    title = mi.mediaMetadata.title?.toString() ?: mi.mediaId,
                                    artists = mi.mediaMetadata.artist?.toString()?.split(",", "、", "，")?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { com.github.nothing3963.music.models.ArtistRef(null, it) } ?: emptyList(),
                                    album = mi.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
                                    thumbnailUrl = mi.mediaMetadata.artworkUri?.toString(),
                                    source = src,
                                    artistText = mi.mediaMetadata.artist?.toString() ?: ""
                                )
                            }
                            var okCount = 0
                            for (t in targets) {
                                if (vm.refreshSongInfo(t)) okCount++
                            }
                            withContext(Dispatchers.Main) {
                                Toast.makeText(ctx, refreshedAllFmt.format(okCount, targets.size), Toast.LENGTH_SHORT).show()
                            }
                        }
                    })
                }
            }
        }
        LazyColumn(Modifier.weight(1f)) {
            itemsIndexed(queueItems) { i, mi ->
                val updMediaId by rememberUpdatedState(mi.mediaId)
                val (src, rawId) = SongItem.fromMediaId(mi.mediaId)
                val songItem = SongItem(
                    id = rawId,
                    title = mi.mediaMetadata.title?.toString() ?: mi.mediaId,
                    duration = if (i == curIdx && c.duration > 0) c.duration / 1000 else -1,
                    artists = mi.mediaMetadata.artist?.toString()?.split(",")?.map { com.github.nothing3963.music.models.ArtistRef(null, it.trim()) } ?: emptyList(),
                    album = mi.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
                    thumbnailUrl = mi.mediaMetadata.artworkUri?.toString(),
                    source = src,
                    artistText = mi.mediaMetadata.artist?.toString() ?: ""
                )
                Box(
                    Modifier.then(
                        if (dragIndex == i) Modifier.offset { IntOffset(0, dragOffsetY.roundToInt()) }.zIndex(1f)
                        else Modifier
                    )
                ) {
                    OrigSongRow(
                        songItem, vm, controller, SongRowVariant.Menu, SUB_ARTIST_DURATION,
                        onClick = {
                            val mid = mi.mediaId
                            if (selectedKey == mid) {
                                StreamResolver.pendingNext.value = null
                                c.seekTo(i, 0L); c.play()
                            } else {
                                StreamResolver.pendingNext.value = mid to i
                            }
                        },
                        onOpen = {}, queueIndex = i,
                        selected = selectedKey == mi.mediaId,
                        showPlayMenuItem = true,
                        onPlayNow = { c.seekTo(i, 0L); c.play() },
                        showDragHandle = true,
                        dragHandleModifier = if (lockQueue) Modifier else Modifier.pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = {
                                    val list = currentQueue
                                    val id = updMediaId
                                    dragId = id
                                    dragOcc = list.take(i).count { it.mediaId == id }
                                    dragIndex = i
                                    dragOffsetY = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    dragOffsetY += dragAmount.y
                                    val list = currentQueue
                                    val id = dragId
                                    val cur = if (id == null) -1 else {
                                        var seen = -1
                                        var found = -1
                                        for (idx in list.indices) {
                                            if (list[idx].mediaId == id) {
                                                seen++
                                                if (seen == dragOcc) { found = idx; break }
                                            }
                                        }
                                        found
                                    }
                                    if (cur >= 0) {
                                        val target = (cur + (dragOffsetY / itemHeightPx).roundToInt())
                                            .coerceIn(0, list.lastIndex)
                                        if (target != cur) {
                                            val newList = list.toMutableList()
                                            val moved = newList.removeAt(cur)
                                            newList.add(target, moved)
                                            queueItems = newList
                                            c.moveMediaItem(cur, target)
                                            dragIndex = target
                                            dragOffsetY -= (target - cur) * itemHeightPx
                                        }
                                    }
                                    change.consume()
                                },
                                onDragEnd = { dragIndex = null; dragId = null; dragOffsetY = 0f },
                                onDragCancel = { dragIndex = null; dragId = null; dragOffsetY = 0f }
                            )
                        }
                    )
                }
            }
        }
    }
    if (showSaveQueue) {
        val items = queueItems.map { mi ->
            val (src, rawId) = SongItem.fromMediaId(mi.mediaId)
            SongItem(
                id = rawId,
                title = mi.mediaMetadata.title?.toString() ?: mi.mediaId,
                artists = mi.mediaMetadata.artist?.toString()?.split(",", "、", "，")?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { com.github.nothing3963.music.models.ArtistRef(null, it) } ?: emptyList(),
                album = mi.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
                thumbnailUrl = mi.mediaMetadata.artworkUri?.toString(),
                source = src,
                artistText = mi.mediaMetadata.artist?.toString() ?: ""
            )
        }
        SaveToPlaylistDialog(vm, items) { showSaveQueue = false }
    }
}


@Composable
fun CategoriesScreen(vm: AppViewModel, onOpen: (Route) -> Unit) {
    val ctx = LocalContext.current
    val gridSize by Prefs.flow(ctx, Settings.GridCellSize, "MEDIUM").collectAsState(initial = "MEDIUM")
    val gridColumns = gridColumnsFor(gridSize)
    val rankings by produceState<List<PlaylistInfo>?>(null) {
        value = try { vm.rankingList(Source.KUWO) } catch (e: Exception) { emptyList() }
    }
    val groups by produceState<List<com.github.nothing3963.music.models.KuwoTagGroup>?>(null) {
        value = try { vm.tagGroups(Source.KUWO) } catch (e: Exception) { emptyList() }
    }
    var selGroup by remember { mutableIntStateOf(-1) }
    val effGroup = if (selGroup < 0) (groups?.indexOfFirst { it.name == "主题" }?.takeIf { it >= 0 } ?: 0) else selGroup
    var selTagId by remember { mutableStateOf<String?>(null) }
    var selTagName by remember { mutableStateOf("") }
    LaunchedEffect(groups, effGroup) {
        val g = groups?.getOrNull(effGroup)
        if (selTagId == null && g != null) {
            g.tags.firstOrNull()?.let { selTagId = it.id; selTagName = it.title }
        }
    }
    val playlists by produceState<List<PlaylistInfo>>(emptyList(), selTagId) {
        value = if (selTagId == null) emptyList() else try { vm.categoryPlaylists(Source.KUWO, selTagId!!, 1, 30) } catch (e: Exception) { emptyList() }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { SearchBarPill { onOpen(Route.SearchPage) } }
        item { Text("热门榜单", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) }
        item {
            val ranks = rankings
            if (ranks == null) {
                Text("加载中…", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
            } else {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(ranks) { r ->
                        Box(
                            Modifier.width(150.dp).height(120.dp).clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onOpen(Route.KuwoRanking(r.id, r.title)) }
                        ) {
                            AsyncImage(model = r.thumbnailUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f)))))
                            Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                                Text(r.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val gs = groups
                if (gs == null) {
                    item { Text("加载中…", style = MaterialTheme.typography.bodySmall) }
                } else {
                    itemsIndexed(gs) { idx, g ->
                        OrigChip(g.name, selected = effGroup == idx) {
                            selGroup = idx
                            g.tags.firstOrNull()?.let { selTagId = it.id; selTagName = it.title }
                        }
                    }
                }
            }
        }
        item {
            val tags = groups?.getOrNull(effGroup)?.tags ?: emptyList()
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tags) { t ->
                    OrigChip(t.title, selected = selTagId == t.id) {
                        selTagId = t.id; selTagName = t.title
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(selTagName.ifBlank { "全部" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("${playlists.size}个歌单", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (playlists.isEmpty()) {
            item { Text("暂无歌单", Modifier.padding(horizontal = 16.dp)) }
        } else {
            items(playlists.chunked(gridColumns)) { chunk ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    chunk.forEach { p ->
                        PlaylistGridCard(p, Modifier.weight(1f)) { onOpen(Route.KuwoPlaylist(p.id, p.title)) }
                    }
                    repeat(gridColumns - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
