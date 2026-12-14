package com.github.nothing3963.music.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.sourceCapabilities
import com.github.nothing3963.music.vm.categoryPlaylists
import com.github.nothing3963.music.vm.rankingList
import com.github.nothing3963.music.vm.refreshSongInfo
import com.github.nothing3963.music.vm.tagGroups
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun QueueScreen(vm: AppViewModel, controller: MediaController?, tick: Long, onBack: () -> Unit, onOpen: (Route) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = controller
    if (c == null || c.mediaItemCount == 0) {
        Column(Modifier.fillMaxSize()) {
            OrigTopBar(stringResource(com.github.nothing3963.music.R.string.queue_title), onBack)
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
    var sorting by remember { mutableStateOf(false) }
    // null = 尚未按名字排序；true = A-Z；false = Z-A
    var nameSortAsc by remember { mutableStateOf<Boolean?>(null) }
    var queueMenu by remember { mutableStateOf(false) }
    val pendingNext by StreamResolver.pendingNext.collectAsState()
    val refreshedAllFmt = stringResource(com.github.nothing3963.music.R.string.refreshed_all_fmt)
    val sortByNameDesc = stringResource(com.github.nothing3963.music.R.string.sort_by_name)
    val selectedKey = pendingNext?.first
    var showSaveQueue by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val itemHeightPx = with(density) { 68.dp.toPx() }
    LaunchedEffect(tick) {
        if (dragIndex == null && !shuffling && !sorting) {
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
                Text(stringResource(com.github.nothing3963.music.R.string.queue_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
            // 按歌名排序整个播放队列（中文按拼音），并保持当前播放项不变。
            // 方向箭头叠加在 A-Z 图标上：正序 Up、倒序 Down，无文字。
            IconButton(
                onClick = {
                    if (sorting) return@IconButton
                    val ascending = nameSortAsc != true
                    nameSortAsc = ascending
                    sorting = true
                    scope.launch {
                        try {
                            val count = c.mediaItemCount
                            if (count > 1) {
                                val items = (0 until count).map { c.getMediaItemAt(it) }
                                val collator = Collator.getInstance(Locale.CHINA)
                                val order = items.indices.sortedWith { a, b ->
                                    val cmp = collator.compare(
                                        items[a].mediaMetadata.title?.toString().orEmpty(),
                                        items[b].mediaMetadata.title?.toString().orEmpty()
                                    )
                                    if (ascending) cmp else -cmp
                                }
                                // 用原始下标追踪重排，重名歌曲也能稳定保持相对顺序。
                                val working = items.indices.toMutableList()
                                for (i in order.indices) {
                                    val from = working.indexOf(order[i])
                                    if (from != i) {
                                        c.moveMediaItem(from, i)
                                        working.add(i, working.removeAt(from))
                                    }
                                }
                                queueItems = order.map { items[it] }
                            }
                        } catch (e: Exception) {
                            com.github.nothing3963.music.network.NetLog.log("queue sort EXC ${e.javaClass.simpleName}: ${e.message}")
                        } finally {
                            sorting = false
                        }
                    }
                },
                enabled = !lockQueue && !shuffling,
                modifier = Modifier.height(48.dp).semantics { contentDescription = sortByNameDesc }
            ) {
                FieldSortIcon(Icons.Filled.SortByAlpha, nameSortAsc != false, nameSortAsc != null)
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
                enabled = !lockQueue && !sorting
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
                                    artists = com.github.nothing3963.music.db.artistRefsFrom(mi.mediaMetadata.artist?.toString()),
                                    album = mi.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
                                    thumbnailUrl = mi.mediaMetadata.artworkUri?.toString(),
                                    source = src,
                                    artistText = com.github.nothing3963.music.db.normalizeArtistText(mi.mediaMetadata.artist?.toString())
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
                    artists = com.github.nothing3963.music.db.artistRefsFrom(mi.mediaMetadata.artist?.toString()),
                    album = mi.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
                    thumbnailUrl = mi.mediaMetadata.artworkUri?.toString(),
                    source = src,
                    artistText = com.github.nothing3963.music.db.normalizeArtistText(mi.mediaMetadata.artist?.toString())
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
                        onOpen = onOpen, queueIndex = i,
                        selected = selectedKey == mi.mediaId,
                        showPlayMenuItem = true,
                        libraryContext = true,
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
                artists = com.github.nothing3963.music.db.artistRefsFrom(mi.mediaMetadata.artist?.toString()),
                album = mi.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
                thumbnailUrl = mi.mediaMetadata.artworkUri?.toString(),
                source = src,
                artistText = com.github.nothing3963.music.db.normalizeArtistText(mi.mediaMetadata.artist?.toString())
            )
        }
        SaveToPlaylistDialog(vm, items) { showSaveQueue = false }
    }
}
