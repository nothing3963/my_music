package com.github.nothing3963.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.KuwoTagGroup
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.DEFAULT_CATEGORIES_ENABLED_SOURCES
import com.github.nothing3963.music.network.DEFAULT_RANKINGS_ENABLED_SOURCES
import com.github.nothing3963.music.network.RECOMMENDATION_CAPABLE_SOURCES
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.recommendedPlaylists
import com.github.nothing3963.music.vm.sourceCapabilities
import com.github.nothing3963.music.vm.tagGroups
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import android.content.Context
import androidx.compose.runtime.MutableState
import com.github.nothing3963.music.R
import com.github.nothing3963.music.models.AlbumRef
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onPlay: (SongItem) -> Unit, onPlayList: (List<SongItem>, Int) -> Unit, controller: MediaController?, pageMemory: PageSelectionMemory? = null) {
    var reload by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val gridSize by Prefs.flow(ctx, Settings.GridCellSize, "MEDIUM").collectAsState(initial = "MEDIUM")
    val adaptive = LocalWindowAdaptive.current
    val gridColumns = adaptive.gridColumns(gridColumnsFor(gridSize))
    val autoLoadMore by Prefs.flow(ctx, Settings.AutoLoadMore, true).collectAsState(initial = true)
    val scope = rememberCoroutineScope()
    // 推荐歌单音源: "..." 菜单切换（能力 RECOMMENDED + 设置开关双门）；无可选源时隐藏菜单。
    val recEnabledRaw by Prefs.flow(ctx, Settings.SourceRecommendationsEnabled, formatSources(RECOMMENDATION_CAPABLE_SOURCES)).collectAsState(initial = formatSources(RECOMMENDATION_CAPABLE_SOURCES))
    val globalEnabledRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(ALL_SOURCES.toSet())).collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    val effectiveGlobal = if (sourcesMasterOn) parseSourceSet(globalEnabledRaw, ALL_SOURCES.toSet()) else emptySet()
    val recEnabled = parseSourceSet(recEnabledRaw, RECOMMENDATION_CAPABLE_SOURCES)
        .intersect(effectiveGlobal)
    val recSources = remember(recEnabled) {
        // Capabilities are empty while a source is unloaded, so a disabled
        // source drops out here even before its pref toggle lands.
        ALL_SOURCES.filter { Capability.RECOMMENDED in vm.sourceCapabilities(it) && it in recEnabled }
    }
    // 选中源写入偏好（与搜索源同一模式），设置页可改、重启后保留。
    val prefRecSource by Prefs.flow(ctx, Settings.RecommendedSource, "").collectAsState(initial = "")
    var recSourceState by remember(prefRecSource) { mutableStateOf<Source?>(runCatching { Source.valueOf(prefRecSource) }.getOrNull()) }
    val selectedRecSource = recSourceState
    val recSource: Source? = if (selectedRecSource != null && selectedRecSource in recSources) {
        selectedRecSource
    } else {
        recSources.firstOrNull()
    }
    // 榜单 / 分类歌单 音源（独立于推荐歌单，各页签自带 SourcePicker）:
    val rankingsEnabledRaw by Prefs.flow(ctx, Settings.SourceRankingsEnabled, formatSources(DEFAULT_RANKINGS_ENABLED_SOURCES)).collectAsState(initial = formatSources(DEFAULT_RANKINGS_ENABLED_SOURCES))
    val categoriesEnabledRaw by Prefs.flow(ctx, Settings.SourceCategoriesEnabled, formatSources(DEFAULT_CATEGORIES_ENABLED_SOURCES)).collectAsState(initial = formatSources(DEFAULT_CATEGORIES_ENABLED_SOURCES))
    val rankingsOn = parseSourceSet(rankingsEnabledRaw, DEFAULT_RANKINGS_ENABLED_SOURCES)
        .intersect(effectiveGlobal)
    val categoriesOn = parseSourceSet(categoriesEnabledRaw, DEFAULT_CATEGORIES_ENABLED_SOURCES)
        .intersect(effectiveGlobal)
    val rankingSources = remember(rankingsOn) {
        ALL_SOURCES.filter { Capability.RANKINGS in vm.sourceCapabilities(it) && it in rankingsOn }
    }
    val categorySources = remember(categoriesOn) {
        ALL_SOURCES.filter { Capability.CATEGORIES in vm.sourceCapabilities(it) && it in categoriesOn }
    }
    val prefRankingSource by Prefs.flow(ctx, Settings.RankingSource, "").collectAsState(initial = "")
    val prefCategorySource by Prefs.flow(ctx, Settings.CategorySource, "").collectAsState(initial = "")
    var rankingSourceState by remember(prefRankingSource) { mutableStateOf<Source?>(runCatching { Source.valueOf(prefRankingSource) }.getOrNull()) }
    var categorySourceState by remember(prefCategorySource) { mutableStateOf<Source?>(runCatching { Source.valueOf(prefCategorySource) }.getOrNull()) }
    val rankingSource: Source? = if (rankingSourceState != null && rankingSourceState in rankingSources) rankingSourceState else rankingSources.firstOrNull()
    val categorySource: Source? = if (categorySourceState != null && categorySourceState in categorySources) categorySourceState else categorySources.firstOrNull()
    // 页签选中的分页在内存中保留（切底部页签重组后不丢失）。
    val localHomePage = rememberSaveable { mutableIntStateOf(0) }
    var homePage by (pageMemory?.homePage ?: localHomePage)
    // 0 推荐歌单 / 1 分类榜单 / 2 分类歌单；当前页签无可用音源时回落到首个可用页签。
    val effectiveHomePage = when {
        homePage == 0 && recSources.isEmpty() -> if (rankingSources.isNotEmpty()) 1 else 2
        homePage == 1 && rankingSources.isEmpty() -> if (categorySources.isNotEmpty()) 2 else 0
        homePage == 2 && categorySources.isEmpty() -> if (rankingSources.isNotEmpty()) 1 else 0
        else -> homePage
    }
    // 推荐歌单: 最新/最热 toggle + paging (pn=1, rn=99 per page).
    val localOrder = remember { mutableStateOf("new") }
    var order by (pageMemory?.recommendedOrder ?: localOrder)
    var recItems by remember { mutableStateOf<List<PlaylistInfo>?>(null) }
    var recPage by remember(order, reload, recSource) { mutableIntStateOf(1) }
    var recHasMore by remember(order, reload, recSource) { mutableStateOf(true) }
    var recLoading by remember(order, reload, recSource) { mutableStateOf(false) }
    LaunchedEffect(order, reload, recSource) {
        val src = recSource
        if (src == null) {
            recItems = emptyList()
            recLoading = false
        } else {
            recLoading = true
            try {
                val fresh = vm.recommendedPlaylists(src, 1, order)
                recItems = fresh
                recPage = 1
                recHasMore = fresh.size >= 99
                if (order == "new" && fresh.isNotEmpty()) withContext(Dispatchers.IO) { saveHomeCache(ctx, recommended = fresh) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                Timber.e(e, "recommended failed")
                if (recItems == null) recItems = emptyList()
            }
            recLoading = false
        }
    }
    fun loadMoreRec() {
        val src = recSource ?: return
        if (recLoading || !recHasMore) return
        recLoading = true
        scope.launch(Dispatchers.IO) {
            try {
                val more = vm.recommendedPlaylists(src, recPage + 1, order)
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
    val homeTabs = listOfNotNull(
        0.takeIf { recSources.isNotEmpty() }?.let { 0 to stringResource(R.string.home_recommended_tab) },
        1.takeIf { rankingSources.isNotEmpty() }?.let { 1 to stringResource(R.string.home_rankings_tab) },
        2.takeIf { categorySources.isNotEmpty() }?.let { 2 to stringResource(R.string.home_categories_tab) }
    )
    // Landscape short windows: optionally pin the home controls (search,
    // sub-tabs, source pickers, order toggle, category chips) into a fixed
    // left sidebar so the grid gets the scarce height. TOP keeps the
    // classic stacked layout.
    val homeSidebarMode by Prefs.flow(ctx, Settings.HomeLandscapeSidebar, "TOP").collectAsState(initial = "TOP")
    // Wide landscape (tablet rotation or landscape phone): gate on width,
    // not just short height — a ~800dp-tall tablet in landscape could never
    // satisfy lowHeight, so LEFT mode was dead there. The sidebar helps
    // whenever controls would otherwise eat the scarce vertical stack.
    val useHomeSidebar = adaptive.wide && adaptive.isLandscape && homeSidebarMode == "LEFT"
    // LEFT sidebar mode keeps the base wide-window column count (no extra
    // column); only the TOP phone-landscape layout below gets +1.
    val effGridColumns = gridColumns
    // Phone landscape with the controls on top (TOP mode, wide but not
    // expanded): one extra column in the shared recommended / rankings /
    // categories grids (e.g. SMALL cells go 5 -> 6). Portrait, expanded
    // (tablet) widths and LEFT sidebar mode keep their existing counts.
    val topGridColumns = if (!useHomeSidebar && adaptive.isLandscape && adaptive.wide && !adaptive.expanded) gridColumns + 1 else gridColumns
    // Category selection + groups hoisted for the sidebar (shared with
    // CategoryContent through CategoryHoistedState; pageMemory is the
    // cross-tab memory, these states just mirror it while the sidebar shows).
    val catSelGroup = remember { mutableIntStateOf(-1) }
    val catSelTagId = remember { mutableStateOf<String?>(null) }
    val catSelTagName = remember { mutableStateOf("") }
    val catGroupsState = remember { mutableStateOf<List<KuwoTagGroup>?>(null) }
    val catHoisted = remember(categorySource) {
        CategoryHoistedState(
            selGroup = catSelGroup,
            selTagId = catSelTagId,
            selTagName = catSelTagName,
            groupsState = catGroupsState,
        )
    }
    LaunchedEffect(categorySource, useHomeSidebar) {
        if (useHomeSidebar && categorySource != null) {
            val saved = pageMemory?.categoryBySource?.get(categorySource)
            catSelGroup.intValue = saved?.group ?: -1
            catSelTagId.value = saved?.tagId
            catSelTagName.value = saved?.tagName ?: ""
            catGroupsState.value = try { vm.tagGroups(categorySource) } catch (e: Exception) { emptyList() }
        }
    }
    val catEffGroup = run {
        val gs = catGroupsState.value
        if (catSelGroup.intValue < 0) (gs?.indexOfFirst { it.name == "主题" }?.takeIf { it >= 0 } ?: 0) else catSelGroup.intValue
    }
    LaunchedEffect(catGroupsState.value, catEffGroup, categorySource) {
        val g = catGroupsState.value?.getOrNull(catEffGroup)
        if (catSelTagId.value == null && g != null) {
            g.tags.firstOrNull()?.let { catSelTagId.value = it.id; catSelTagName.value = it.title }
        }
        if (categorySource != null) {
            pageMemory?.categoryBySource?.set(categorySource, CategorySelection(catSelGroup.intValue, catSelTagId.value, catSelTagName.value))
        }
    }
    if (useHomeSidebar) {
        // Landscape (short window): controls move into a fixed left
        // sidebar so the scarce height goes to the playlist grid.
        Row(Modifier.fillMaxSize()) {
            HomeSidebarControls(
                effectiveHomePage = effectiveHomePage,
                homeTabs = homeTabs,
                onSelectTab = { homePage = it },
                onSearch = { onOpen(Route.SearchPage) },
                recSource = recSource,
                recSources = recSources,
                onRecSource = { v ->
                    recSourceState = runCatching { Source.valueOf(v) }.getOrNull()
                    scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.RecommendedSource, v) }
                },
                rankingSource = rankingSource,
                rankingSources = rankingSources,
                onRankingSource = { v ->
                    rankingSourceState = runCatching { Source.valueOf(v) }.getOrNull()
                    scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.RankingSource, v) }
                },
                categorySource = categorySource,
                categorySources = categorySources,
                onCategorySource = { v ->
                    categorySourceState = runCatching { Source.valueOf(v) }.getOrNull()
                    scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.CategorySource, v) }
                },
                order = order,
                onOrderChange = { order = it },
                catGroups = catGroupsState.value,
                catEffGroup = catEffGroup,
                catSelTagId = catSelTagId.value,
                onCatGroup = { idx, g ->
                    catSelGroup.intValue = idx
                    g.tags.firstOrNull()?.let { catSelTagId.value = it.id; catSelTagName.value = it.title }
                },
                onCatTag = { id, name -> catSelTagId.value = id; catSelTagName.value = name },
            )
            VerticalDivider(Modifier.fillMaxHeight())
            Box(Modifier.weight(1f)) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    homeTabItems(
                        vm = vm,
                        effectiveHomePage = effectiveHomePage,
                        rankingSource = rankingSource,
                        categorySource = categorySource,
                        gridColumns = effGridColumns,
                        onOpen = onOpen,
                        pageMemory = pageMemory,
                        controlsInSidebar = true,
                        catHoisted = catHoisted,
                        order = order,
                        onOrderChange = { order = it },
                        recItems = recItems,
                        recLoading = recLoading,
                        recHasMore = recHasMore,
                        autoLoadMore = autoLoadMore,
                        showOrderToggle = true,
                        onRetry = { reload++ },
                        onLoadMore = { loadMoreRec() },
                    )
                }
            }
        }
    } else {
        CenteredMaxWidth(adaptive.contentMaxWidth) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                // Landscape TOP mode: the search pill shares the capsule-tab
                // row (first, half the width) instead of taking its own row,
                // reclaiming vertical space on short screens. Portrait
                // keeps the full-width search row on top.
                if (!adaptive.isLandscape) {
                    item { SearchBarPill(onClick = { onOpen(Route.SearchPage) }) }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (adaptive.isLandscape) 2.dp else 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (adaptive.isLandscape) 4.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (adaptive.isLandscape) {
                            SearchBarPill(
                                onClick = { onOpen(Route.SearchPage) },
                                modifier = Modifier.weight(1f),
                                horizontalPadding = 0.dp
                            )
                        }
                        PillTabBar(
                            tabs = homeTabs.map { (page, label) -> page.toString() to label },
                            selectedKey = effectiveHomePage.toString(),
                            tabIcons = mapOf(
                                "0" to Icons.Filled.AutoAwesome,
                                "1" to Icons.Filled.Leaderboard,
                                "2" to Icons.Filled.Category
                            ),
                            modifier = Modifier.weight(1f),
                            compact = adaptive.isLandscape
                        ) { key -> homePage = key.toInt() }
                        when (effectiveHomePage) {
                            0 -> if (recSource != null && recSources.size > 1) {
                                SourcePicker(
                                    source = recSource.name,
                                    labels = recSources.map { it.storedId to sourceLabel(it) },
                                    showSourceName = false,
                                    compact = true
                                ) { v ->
                                    recSourceState = runCatching { Source.valueOf(v) }.getOrNull()
                                    scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.RecommendedSource, v) }
                                }
                            }
                            1 -> if (rankingSource != null && rankingSources.size > 1) {
                                SourcePicker(
                                    source = rankingSource.name,
                                    labels = rankingSources.map { it.storedId to sourceLabel(it) },
                                    showSourceName = false,
                                    compact = true
                                ) { v ->
                                    rankingSourceState = runCatching { Source.valueOf(v) }.getOrNull()
                                    scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.RankingSource, v) }
                                }
                            }
                            2 -> if (categorySource != null && categorySources.size > 1) {
                                SourcePicker(
                                    source = categorySource.name,
                                    labels = categorySources.map { it.storedId to sourceLabel(it) },
                                    showSourceName = false,
                                    compact = true
                                ) { v ->
                                    categorySourceState = runCatching { Source.valueOf(v) }.getOrNull()
                                    scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.CategorySource, v) }
                                }
                            }
                        }
                    }
                }
                homeTabItems(
                    vm = vm,
                    effectiveHomePage = effectiveHomePage,
                    rankingSource = rankingSource,
                    categorySource = categorySource,
                    gridColumns = topGridColumns,
                    onOpen = onOpen,
                    pageMemory = pageMemory,
                    controlsInSidebar = false,
                    catHoisted = null,
                    order = order,
                    onOrderChange = { order = it },
                    recItems = recItems,
                    recLoading = recLoading,
                    recHasMore = recHasMore,
                    autoLoadMore = autoLoadMore,
                    showOrderToggle = true,
                    onRetry = { reload++ },
                    onLoadMore = { loadMoreRec() },
                )
            }
        }
    }
}

