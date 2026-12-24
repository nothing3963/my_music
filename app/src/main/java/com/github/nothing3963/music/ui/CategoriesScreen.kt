package com.github.nothing3963.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.categoryPlaylists
import com.github.nothing3963.music.vm.rankingList
import com.github.nothing3963.music.vm.tagGroups
import com.github.nothing3963.music.models.KuwoTagGroup

@Composable
internal fun RankingContent(
    vm: AppViewModel,
    source: Source,
    enabled: Boolean,
    gridColumns: Int,
    onOpen: (Route) -> Unit,
) {
    val cols = gridColumns // caller (Home) already applies the wide-window scaling
    val rankings by produceState<List<PlaylistInfo>?>(null, source, enabled) {
        value = if (!enabled) emptyList() else try { vm.rankingList(source) } catch (e: Exception) { emptyList() }
    }
    if (!enabled) return
    val ranks = rankings
    if (ranks == null) {
        Text("加载中…", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        return
    }
    if (ranks.isEmpty()) {
        Text("暂无榜单", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ranks.chunked(cols).forEach { chunk ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                chunk.forEach { r ->
                    PlaylistGridCard(r, Modifier.weight(1f)) {
                        onOpen(Route.Ranking(r.source, r.id, r.title, r.thumbnailUrl))
                    }
                }
                repeat(cols - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Category pickers (group/tag rows) extracted so the landscape home
 * sidebar can host them while the playlist grid stays in the content pane. */
@Composable
internal fun CategoryControls(
    groups: List<KuwoTagGroup>?,
    effGroup: Int,
    selTagId: String?,
    onGroup: (Int, KuwoTagGroup) -> Unit,
    onTag: (String, String) -> Unit,
) {
    val compactRows = LocalWindowAdaptive.current.lowHeight
    LazyRow(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = if (compactRows) 2.dp else 4.dp, bottom = 1.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (groups == null) {
            item { Text("加载中…", style = MaterialTheme.typography.bodySmall) }
        } else {
            itemsIndexed(groups) { idx, g ->
                OrigChip(g.name, selected = effGroup == idx) { onGroup(idx, g) }
            }
        }
    }
    LazyRow(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 1.dp, bottom = if (compactRows) 1.dp else 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val tags = groups?.getOrNull(effGroup)?.tags ?: emptyList()
        items(tags) { t ->
            OrigChip(t.title, selected = selTagId == t.id) { onTag(t.id, t.title) }
        }
    }
}

@Composable
internal fun CategoryContent(
    vm: AppViewModel,
    source: Source,
    enabled: Boolean,
    gridColumns: Int,
    onOpen: (Route) -> Unit,
    pageMemory: PageSelectionMemory? = null,
    controlsInSidebar: Boolean = false,
    hoistedState: CategoryHoistedState? = null,
) {
    val cols = gridColumns // caller (Home) already applies the wide-window scaling
    val groups by produceState<List<KuwoTagGroup>?>(null, source, enabled) {
        value = if (!enabled) emptyList() else try { vm.tagGroups(source) } catch (e: Exception) { emptyList() }
    }
    // Group/tag selection is remembered per source in PageSelectionMemory,
    // so leaving and re-entering this page keeps the previous chips. The
    // landscape home sidebar drives the same state through hoistedState:
    // HomeScreen owns the groups/selection states, CategoryContent renders
    // only the result grid, and the sidebar hosts CategoryControls.
    val hoisted = hoistedState
    val savedCat = pageMemory?.categoryBySource?.get(source)
    // Hold the MutableState objects themselves (not `by` delegates, which
    // surface as plain values) so the hoisted and local paths share code.
    val localSelGroupState = remember(source) { mutableIntStateOf(savedCat?.group ?: -1) }
    val localSelTagIdState = remember(source) { mutableStateOf<String?>(savedCat?.tagId) }
    val localSelTagNameState = remember(source) { mutableStateOf(savedCat?.tagName ?: "") }
    val selGroupState: MutableIntState = if (hoisted != null) hoisted.selGroup else localSelGroupState
    val selTagIdState: MutableState<String?> = if (hoisted != null) hoisted.selTagId else localSelTagIdState
    val selTagNameState: MutableState<String> = if (hoisted != null) hoisted.selTagName else localSelTagNameState
    val localSelGroup = localSelGroupState.intValue
    val localSelTagId = localSelTagIdState.value
    val localSelTagName = localSelTagNameState.value
    if (hoisted != null) {
        LaunchedEffect(source, hoisted) {
            val saved = pageMemory?.categoryBySource?.get(source)
            hoisted.selGroup.intValue = saved?.group ?: -1
            hoisted.selTagId.value = saved?.tagId
            hoisted.selTagName.value = saved?.tagName ?: ""
        }
        val hoistedGroupsState = hoisted.groupsState
        if (hoistedGroupsState != null) {
            val hoistedGroups = hoistedGroupsState.value
            if (hoistedGroups != null) {
                val effGroupH = if (hoisted.selGroup.intValue < 0) (hoistedGroups.indexOfFirst { it.name == "主题" }?.takeIf { it >= 0 } ?: 0) else hoisted.selGroup.intValue
                LaunchedEffect(hoistedGroups, effGroupH, source) {
                    val g = hoistedGroups.getOrNull(effGroupH)
                    if (hoisted.selTagId.value == null && g != null) {
                        g.tags.firstOrNull()?.let { hoisted.selTagId.value = it.id; hoisted.selTagName.value = it.title }
                    }
                }
                LaunchedEffect(source, hoisted.selGroup.intValue, hoisted.selTagId.value, hoisted.selTagName.value) {
                    pageMemory?.categoryBySource[source] = CategorySelection(hoisted.selGroup.intValue, hoisted.selTagId.value, hoisted.selTagName.value)
                }
            }
        }
    } else {
        LaunchedEffect(source, localSelGroup, localSelTagId, localSelTagName) {
            pageMemory?.categoryBySource[source] = CategorySelection(localSelGroup, localSelTagId, localSelTagName)
        }
        LaunchedEffect(groups, source) {
            val effGroupL = if (localSelGroup < 0) (groups?.indexOfFirst { it.name == "主题" }?.takeIf { it >= 0 } ?: 0) else localSelGroup
            val g = groups?.getOrNull(effGroupL)
            if (localSelTagId == null && g != null) {
                g.tags.firstOrNull()?.let { localSelTagIdState.value = it.id; localSelTagNameState.value = it.title }
            }
        }
    }
    val selGroup = selGroupState.intValue
    val selTagId = selTagIdState.value
    val selTagName = selTagNameState.value
    val effGroup = if (selGroup < 0) (groups?.indexOfFirst { it.name == "主题" }?.takeIf { it >= 0 } ?: 0) else selGroup
    val playlists by produceState<List<PlaylistInfo>>(emptyList(), source, selTagId) {
        value = if (selTagId == null) emptyList() else try { vm.categoryPlaylists(source, selTagId!!, 1, 30) } catch (e: Exception) { emptyList() }
    }
    if (!enabled) return
    CategoryContentBody(
        groups = groups, effGroup = effGroup, selTagId = selTagId, selTagName = selTagName,
        playlists = playlists, cols = cols, onOpen = onOpen,
        controlsInSidebar = controlsInSidebar,
        onGroup = { idx, g -> selGroupState.intValue = idx; g.tags.firstOrNull()?.let { selTagIdState.value = it.id; selTagNameState.value = it.title } },
        onTag = { id, name -> selTagIdState.value = id; selTagNameState.value = name },
    )
}

/** State bundle handed from HomeScreen (landscape sidebar) into
 * CategoryContent so the sidebar chips and the result grid share one
 * source of truth. All fields are plain provisional states; HomeScreen
 * creates them with remember (and remembers them across recompositions
 * for the life of HomeScreen, which outlives the home tab itself). Using
 * MutableIntState keeps the intValue accessors that delegated state uses. */
internal class CategoryHoistedState(
    val selGroup: MutableIntState,
    val selTagId: MutableState<String?>,
    val selTagName: MutableState<String>,
    /** Groups loaded by HomeScreen; when null CategoryContent loads its own. */
    val groupsState: MutableState<List<KuwoTagGroup>?>? = null,
)

/** Shared body: renders [CategoryControls] inline (top mode) or only the
 * result grid (sidebar mode, controls hosted by the home sidebar).
 * Hoisted state lets HomeScreen drive the controls from its sidebar. */
@Composable
internal fun CategoryContentBody(
    groups: List<KuwoTagGroup>?,
    effGroup: Int,
    selTagId: String?,
    selTagName: String,
    playlists: List<PlaylistInfo>,
    cols: Int,
    onOpen: (Route) -> Unit,
    controlsInSidebar: Boolean,
    onGroup: (Int, KuwoTagGroup) -> Unit,
    onTag: (String, String) -> Unit,
) {
    val compactRows = LocalWindowAdaptive.current.lowHeight
    Column(Modifier.fillMaxWidth()) {
        if (!controlsInSidebar) {
            CategoryControls(groups = groups, effGroup = effGroup,
                selTagId = selTagId, onGroup = onGroup, onTag = onTag)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = if (compactRows) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selTagName.ifBlank { "全部" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("${playlists.size}个歌单", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (playlists.isEmpty()) {
            Text("暂无歌单", Modifier.padding(horizontal = 16.dp))
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                playlists.chunked(cols).forEach { chunk ->
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        chunk.forEach { p ->
                            PlaylistGridCard(p, Modifier.weight(1f)) {
                                onOpen(Route.SourcePlaylist(p.source, p.id, p.title))
                            }
                        }
                        repeat(cols - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
