package com.github.nothing3963.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowOutward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseSourceOrder
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.hotWords
import com.github.nothing3963.music.vm.recommendedPlaylists
import com.github.nothing3963.music.vm.recordSearchHistory
import com.github.nothing3963.music.vm.searchAlbums
import com.github.nothing3963.music.vm.searchArtists
import com.github.nothing3963.music.vm.searchPlaylists
import com.github.nothing3963.music.vm.searchSongs
import com.github.nothing3963.music.vm.sourceCapabilities
import com.github.nothing3963.music.vm.suggestionsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@Composable
fun SearchScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onPlayList: (List<SongItem>, Int) -> Unit, controller: MediaController?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefSource by Prefs.flow(ctx, Settings.SearchSource, "KUWO").collectAsState(initial = "KUWO")
    var source by remember(prefSource) { mutableStateOf(prefSource) }
    val searchEnabledRaw by Prefs.flow(ctx, Settings.SourceSearchEnabled, formatSources(ALL_SOURCES.toSet()))
        .collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val globalEnabledRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(ALL_SOURCES.toSet()))
        .collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val searchEnabledList = remember(searchEnabledRaw, globalEnabledRaw) {
        parseSourceSet(searchEnabledRaw, ALL_SOURCES.toSet()) intersect
            parseSourceSet(globalEnabledRaw, ALL_SOURCES.toSet())
    }
    val candOrderRaw by Prefs.flow(ctx, Settings.SourceCandidateOrder, formatSources(DEFAULT_CANDIDATE_ORDER))
        .collectAsState(initial = formatSources(DEFAULT_CANDIDATE_ORDER))
    val allSourceLabels = sourceLabels()
    val effectiveSearchLabels = remember(searchEnabledList, candOrderRaw) {
        // Search source menu follows the playback-candidate priority order.
        val eff = searchEnabledList.ifEmpty { ALL_SOURCES.toSet() }
        parseSourceOrder(candOrderRaw)
            .filter { it in eff }
            .mapNotNull { s -> allSourceLabels.firstOrNull { it.first == s.name } }
    }
    LaunchedEffect(source, searchEnabledList) {
        val eff = searchEnabledList.ifEmpty { ALL_SOURCES.toSet() }
        val cur = runCatching { Source.valueOf(source) }.getOrDefault(Source.KUWO)
        if (cur !in eff) source = if (Source.KUWO in eff) "KUWO" else eff.first().name
    }
    var typeTab by remember { mutableIntStateOf(0) } // 0 songs, 1 artists, 2 playlists, 3 albums
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SongItem>>(emptyList()) }
    var artists by remember { mutableStateOf<List<ArtistInfo>>(emptyList()) }
    var playlists by remember { mutableStateOf<List<PlaylistInfo>>(emptyList()) }
    var albums by remember { mutableStateOf<List<AlbumInfo>>(emptyList()) }
    var continuation by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var infoSongItem by remember { mutableStateOf<SongItem?>(null) }
    val scope = rememberCoroutineScope()
    val history by vm.db.miscDao().observeSearchHistory().collectAsState(initial = emptyList())
    val dedupedHistory = remember(history) { history.distinctBy { it.query } }
    val pauseHistory by Prefs.flow(ctx, Settings.PauseSearchHistory, false).collectAsState(initial = false)
    val autoLoadMoreSearch by Prefs.flow(ctx, Settings.AutoLoadMore, true).collectAsState(initial = true)
    val fallbackHotWords = remember(ctx) {
        ctx.resources.getStringArray(com.github.nothing3963.music.R.array.default_hot_words).toList()
    }
    val hotWords by produceState<List<String>>(emptyList()) {
        value = try {
            val w = vm.hotWords()
            if (w.isNotEmpty()) w else fallbackHotWords
        } catch (e: Exception) { fallbackHotWords }
    }

    fun doSearch(q: String, reset: Boolean) {
        if (q.isBlank()) return
        scope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) {
                loading = true; error = null
                if (reset) { page = 0; continuation = null; results = emptyList(); artists = emptyList(); playlists = emptyList(); albums = emptyList() }
            }
            try {
                val srcEnum = try { Source.valueOf(source) } catch (e: Exception) { Source.KUWO }
                when (typeTab) {
                    1 -> {
                        val r = vm.searchArtists(srcEnum, q, 0)
                        withContext(Dispatchers.Main) { artists = r }
                    }
                    2 -> {
                        val r = vm.searchPlaylists(srcEnum, q, 0)
                        withContext(Dispatchers.Main) { playlists = r }
                    }
                    3 -> {
                        val r = vm.searchAlbums(srcEnum, q, 0)
                        withContext(Dispatchers.Main) { albums = r }
                    }
                    else -> {
                        if (srcEnum == Source.YOUTUBE) {
                            val (r, cont) = vm.searchSongs(srcEnum, q, 0, if (reset) null else continuation)
                            withContext(Dispatchers.Main) {
                                results = if (reset) r else results + r
                                continuation = cont
                            }
                        } else {
                            val p = if (reset) 0 else page + 1
                            val r = vm.searchSongs(srcEnum, q, p).first
                            withContext(Dispatchers.Main) {
                                results = if (reset) r else results + r
                                page = p
                                continuation = if (r.size >= 20) "more" else null
                            }
                        }
                    }
                }
                if (!pauseHistory) {
                    try { vm.recordSearchHistory(q) } catch (_: Exception) { }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "search failed source=%s type=%d q=%s", source, typeTab, q)
                withContext(Dispatchers.Main) { error = e.message ?: "搜索失败" }
            }
            withContext(Dispatchers.Main) { loading = false }
        }
    }

    LaunchedEffect(query, source) {
        if (query.length >= 2) {
            delay(350)
            suggestions = try {
                vm.suggestionsFor(try { Source.valueOf(source) } catch (e: Exception) { Source.KUWO }, query)
            } catch (e: Exception) { emptyList() }.take(8)
        } else suggestions = emptyList()
    }
    LaunchedEffect(source) {
        val caps = try { vm.sourceCapabilities(Source.valueOf(source)) } catch (e: Exception) { emptySet() }
        val allowed = listOfNotNull(
            0,
            1.takeIf { Capability.ARTISTS in caps },
            2.takeIf { Capability.PLAYLISTS in caps },
            3.takeIf { Capability.ALBUMS in caps }
        )
        if (typeTab !in allowed) typeTab = 0
    }
    LaunchedEffect(source, typeTab) {
        if (submitted.isNotBlank()) doSearch(submitted, true)
    }

    Column(Modifier.fillMaxSize()) {
        if (submitted.isBlank()) {
            Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, stringResource(com.github.nothing3963.music.R.string.back)) }
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(com.github.nothing3963.music.R.string.search_hint)) },
                    singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unfocusedIndicatorColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    trailingIcon = {
                        IconButton(onClick = { submitted = query; doSearch(query, true) }) { Icon(Icons.Filled.Search, stringResource(com.github.nothing3963.music.R.string.search)) }
                    }
                )
            }
            if (query.isNotBlank() && suggestions.isNotEmpty()) {
                LazyColumn {
                    items(suggestions) { s ->
                        Row(Modifier.fillMaxWidth().clickable { query = s; submitted = s; doSearch(s, true) }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.width(12.dp))
                            Text(s, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else if (query.isBlank()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                    dedupedHistory.forEach { h ->
                        Row(
                            Modifier.fillMaxWidth().clickable { query = h.query; submitted = h.query; doSearch(h.query, true) }.padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(h.query, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = { scope.launch(Dispatchers.IO) { vm.db.miscDao().deleteSearchHistory(h.query) } }) {
                                Icon(Icons.Filled.Close, stringResource(com.github.nothing3963.music.R.string.delete), Modifier.size(20.dp))
                            }
                            Icon(Icons.Filled.ArrowOutward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (dedupedHistory.isNotEmpty()) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.trending_searches), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp))
                    FlowRow(
                        Modifier.padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        hotWords.take(24).forEach { w ->
                            Surface(onClick = { query = w; submitted = w; doSearch(w, true) }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                                Text(w, Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                            }
                        }
                    }
                }
            } else {
                Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Search, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(com.github.nothing3963.music.R.string.no_results))
                    }
                }
            }
        } else {
            Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { submitted = "" }) { Icon(Icons.Filled.ArrowBack, stringResource(com.github.nothing3963.music.R.string.back)) }
                    Text(submitted, Modifier.weight(1f).clickable { submitted = "" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    IconButton(onClick = { doSearch(submitted, true) }) { Icon(Icons.Filled.Search, stringResource(com.github.nothing3963.music.R.string.search)) }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val caps = try { vm.sourceCapabilities(Source.valueOf(source)) } catch (e: Exception) { emptySet() }
                val typeDefs = listOf(0 to stringResource(com.github.nothing3963.music.R.string.songs), 1 to stringResource(com.github.nothing3963.music.R.string.artists), 2 to stringResource(com.github.nothing3963.music.R.string.playlists), 3 to stringResource(com.github.nothing3963.music.R.string.albums)).filter { (idx, _) ->
                    when (idx) {
                        1 -> Capability.ARTISTS in caps
                        2 -> Capability.PLAYLISTS in caps
                        3 -> Capability.ALBUMS in caps
                        else -> true
                    }
                }
                typeDefs.forEach { (idx, t) ->
                    FilterChip(selected = typeTab == idx, onClick = { typeTab = idx }, label = { Text(t) })
                }
                Spacer(Modifier.width(16.dp))
                SourcePicker(source, effectiveSearchLabels) { v -> source = v; scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.SearchSource, v) } }
            }
            val allEmpty = results.isEmpty() && artists.isEmpty() && playlists.isEmpty() && albums.isEmpty()
            if (loading && allEmpty) {
                LoadingBox(null) {}
            } else if (error != null && allEmpty) {
                LoadingBox(error) { doSearch(submitted, true) }
            } else when (typeTab) {
                1 -> {
                    if (artists.isEmpty() && !loading) EmptySearchResult()
                    else LazyColumn(Modifier.fillMaxSize()) {
                        items(artists) { a ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    when (source) {
                                        "KUWO" -> onOpen(Route.KuwoArtist(a.id, a.name))
                                        "KUGOU" -> onOpen(Route.KugouArtist(a.name))
                                        "QQ" -> onOpen(Route.QqArtist(a.id, a.name))
                                        "NETEASE" -> onOpen(Route.NetEaseArtist(a.id, a.name))
                                        else -> onOpen(Route.Artist(a.id, a.name))
                                    }
                                }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(52.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                    Text(a.name.firstOrNull()?.toString() ?: "?", fontWeight = FontWeight.Bold)
                                    if (!a.thumbnailUrl.isNullOrBlank()) AsyncImage(model = a.thumbnailUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(a.songCountText ?: stringResource(com.github.nothing3963.music.R.string.artists), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                2 -> {
                    val recs by produceState<List<PlaylistInfo>>(emptyList(), source) {
                        value = if (source == "NETEASE") try { vm.recommendedPlaylists(Source.NETEASE) } catch (e: Exception) { emptyList() } else emptyList()
                    }
                    if (playlists.isEmpty() && !loading && recs.isEmpty()) EmptySearchResult()
                    else LazyColumn(Modifier.fillMaxSize()) {
                        if (recs.isNotEmpty()) {
                            item {
                                Text("热门歌单", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                            }
                            items(recs.take(5)) { p ->
                                PlaylistSearchRow(p, source, onOpen)
                            }
                            item { HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                            if (playlists.isNotEmpty()) {
                                item {
                                    Text("搜索结果", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                }
                            }
                        }
                        items(playlists) { p ->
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
                    }
                }
                3 -> {
                    if (albums.isEmpty() && !loading) EmptySearchResult()
                    else LazyColumn(Modifier.fillMaxSize()) {
                        items(albums) { a ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    when (source) {
                                        "QQ" -> onOpen(Route.QqAlbum(a.id, a.title))
                                        "NETEASE" -> onOpen(Route.NetEaseAlbum(a.id, a.title))
                                        else -> onOpen(Route.Album(a.id, a.title))
                                    }
                                }.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(model = a.thumbnailUrl, contentDescription = null, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(a.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    Text(a.year?.toString() ?: stringResource(com.github.nothing3963.music.R.string.albums), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                else -> {
                    LaunchedEffect(results.size, continuation, autoLoadMoreSearch) {
                        if (autoLoadMoreSearch && continuation != null && !loading && submitted.isNotBlank()) doSearch(submitted, false)
                    }
                    if (results.isEmpty() && !loading) EmptySearchResult()
                    else Column(Modifier.fillMaxSize()) {
                        if (results.isNotEmpty()) {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                                ListActionRow(results, submitted, vm, controller) { onPlayList(results, 0) }
                            }
                        }
                        LazyColumn(Modifier.weight(1f)) {
                            itemsIndexed(results) { i, item ->
                                OrigSongRow(
                                    item, vm, controller, SongRowVariant.Menu, SUB_SEARCH,
                                    onClick = {
                                        val mid = item.mediaId()
                                        if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                                    },
                                    onOpen = onOpen,
                                    selected = selectedKey == item.mediaId(),
                                    showPlayMenuItem = true
                                )
                            }
                        }
                        if (continuation != null) {
                            TextButton(onClick = { doSearch(submitted, false) }, modifier = Modifier.padding(12.dp)) {
                                Text(if (loading) "加载中…" else stringResource(com.github.nothing3963.music.R.string.load_more))
                            }
                        }
                    }
                }
            }
        }
    }
    val infoTarget = infoSongItem
    if (infoTarget != null) {
        SongInfoDialog(vm, infoTarget) { infoSongItem = null }
    }
}

@Composable
internal fun EmptySearchResult() {
    Box(Modifier.fillMaxSize().padding(top = 0.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Search, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(com.github.nothing3963.music.R.string.no_results), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