/** Landscape home sidebar: search pill and sub-tabs in the scrollable upper
 * column; the per-tab source picker is pinned at the bottom (see
 * Settings.HomeLandscapeSidebar = LEFT). The recommended order toggle lives
 * in the right pane's "推荐歌单" header row (showOrderToggle), not here. */
@Composable
private fun HomeSidebarControls(
    effectiveHomePage: Int,
    homeTabs: List<Pair<Int, String>>,
    onSelectTab: (Int) -> Unit,
    onSearch: () -> Unit,
    recSource: Source?,
    recSources: List<Source>,
    onRecSource: (String) -> Unit,
    rankingSource: Source?,
    rankingSources: List<Source>,
    onRankingSource: (String) -> Unit,
    categorySource: Source?,
    categorySources: List<Source>,
    onCategorySource: (String) -> Unit,
    order: String,
    onOrderChange: (String) -> Unit,
    catGroups: List<KuwoTagGroup>?,
    catEffGroup: Int,
    catSelTagId: String?,
    onCatGroup: (Int, KuwoTagGroup) -> Unit,
    onCatTag: (String, String) -> Unit,
) {
    Column(Modifier.width(280.dp).fillMaxHeight()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
        SearchBarPill(onClick = onSearch, modifier = Modifier.fillMaxWidth(), horizontalPadding = 0.dp)
        homeTabs.forEach { (page, label) ->
            val sel = page == effectiveHomePage
            val icon = when (page) {
                0 -> Icons.Filled.AutoAwesome
                1 -> Icons.Filled.Leaderboard
                else -> Icons.Filled.Category
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = CapsuleControlHeight).clip(RoundedCornerShape(12.dp))
                    .background(if (sel) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                    .clickable { onSelectTab(page) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    icon, null,
                    tint = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    color = if (sel) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        if (effectiveHomePage == 2) {
            CategoryControls(
                groups = catGroups,
                effGroup = catEffGroup,
                selTagId = catSelTagId,
                onGroup = onCatGroup,
                onTag = onCatTag,
            )
        }
        }
        // Source picker pinned at the bottom of the sidebar (landscape):
        // always visible without scrolling, like the search-page 换源栏.
        HorizontalDivider(Modifier.padding(horizontal = 12.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pinnedSource = when (effectiveHomePage) {
                0 -> recSource to recSources
                1 -> rankingSource to rankingSources
                else -> categorySource to categorySources
            }
            val pinned = pinnedSource.first
            val pinnedLabels = pinnedSource.second
            if (pinned != null && pinnedLabels.size > 1) {
                Text(sourceLabel(pinned), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SourcePicker(
                    source = pinned.name,
                    labels = pinnedLabels.map { it.storedId to sourceLabel(it) },
                    showSourceName = false,
                    compact = true,
                ) { v ->
                    when (effectiveHomePage) {
                        0 -> onRecSource(v)
                        1 -> onRankingSource(v)
                        else -> onCategorySource(v)
                    }
                }
            }
        }
    }
}

/** Home sub-tab bodies (rankings / categories / recommended grid), shared
 * by the top-controls layout and the landscape sidebar layout. */
private fun LazyListScope.homeTabItems(
    vm: AppViewModel,
    effectiveHomePage: Int,
    rankingSource: Source?,
    categorySource: Source?,
    gridColumns: Int,
    onOpen: (Route) -> Unit,
    pageMemory: PageSelectionMemory?,
    controlsInSidebar: Boolean,
    catHoisted: CategoryHoistedState?,
    order: String,
    onOrderChange: (String) -> Unit,
    recItems: List<PlaylistInfo>?,
    recLoading: Boolean,
    recHasMore: Boolean,
    autoLoadMore: Boolean,
    showOrderToggle: Boolean,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
) {
    when (effectiveHomePage) {
        1 -> {
            val src = rankingSource
            if (src != null) item { RankingContent(vm, src, true, gridColumns, onOpen) }
            else item {
                Text(
                    stringResource(R.string.categories_all_off_hint),
                    Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        2 -> {
            val src = categorySource
            if (src != null) item {
                CategoryContent(vm, src, true, gridColumns, onOpen, pageMemory, controlsInSidebar = controlsInSidebar, hoistedState = catHoisted)
            }
            else item {
                Text(
                    stringResource(R.string.categories_all_off_hint),
                    Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else -> {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.recommended_playlists), style = MaterialTheme.typography.titleLarge)
                    }
                    if (showOrderToggle) {
                        // Match the generic capsule controls (PillTabBar /
                        // search pill): outer bar is CapsuleControlHeight,
                        // inner selected segment is 4dp shorter with a
                        // 2dp inset, so the toggle lines up with them.
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Row(
                                Modifier.heightIn(min = CapsuleControlHeight).padding(2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                listOf("new" to stringResource(R.string.newest), "hot" to stringResource(R.string.hottest)).forEach { (ord, label) ->
                                    val sel = order == ord
                                    Box(
                                        Modifier.heightIn(min = CapsuleControlHeight - 4.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                                            .clickable { onOrderChange(ord) }
                                            .padding(horizontal = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(label, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                                    }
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
                        TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                    }
                }
            } else {
                val chunks = recs.chunked(gridColumns)
                itemsIndexed(chunks) { ci, chunk ->
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        chunk.forEach { p ->
                            PlaylistGridCard(p, Modifier.weight(1f)) {
                                onOpen(
                                    Route.SourcePlaylist(p.source, p.id, p.title)
                                )
                            }
                        }
                        repeat(gridColumns - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                    if (ci == chunks.lastIndex) {
                        LaunchedEffect(recs.size, autoLoadMore) { if (autoLoadMore && recHasMore && !recLoading) onLoadMore() }
                    }
                }
                if (!autoLoadMore && recHasMore && !recLoading) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                            TextButton(onClick = onLoadMore) { Text(stringResource(R.string.load_more)) }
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
}

@Composable
internal fun ShortcutCard(icon: ImageVector, label: String, bg: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(bg).clickable { onClick() }) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.align(Alignment.TopEnd).padding(10.dp).size(26.dp))
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
    }
}


@Composable
internal fun PlaylistSearchRow(p: PlaylistInfo, onOpen: (Route) -> Unit) {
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
            val sub = listOfNotNull(p.author, if (p.songCount > 0) stringResource(R.string.song_count_unit, p.songCount) else null).joinToString(" • ")
            if (sub.isNotBlank()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun sourceLabels(): List<Pair<String, String>> {
    val tag = LocalConfiguration.current.locales[0]?.toLanguageTag()
    return SourceClients.localizedNamePairs(tag)
}

/** Current UI language tag for plugin display-name lookup. */
@Composable
internal fun currentSourceTag(): String? = LocalConfiguration.current.locales[0]?.toLanguageTag()

/** Localized display name of a source kind, read from its plugin descriptor. */
@Composable
internal fun sourceLabel(source: Source): String {
    val tag = LocalConfiguration.current.locales[0]?.toLanguageTag()
    return SourceClients.localizedNameOf(source.storedId, tag) ?: source.storedId
}

/** Localized label of a stored source name (e.g. Playlist.originSource), null when blank/unknown. */
@Composable
internal fun sourceLabelOf(name: String?): String? {
    if (name.isNullOrBlank()) return null
    val tag = LocalConfiguration.current.locales[0]?.toLanguageTag()
    return SourceClients.localizedNameOf(name, tag) ?: name
}

/** Localized display name of a source kind for a given tag (non-composable helper). */
internal fun sourceLabelFor(source: Source, languageTag: String?): String =
    SourceClients.localizedNameOf(source.storedId, languageTag) ?: source.storedId

/** Localized label of a stored source id for a given tag (non-composable helper). */
internal fun sourceLabelOfFor(name: String?, languageTag: String?): String? {
    if (name.isNullOrBlank()) return null
    return SourceClients.localizedNameOf(name, languageTag) ?: name
}

/** "..." menu to switch source (instead of a flat chip row); source name shown only when showSourceName.
 *  [compact] shrinks the trigger to a 32dp button so the switch-source row stays
 *  pill-height instead of the default 48dp IconButton height. */
@Composable
internal fun SourcePicker(source: String, labels: List<Pair<String, String>>? = null, showSourceName: Boolean = true, compact: Boolean = false, onSelect: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val effLabels = labels ?: sourceLabels()
    Box {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showSourceName) {
                Text(effLabels.firstOrNull { it.first == source }?.second ?: source, style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (compact) {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.MoreVert, stringResource(R.string.switch_source), Modifier.size(20.dp))
                }
            } else {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.switch_source)) }
            }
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
    val rankings: List<PlaylistInfo> = emptyList(),
    val recommended: List<PlaylistInfo> = emptyList()
)

internal fun homeCacheFile(ctx: Context) = File(ctx.filesDir, "home_cache.json")

internal fun loadHomeCache(ctx: Context): HomeCache? {
    return try {
        val f = homeCacheFile(ctx)
        if (!f.exists()) return null
        val root = JSONObject(f.readText())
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
                        artists = com.github.nothing3963.music.db.artistRefsFrom(o.optString("artist")),
                        album = o.optString("album").takeIf { it.isNotBlank() }?.let {
                            AlbumRef(null, it)
                        },
                        thumbnailUrl = o.optString("thumb").takeIf { it.isNotBlank() },
                        source = try {
                            Source.valueOf(o.optString("source", "YOUTUBE"))
                        } catch (e: Exception) { Source.YOUTUBE },
                        artistText = com.github.nothing3963.music.db.normalizeArtistText(o.optString("artist")).takeIf { it.isNotBlank() }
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
        HomeCache(playlists("rankings"), playlists("recommended"))
            .takeIf { it.rankings.isNotEmpty() || it.recommended.isNotEmpty() }
    } catch (e: Exception) {
        null
    }
}

internal fun saveHomeCache(
    ctx: Context,
    rankings: List<PlaylistInfo>? = null,
    recommended: List<PlaylistInfo>? = null
) {
    try {
        val existing = loadHomeCache(ctx)
        val root = JSONObject()
        fun playlistsJson(list: List<PlaylistInfo>): JSONArray {
            val arr = JSONArray()
            list.forEach { pl ->
                val o = JSONObject()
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
        root.put("rankings", playlistsJson(rankings ?: existing?.rankings ?: emptyList()))
        root.put("recommended", playlistsJson(recommended ?: existing?.recommended ?: emptyList()))
        homeCacheFile(ctx).writeText(root.toString())
    } catch (e: Exception) {
        // cache write is best-effort
    }
}
