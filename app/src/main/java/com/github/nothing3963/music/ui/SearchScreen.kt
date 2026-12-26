package com.github.nothing3963.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowOutward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.github.nothing3963.music.vm.isSourceLoaded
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
import com.github.nothing3963.music.R

@Composable
fun SearchScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onPlayList: (List<SongItem>, Int) -> Unit, controller: MediaController?, onBack: () -> Unit, pageMemory: PageSelectionMemory? = null) {
    val ctx = LocalContext.current
    val prefSource by Prefs.flow(ctx, Settings.SearchSource, "KUWO").collectAsState(initial = "KUWO")
    var source by remember(prefSource) { mutableStateOf(prefSource) }
    val searchEnabledRaw by Prefs.flow(ctx, Settings.SourceSearchEnabled, formatSources(ALL_SOURCES.toSet()))
        .collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val globalEnabledRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(ALL_SOURCES.toSet()))
        .collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    val searchEnabledList = remember(searchEnabledRaw, globalEnabledRaw, sourcesMasterOn) {
        parseSourceSet(searchEnabledRaw, ALL_SOURCES.toSet()) intersect
            (if (sourcesMasterOn) parseSourceSet(globalEnabledRaw, ALL_SOURCES.toSet()) else emptySet())
    }
    val candOrderRaw by Prefs.flow(ctx, Settings.SourceCandidateOrder, formatSources(DEFAULT_CANDIDATE_ORDER))
        .collectAsState(initial = formatSources(DEFAULT_CANDIDATE_ORDER))
    val sourceTag = currentSourceTag()
    val effectiveSearchLabels = remember(searchEnabledList, candOrderRaw, sourceTag) {
        // Search source menu follows the playback-candidate priority order.
        // Disabled/unloaded sources are never switch targets; no fallback to
        // ALL_SOURCES (an empty set just hides the picker).
        parseSourceOrder(candOrderRaw)
            .filter { it in searchEnabledList && vm.isSourceLoaded(it) }
            .map { s -> s.storedId to sourceLabelFor(s, sourceTag) }
    }
    LaunchedEffect(source, searchEnabledList) {
        val eff = searchEnabledList.filter { vm.isSourceLoaded(it) }
        val enabled = searchEnabledList
        val cur = runCatching { Source.valueOf(source) }.getOrDefault(Source.KUWO)
        if (cur !in enabled) {
            source = when {
                Source.KUWO in eff -> "KUWO"
                eff.isNotEmpty() -> eff.first().name
                enabled.isNotEmpty() -> enabled.first().name
                else -> source
            }
        }
    }
    // Selected sub-tab lives in MainScreen's PageSelectionMemory so it
    // survives leaving/re-entering this page; local state is the fallback.
    val localTypeTab = remember { mutableIntStateOf(0) }
    var typeTab by (pageMemory?.searchTypeTab ?: localTypeTab) // 0 songs, 1 artists, 2 playlists, 3 albums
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
        ctx.resources.getStringArray(R.array.default_hot_words).toList()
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

    val adaptive = LocalWindowAdaptive.current
    val searchCols = adaptive.songListColumns
    // Wide windows (landscape phone / tablet): filters on the left, results
    // on the right, so the list keeps the full height instead of being
    // squeezed under the header rows. Narrow windows keep the phone layout.
    val twoPane = adaptive.wide
    val searchCaps = try { vm.sourceCapabilities(Source.valueOf(source)) } catch (e: Exception) { emptySet() }
    val typeDefs = listOf(
        0 to stringResource(R.string.songs),
        1 to stringResource(R.string.artists),
        2 to stringResource(R.string.playlists),
        3 to stringResource(R.string.albums)
    ).filter { (idx, _) ->
        when (idx) {
            1 -> Capability.ARTISTS in searchCaps
            2 -> Capability.PLAYLISTS in searchCaps
            3 -> Capability.ALBUMS in searchCaps
            else -> true
        }
    }
    val typeTabIcons: Map<Int, androidx.compose.ui.graphics.vector.ImageVector> = mapOf(
        0 to Icons.Filled.MusicNote,
        1 to Icons.Filled.Person,
        2 to Icons.Filled.QueueMusic,
        3 to Icons.Filled.Album
    )
    val queryPill: @Composable (Modifier) -> Unit = { mod ->
        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant, modifier = mod) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { submitted = "" }) { Icon(Icons.Filled.ArrowBack, stringResource(R.string.back)) }
                Text(submitted, Modifier.weight(1f).clickable { submitted = "" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                IconButton(onClick = { doSearch(submitted, true) }) { Icon(Icons.Filled.Search, stringResource(R.string.search)) }
            }
        }
    }
    val songRowContent: @Composable (SongItem) -> Unit = { item ->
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
    // Result lists shared by the narrow and two-pane layouts. [cols] is the
    // list column count (1 in the right pane so rows keep their full
    // height); [showActions] keeps play-all/load-more inside the list on
    // narrow windows, while the two-pane layout moves them to the left pane.
    val resultsContent: @Composable (Modifier, Int, Boolean) -> Unit = { mod, cols, showActions ->
        val allEmpty = results.isEmpty() && artists.isEmpty() && playlists.isEmpty() && albums.isEmpty()
        if (loading && allEmpty) {
            LoadingBox(null) {}
        } else if (error != null && allEmpty) {
            LoadingBox(error) { doSearch(submitted, true) }
        } else when (typeTab) {
            1 -> {
                if (artists.isEmpty() && !loading) EmptySearchResult()
                else AdaptiveItemsColumn(artists, cols, mod, key = { it.id }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            val src = runCatching { Source.valueOf(source) }.getOrDefault(Source.YOUTUBE)
                            onOpen(Route.OnlineArtist(src, a.id, a.name, a.thumbnailUrl, a.songCount))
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
                            Text(a.songCountText ?: stringResource(R.string.artists), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            2 -> {
                val recs by produceState<List<PlaylistInfo>>(emptyList(), source) {
                    value = if (source == "NETEASE") try { vm.recommendedPlaylists(Source.NETEASE) } catch (e: Exception) { emptyList() } else emptyList()
                }
                if (playlists.isEmpty() && !loading && recs.isEmpty()) EmptySearchResult()
                else LazyColumn(mod) {
                    if (recs.isNotEmpty()) {
                        item {
                            Text("热门歌单", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                        }
                        items(recs.take(5)) { p ->
                            PlaylistSearchRow(p, onOpen)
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
                                onOpen(Route.SourcePlaylist(p.source, p.id, p.title))
                            }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(model = p.thumbnailUrl, contentDescription = null, modifier = Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                val sub = p.author?.takeIf { it.isNotBlank() }
                                    ?: if (p.songCount > 0) stringResource(R.string.song_count_unit, p.songCount) else ""
                                if (sub.isNotBlank()) {
                                    Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            3 -> {
                if (albums.isEmpty() && !loading) EmptySearchResult()
                else AdaptiveItemsColumn(albums, cols, mod, key = { it.id }) { a ->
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
                            Text(a.year?.toString() ?: stringResource(R.string.albums), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            else -> {
                LaunchedEffect(results.size, continuation, autoLoadMoreSearch) {
                    if (autoLoadMoreSearch && continuation != null && !loading && submitted.isNotBlank()) doSearch(submitted, false)
                }
                if (results.isEmpty() && !loading) EmptySearchResult()
                else if (showActions) Column(mod) {
                    if (results.isNotEmpty()) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            ListActionRow(
                                results, submitted, vm, controller,
                                onPlayAll = { full -> onPlayList(full, 0) },
                                onLoadMore = if (continuation != null) ({ doSearch(submitted, false) }) else null,
                                loadingMore = loading
                            )
                        }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        items(results, key = { it.mediaId() }) { item ->
                            songRowContent(item)
                        }
                    }
                } else LazyColumn(mod) {
                    items(results, key = { it.mediaId() }) { item ->
                        songRowContent(item)
                    }
                }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (submitted.isBlank()) {
            CenteredMaxWidth(adaptive.contentMaxWidth, Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, stringResource(R.string.back)) }
                        TextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(stringResource(R.string.search_hint)) },
                            singleLine = true,
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unfocusedIndicatorColor = MaterialTheme.colorScheme.surfaceVariant
                            ),
                            trailingIcon = {
                                IconButton(onClick = { submitted = query; doSearch(query, true) }) { Icon(Icons.Filled.Search, stringResource(R.string.search)) }
                            }
                        )
                    }
                    // Tighter rows so history lists stay scannable: smaller
                    // text + less vertical padding than the default song rows.
                    val compactRows = adaptive.lowHeight
                    val rowPadV = if (compactRows) 2.dp else 6.dp
                    val rowTextStyle = MaterialTheme.typography.bodyMedium
                    if (query.isNotBlank() && suggestions.isNotEmpty()) {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                            items(suggestions) { s ->
                                Row(Modifier.fillMaxWidth().clickable { query = s; submitted = s; doSearch(s, true) }.padding(horizontal = 20.dp, vertical = rowPadV), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Search, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.width(12.dp))
                                    Text(s, style = rowTextStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    } else if (query.isBlank()) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                            dedupedHistory.forEach { h ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { query = h.query; submitted = h.query; doSearch(h.query, true) }.padding(horizontal = 20.dp, vertical = rowPadV),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(h.query, Modifier.weight(1f), style = rowTextStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    IconButton(modifier = Modifier.size(32.dp), onClick = { scope.launch(Dispatchers.IO) { vm.db.miscDao().deleteSearchHistory(h.query) } }) {
                                        Icon(Icons.Filled.Close, stringResource(R.string.delete), Modifier.size(16.dp))
                                    }
                                    Icon(Icons.Filled.ArrowOutward, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (dedupedHistory.isNotEmpty()) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                            Text(stringResource(R.string.trending_searches), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp, if (compactRows) 8.dp else 16.dp, 16.dp, 8.dp))
                            FlowRow(
                                Modifier.padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                hotWords.take(24).forEach { w ->
                                    Surface(onClick = { query = w; submitted = w; doSearch(w, true) }, shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Box(Modifier.heightIn(min = CapsuleControlHeight).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                                            Text(w)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.Search, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(12.dp))
                                Text(stringResource(R.string.no_results))
                            }
                        }
                    }
                }
            }
        } else if (!twoPane) {
            CenteredMaxWidth(adaptive.contentMaxWidth, Modifier.weight(1f)) {
                Column(Modifier.fillMaxSize()) {
                    queryPill(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PillTabBar(
                            tabs = typeDefs.map { (idx, label) -> idx.toString() to label },
                            selectedKey = typeTab.toString(),
                            modifier = Modifier.weight(1f)
                        ) { key -> typeTab = key.toInt() }
                        if (effectiveSearchLabels.isNotEmpty()) {
                            SourcePicker(source, effectiveSearchLabels, showSourceName = false, compact = true) { v ->
                                source = v
                                scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.SearchSource, v) }
                            }
                        }
                    }
                    resultsContent(Modifier.weight(1f), searchCols, true)
                }
            }
        } else {
            // Wide/landscape two-pane: left pane takes 35% of the width
            // (tabs + source + play-all), right pane the remaining 65%.
            // Low-height landscape windows compress paddings so the whole
            // left column stays visible above the mini player.
            val compactPane = adaptive.lowHeight
            val padH = if (compactPane) 8.dp else 12.dp
            val padV = if (compactPane) 4.dp else 8.dp
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(0.35f).fillMaxHeight()) {
                    // Scrollable upper pane: on short landscape heights the
                    // search pill and tabs scroll instead of squeezing the
                    // switch-source row pinned at the bottom of the pane.
                    Column(
                        Modifier.weight(1f).fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 4.dp)
                    ) {
                    queryPill(Modifier.fillMaxWidth().padding(horizontal = padH, vertical = padV))
                    Column(
                        Modifier.padding(horizontal = padH, vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compactPane) 2.dp else 3.dp)
                    ) {
                        typeDefs.forEach { (idx, label) ->
                            val sel = typeTab == idx
                            Surface(
                                onClick = { typeTab = idx },
                                shape = RoundedCornerShape(12.dp),
                                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = if (compactPane) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val icon = typeTabIcons[idx]
                                    if (icon != null) {
                                        Icon(icon, null, Modifier.size(20.dp), tint = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                        Spacer(Modifier.width(10.dp))
                                    }
                                    Text(label, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.weight(1f))
                                    if (sel) Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
                                }
                            }
                        }
                    }
                    }
                    // Play-all / load-more live at the top of the right-hand
                    // results pane (showActions below, same as the narrow
                    // layout). Pinning them here instead let the scrollable
                    // upper pane consume the full height on short landscape
                    // windows, crushing the action row out of sight — with
                    // four tabs (e.g. QQ) it vanished entirely.
                    // The switch-source row stays pinned at the bottom of
                    // the left pane (landscape): visible without scrolling,
                    // clear of the mini player above it.
                    HorizontalDivider(Modifier.padding(horizontal = padH, vertical = padV))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = padH, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(stringResource(R.string.switch_source), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (effectiveSearchLabels.isNotEmpty()) {
                            SourcePicker(source, effectiveSearchLabels, showSourceName = true, compact = true) { v ->
                                source = v
                                scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.SearchSource, v) }
                            }
                        }
                    }
                }
                VerticalDivider(Modifier.fillMaxHeight())
                Box(Modifier.weight(0.65f).fillMaxHeight()) {
                    resultsContent(Modifier.fillMaxSize(), 1, true)
                }
            }
        }
    }
    val infoTarget = infoSongItem
    if (infoTarget != null) {
        SongInfoDialog(vm, infoTarget, { infoSongItem = null }, onOpen)
    }
}

@Composable
internal fun EmptySearchResult() {
    Box(Modifier.fillMaxSize().padding(top = 0.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Search, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Text(stringResource(R.string.no_results), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
