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
        ranks.chunked(gridColumns).forEach { chunk ->
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                chunk.forEach { r ->
                    PlaylistGridCard(r, Modifier.weight(1f)) {
                        onOpen(Route.Ranking(r.source, r.id, r.title, r.thumbnailUrl))
                    }
                }
                repeat(gridColumns - chunk.size) { Spacer(Modifier.weight(1f)) }
            }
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
) {
    val groups by produceState<List<KuwoTagGroup>?>(null, source, enabled) {
        value = if (!enabled) emptyList() else try { vm.tagGroups(source) } catch (e: Exception) { emptyList() }
    }
    // Group/tag selection is remembered per source in PageSelectionMemory,
    // so leaving and re-entering this page keeps the previous chips.
    val savedCat = pageMemory?.categoryBySource?.get(source)
    var selGroup by remember(source) { mutableIntStateOf(savedCat?.group ?: -1) }
    var selTagId by remember(source) { mutableStateOf<String?>(savedCat?.tagId) }
    var selTagName by remember(source) { mutableStateOf(savedCat?.tagName ?: "") }
    LaunchedEffect(source, selGroup, selTagId, selTagName) {
        pageMemory?.categoryBySource[source] = CategorySelection(selGroup, selTagId, selTagName)
    }
    val effGroup = if (selGroup < 0) (groups?.indexOfFirst { it.name == "主题" }?.takeIf { it >= 0 } ?: 0) else selGroup
    LaunchedEffect(groups, effGroup, source) {
        val g = groups?.getOrNull(effGroup)
        if (selTagId == null && g != null) {
            g.tags.firstOrNull()?.let { selTagId = it.id; selTagName = it.title }
        }
    }
    val playlists by produceState<List<PlaylistInfo>>(emptyList(), source, selTagId) {
        value = if (selTagId == null) emptyList() else try { vm.categoryPlaylists(source, selTagId!!, 1, 30) } catch (e: Exception) { emptyList() }
    }
    if (!enabled) return
    Column(Modifier.fillMaxWidth()) {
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
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tags = groups?.getOrNull(effGroup)?.tags ?: emptyList()
            items(tags) { t ->
                OrigChip(t.title, selected = selTagId == t.id) {
                    selTagId = t.id; selTagName = t.title
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(selTagName.ifBlank { "全部" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("${playlists.size}个歌单", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (playlists.isEmpty()) {
            Text("暂无歌单", Modifier.padding(horizontal = 16.dp))
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                playlists.chunked(gridColumns).forEach { chunk ->
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        chunk.forEach { p ->
                            PlaylistGridCard(p, Modifier.weight(1f)) {
                                onOpen(Route.SourcePlaylist(p.source, p.id, p.title))
                            }
                        }
                        repeat(gridColumns - chunk.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}
