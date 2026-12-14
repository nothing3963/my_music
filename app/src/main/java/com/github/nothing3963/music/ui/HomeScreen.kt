package com.github.nothing3963.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.homeRecommendedPlaylists
import com.github.nothing3963.music.vm.homeSongs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onPlay: (SongItem) -> Unit, onPlayList: (List<SongItem>, Int) -> Unit, controller: MediaController?) {
    var reload by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val cached = remember { loadHomeCache(ctx) }
    val gridSize by Prefs.flow(ctx, Settings.GridCellSize, "MEDIUM").collectAsState(initial = "MEDIUM")
    val gridColumns = gridColumnsFor(gridSize)
    val autoLoadMore by Prefs.flow(ctx, Settings.AutoLoadMore, true).collectAsState(initial = true)
    val scope = rememberCoroutineScope()
    // 为你推荐: Kuwo-first fill (vm.homeSongs), cache-first render. Collapsed by default.
    var recExpanded by remember { mutableStateOf(false) }
    val yt by produceState<List<SongItem>?>(cached?.yt?.takeIf { it.isNotEmpty() }, reload) {
        value = try {
            val fresh = vm.homeSongs()
            if (fresh.isNotEmpty()) withContext(Dispatchers.IO) { saveHomeCache(ctx, yt = fresh) }
            fresh
        } catch (e: CancellationException) { throw e } catch (e: Exception) { Timber.e(e, "home yt failed"); cached?.yt ?: emptyList() }
    }
    // 推荐歌单: 最新/最热 toggle + paging (pn=1, rn=99 per page).
    var order by remember { mutableStateOf("new") }
    var recItems by remember { mutableStateOf<List<PlaylistInfo>?>(cached?.recommended?.takeIf { it.isNotEmpty() }) }
    var recPage by remember(order, reload) { mutableIntStateOf(1) }
    var recHasMore by remember(order, reload) { mutableStateOf(true) }
    var recLoading by remember(order, reload) { mutableStateOf(false) }
    LaunchedEffect(order, reload) {
        recLoading = true
        try {
            val fresh = vm.homeRecommendedPlaylists(1, order)
            recItems = fresh
            recPage = 1
            recHasMore = fresh.size >= 99
            if (order == "new" && fresh.isNotEmpty()) withContext(Dispatchers.IO) { saveHomeCache(ctx, recommended = fresh) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Timber.e(e, "kuwo recommended failed")
            if (recItems == null) recItems = emptyList()
        }
        recLoading = false
    }
    fun loadMoreRec() {
        if (recLoading || !recHasMore) return
        recLoading = true
        scope.launch(Dispatchers.IO) {
            try {
                val more = vm.homeRecommendedPlaylists(recPage + 1, order)
                withContext(Dispatchers.Main) {
                    if (more.isEmpty()) recHasMore = false
                    else {
                        recPage++
                        recItems = (recItems ?: emptyList()) + more
                        if (more.size < 99) recHasMore = false
                    }
                    recLoading = false
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { recLoading = false; recHasMore = false }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item { SearchBarPill { onOpen(Route.SearchPage) } }
        item {
            Row(
                Modifier.fillMaxWidth().clickable { recExpanded = !recExpanded }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(stringResource(com.github.nothing3963.music.R.string.recommended_for_you), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.weight(1f))
                val songs = yt
                if (!songs.isNullOrEmpty()) {
                    IconButton(onClick = { onPlayList(songs, 0) }) { Icon(Icons.Filled.PlayArrow, stringResource(com.github.nothing3963.music.R.string.play_all)) }
                    ListActionsMenu(songs, stringResource(com.github.nothing3963.music.R.string.recommended_for_you), vm, controller)
                }
                Icon(
                    if (recExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    if (recExpanded) "收起" else "展开",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (recExpanded) {
            val ytSongs = yt
            if (ytSongs == null) {
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            } else if (ytSongs.isEmpty()) {
                item {
                    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("推荐加载失败（检查网络）", Modifier.weight(1f))
                        TextButton(onClick = { reload++ }) { Text(stringResource(com.github.nothing3963.music.R.string.retry)) }
                    }
                }
            } else {
                itemsIndexed(ytSongs.take(10)) { i, item ->
                    OrigSongRow(item, vm, controller, SongRowVariant.Play, SUB_ARTIST_ALBUM, onClick = { onPlayList(ytSongs, i) }, onOpen = onOpen)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(com.github.nothing3963.music.R.string.recommended_playlists), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(com.github.nothing3963.music.R.string.guess_you_like), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(Modifier.padding(3.dp)) {
                        listOf("new" to stringResource(com.github.nothing3963.music.R.string.newest), "hot" to stringResource(com.github.nothing3963.music.R.string.hottest)).forEach { (ord, label) ->
                            val sel = order == ord
                            Box(
                                Modifier.clip(RoundedCornerShape(50))
                                    .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                                    .clickable { order = ord }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(label, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
        val recs = recItems
        if (recs == null) {
            item { Text("加载中…", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall) }
        } else if (recs.isEmpty()) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("推荐歌单加载失败", Modifier.weight(1f))
                    TextButton(onClick = { reload++ }) { Text(stringResource(com.github.nothing3963.music.R.string.retry)) }
                }
            }
        } else {
            val chunks = recs.chunked(gridColumns)
            itemsIndexed(chunks) { ci, chunk ->
                Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    chunk.forEach { p ->
                        PlaylistGridCard(p, Modifier.weight(1f)) {
                            onOpen(
                                when (p.source) {
                                    Source.NETEASE -> Route.NetEasePlaylist(p.id, p.title)
                                    Source.YOUTUBE -> Route.YtPlaylist(p.id, p.title)
                                    Source.QQ -> Route.QqPlaylist(p.id, p.title)
                                    else -> Route.KuwoPlaylist(p.id, p.title)
                                }
                            )
                        }
                    }
                    repeat(gridColumns - chunk.size) { Spacer(Modifier.weight(1f)) }
                }
                if (ci == chunks.lastIndex) {
                    LaunchedEffect(recs.size, autoLoadMore) { if (autoLoadMore && recHasMore && !recLoading) loadMoreRec() }
                }
            }
            if (!autoLoadMore && recHasMore && !recLoading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                        TextButton(onClick = { loadMoreRec() }) { Text(stringResource(com.github.nothing3963.music.R.string.load_more)) }
                    }
                }
            }
            if (recLoading) {
                item {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
            }
        }
    }
}

@Composable
internal fun ShortcutCard(icon: ImageVector, label: String, bg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(bg).clickable { onClick() }) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(26.dp))
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
    }
}


@Composable
internal fun PlaylistSearchRow(p: PlaylistInfo, source: String, onOpen: (Route) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable {
            when (source) {
                "KUWO" -> onOpen(Route.KuwoPlaylist(p.id, p.title))
                "QQ" -> onOpen(Route.QqPlaylist(p.id, p.title))
                "NETEASE" -> onOpen(Route.NetEasePlaylist(p.id, p.title))
                else -> onOpen(Route.YtPlaylist(p.id, p.title))
            }
        }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(model = p.thumbnailUrl, contentDescription = null, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val sub = listOfNotNull(p.author, if (p.songCount > 0) stringResource(com.github.nothing3963.music.R.string.song_count_unit, p.songCount) else null).joinToString(" • ")
            if (sub.isNotBlank()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun sourceLabels(): List<Pair<String, String>> = listOf(
    "KUWO" to stringResource(com.github.nothing3963.music.R.string.src_kuwo), "YOUTUBE" to "YouTube", "KUGOU" to stringResource(com.github.nothing3963.music.R.string.src_kugou), "QQ" to "QQ", "NETEASE" to stringResource(com.github.nothing3963.music.R.string.src_netease)
)

/** Current source name + "..." menu to switch source (instead of a flat chip row). */
@Composable
internal fun SourcePicker(source: String, labels: List<Pair<String, String>>? = null, onSelect: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val effLabels = labels ?: sourceLabels()
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(effLabels.firstOrNull { it.first == source }?.second ?: source, style = MaterialTheme.typography.bodyMedium)
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(com.github.nothing3963.music.R.string.switch_source)) }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            effLabels.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = { onSelect(value); menu = false },
                    leadingIcon = { if (source == value) Icon(Icons.Filled.Check, null) }
                )
            }
        }
    }
}

data class HomeCache(
    val yt: List<SongItem> = emptyList(),
    val rankings: List<PlaylistInfo> = emptyList(),
    val recommended: List<PlaylistInfo> = emptyList()
)

internal fun homeCacheFile(ctx: android.content.Context) = java.io.File(ctx.filesDir, "home_cache.json")

internal fun loadHomeCache(ctx: android.content.Context): HomeCache? {
    return try {
        val f = homeCacheFile(ctx)
        if (!f.exists()) return null
        val root = org.json.JSONObject(f.readText())
        fun songs(key: String): List<SongItem> {
            val arr = root.optJSONArray(key) ?: return emptyList()
            val out = mutableListOf<SongItem>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                out.add(
                    SongItem(
                        id = id,
                        title = o.optString("title"),
                        duration = o.optLong("duration", -1L),
                        artists = o.optString("artist").takeIf { it.isNotBlank() }?.let {
                            listOf(com.github.nothing3963.music.models.ArtistRef(null, it))
                        } ?: emptyList(),
                        album = o.optString("album").takeIf { it.isNotBlank() }?.let {
                            com.github.nothing3963.music.models.AlbumRef(null, it)
                        },
                        thumbnailUrl = o.optString("thumb").takeIf { it.isNotBlank() },
                        source = try {
                            com.github.nothing3963.music.models.Source.valueOf(o.optString("source", "YOUTUBE"))
                        } catch (e: Exception) { com.github.nothing3963.music.models.Source.YOUTUBE },
                        artistText = o.optString("artist").takeIf { it.isNotBlank() }
                    )
                )
            }
            return out
        }
        fun playlists(key: String): List<PlaylistInfo> {
            val arr = root.optJSONArray(key) ?: return emptyList()
            val out = mutableListOf<PlaylistInfo>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                out.add(
                    PlaylistInfo(
                        id = id,
                        title = o.optString("title"),
                        author = o.optString("author").takeIf { it.isNotBlank() },
                        thumbnailUrl = o.optString("thumb").takeIf { it.isNotBlank() },
                        songCount = o.optInt("count", 0),
                        source = try {
                            Source.valueOf(o.optString("source", "KUWO"))
                        } catch (e: Exception) { Source.KUWO }
                    )
                )
            }
            return out
        }
        HomeCache(songs("yt"), playlists("rankings"), playlists("recommended"))
            .takeIf { it.yt.isNotEmpty() || it.rankings.isNotEmpty() || it.recommended.isNotEmpty() }
    } catch (e: Exception) {
        null
    }
}

internal fun saveHomeCache(
    ctx: android.content.Context,
    yt: List<SongItem>? = null,
    rankings: List<PlaylistInfo>? = null,
    recommended: List<PlaylistInfo>? = null
) {
    try {
        val existing = loadHomeCache(ctx)
        val root = org.json.JSONObject()
        fun songsJson(list: List<SongItem>): org.json.JSONArray {
            val arr = org.json.JSONArray()
            list.forEach { item ->
                val o = org.json.JSONObject()
                o.put("id", item.id)
                o.put("title", item.title)
                o.put("duration", item.duration)
                o.put("artist", com.github.nothing3963.music.ui.artistTextOf(item))
                o.put("album", item.album?.title ?: "")
                o.put("thumb", item.thumbnailUrl ?: "")
                o.put("source", item.source.name)
                arr.put(o)
            }
            return arr
        }
        fun playlistsJson(list: List<PlaylistInfo>): org.json.JSONArray {
            val arr = org.json.JSONArray()
            list.forEach { pl ->
                val o = org.json.JSONObject()
                o.put("id", pl.id)
                o.put("title", pl.title)
                o.put("author", pl.author ?: "")
                o.put("thumb", pl.thumbnailUrl ?: "")
                o.put("count", pl.songCount)
                o.put("source", pl.source.name)
                arr.put(o)
            }
            return arr
        }
        root.put("yt", songsJson(yt ?: existing?.yt ?: emptyList()))
        root.put("rankings", playlistsJson(rankings ?: existing?.rankings ?: emptyList()))
        root.put("recommended", playlistsJson(recommended ?: existing?.recommended ?: emptyList()))
        homeCacheFile(ctx).writeText(root.toString())
    } catch (e: Exception) {
        // cache write is best-effort
    }
}
