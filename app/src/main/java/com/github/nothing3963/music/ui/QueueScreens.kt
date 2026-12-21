package com.github.nothing3963.music.ui

import android.widget.Toast
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.playback.QueueView
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.refreshSongInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import kotlin.math.roundToInt

private fun mediaItemToSongItem(mi: MediaItem, durationSec: Long = -1): SongItem {
    val (src, rawId) = SongItem.fromMediaId(mi.mediaId)
    return SongItem(
        id = rawId,
        title = mi.mediaMetadata.title?.toString() ?: mi.mediaId,
        duration = durationSec,
        artists = com.github.nothing3963.music.db.artistRefsFrom(mi.mediaMetadata.artist?.toString()),
        album = mi.mediaMetadata.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
        thumbnailUrl = mi.mediaMetadata.artworkUri?.toString(),
        source = src,
        artistText = com.github.nothing3963.music.db.normalizeArtistText(mi.mediaMetadata.artist?.toString())
    )
}

@Composable
fun QueueScreen(vm: AppViewModel, controller: MediaController?, tick: Long, onBack: () -> Unit, onOpen: (Route) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val c = controller
    if (c == null || c.mediaItemCount == 0) {
        Column(Modifier.fillMaxSize()) {
            OrigTopBar(stringResource(R.string.queue_title), onBack)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_songs_yet)) }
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
    val queueViewState by StreamResolver.queueView.collectAsState()
    val hiddenSectionTitle = stringResource(R.string.queue_hidden_section)
    val hiddenHint = stringResource(R.string.queue_hidden_hint)
    LaunchedEffect(c) { StreamResolver.rebuildQueueView(c) }
    val refreshedAllFmt = stringResource(R.string.refreshed_all_fmt)
    val sortByNameDesc = stringResource(R.string.sort_by_name)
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
    val visibleIdxs = remember(queueItems, queueViewState, curIdx) {
        QueueView.build(queueItems.map { it.mediaId }, StreamResolver.globalEnabled, curIdx).visibleIndices.filter { it in queueItems.indices }
    }
    val visibleSet = visibleIdxs.toSet()
    val hiddenIdxs = queueItems.indices.filter { it !in visibleSet }
    val visibleItems = visibleIdxs.map { queueItems[it] }
    val currentVisibleIdxs by rememberUpdatedState(visibleIdxs)
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.queue_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                val durText = c.duration.takeIf { it > 0 }?.let { fmtDuration(it / 1000) } ?: ""
                Text(
                    stringResource(R.string.song_count_unit, visibleItems.size) + if (durText.isNotBlank()) " • $durText" else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!lockQueue) {
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.drag_handle_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                                val vis = QueueView.build(items.map { it.mediaId }, StreamResolver.globalEnabled, c.currentMediaItemIndex).visibleIndices
                                if (vis.size > 1) {
                                    val collator = Collator.getInstance(Locale.CHINA)
                                    val sortedVis = vis.sortedWith { a, b ->
                                        val cmp = collator.compare(
                                            items[a].mediaMetadata.title?.toString().orEmpty(),
                                            items[b].mediaMetadata.title?.toString().orEmpty()
                                        )
                                        if (ascending) cmp else -cmp
                                    }
                                    // Hidden items keep their slots: the full target order
                                    // only permutes the visible slots among themselves.
                                    val order = items.indices.toMutableList().apply {
                                        vis.forEachIndexed { idx, slot -> this[slot] = sortedVis[idx] }
                                    }
                                    // Apply by original indices so duplicate songs stay stable.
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
                            }
                        } catch (e: Exception) {
                            NetLog.log("queue sort EXC ${e.javaClass.simpleName}: ${e.message}")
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
                                val curGlobal = c.currentMediaItemIndex
                                val items = (0 until count).map { c.getMediaItemAt(it) }
                                val vis = QueueView.build(items.map { it.mediaId }, StreamResolver.globalEnabled, curGlobal).visibleIndices
                                val slots = vis.filter { it != curGlobal }
                                if (slots.size > 1) {
                                    val shuffledSlots = slots.shuffled()
                                    val target = items.indices.toMutableList().apply {
                                        slots.forEachIndexed { idx, slot -> this[slot] = shuffledSlots[idx] }
                                    }
                                    val working = items.indices.toMutableList()
                                    for (i in target.indices) {
                                        val from = working.indexOf(target[i])
                                        if (from != i) {
                                            c.moveMediaItem(from, i)
                                            working.add(i, working.removeAt(from))
                                        }
                                    }
                                    queueItems = target.map { items[it] }
                                }
                            }
                        } catch (e: Exception) {
                            NetLog.log("queue shuffle EXC ${e.javaClass.simpleName}: ${e.message}")
                        } finally {
                            shuffling = false
                        }
                    }
                },
                enabled = !lockQueue && !sorting
            ) {
                Icon(Icons.Filled.Shuffle, stringResource(R.string.shuffle_order), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.LockQueue, !lockQueue) } }) {
                Icon(if (lockQueue) Icons.Filled.Lock else Icons.Filled.LockOpen, stringResource(R.string.lock_queue), tint = if (lockQueue) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { queueMenu = true }) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.list_actions), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = queueMenu, onDismissRequest = { queueMenu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.save_as_local_playlist)) }, onClick = {
                        queueMenu = false
                        showSaveQueue = true
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.clear_queue)) }, onClick = {
                        queueMenu = false
                        StreamResolver.pendingNext.value = null
                        c.clearMediaItems()
                        queueItems = emptyList()
                    })
                    DropdownMenuItem(text = { Text(stringResource(R.string.refresh_all_song_info)) }, onClick = {
                        queueMenu = false
                        val snapshot = visibleItems
                        scope.launch(Dispatchers.IO) {
                            val targets = snapshot.distinctBy { it.mediaId }.map { mediaItemToSongItem(it) }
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
            itemsIndexed(visibleItems) { viewPos, mi ->
                val i = visibleIdxs[viewPos]
                val updMediaId by rememberUpdatedState(mi.mediaId)
                val songItem = mediaItemToSongItem(mi, if (i == curIdx && c.duration > 0) c.duration / 1000 else -1)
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
                                        val visNow = currentVisibleIdxs
                                        val viewCur = visNow.indexOf(cur)
                                        if (viewCur >= 0) {
                                            val viewTarget = (viewCur + (dragOffsetY / itemHeightPx).roundToInt()).coerceIn(0, visNow.lastIndex)
                                            if (viewTarget != viewCur) {
                                                val target = visNow[viewTarget]
                                                val newList = list.toMutableList()
                                                val moved = newList.removeAt(cur)
                                                newList.add(target, moved)
                                                queueItems = newList
                                                c.moveMediaItem(cur, target)
                                                dragIndex = target
                                                dragOffsetY -= (viewTarget - viewCur) * itemHeightPx
                                            }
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
            if (hiddenIdxs.isNotEmpty()) {
                item(key = "queue_hidden_header") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(hiddenSectionTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Text(hiddenHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                itemsIndexed(hiddenIdxs) { _, gi ->
                    val mi = queueItems[gi]
                    Box(Modifier.alpha(0.45f)) {
                        OrigSongRow(
                            mediaItemToSongItem(mi), vm, controller, SongRowVariant.Menu, SUB_ARTIST_DURATION,
                            onClick = {}, onOpen = onOpen, queueIndex = gi,
                            selected = false, showPlayMenuItem = false, libraryContext = true
                        )
                    }
                }
            }
        }
    }
    if (showSaveQueue) {
        val items = visibleItems.map { mediaItemToSongItem(it) }
        SaveToPlaylistDialog(vm, items) { showSaveQueue = false }
    }
}
