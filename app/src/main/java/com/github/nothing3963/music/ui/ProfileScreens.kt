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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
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
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.historyWithTime
import com.github.nothing3963.music.vm.localSongs
import com.github.nothing3963.music.vm.removeArtistFromBlacklist
import com.github.nothing3963.music.vm.removeArtistHistory
import com.github.nothing3963.music.vm.removeHistory
import com.github.nothing3963.music.vm.statsArtists
import com.github.nothing3963.music.vm.statsSongs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onSelectTab: (Int) -> Unit, onOpenSongsTab: (SongsTab) -> Unit = { onSelectTab(1) }) {
    val ctx = LocalContext.current
    val appIcon by Prefs.flow(ctx, Settings.AppIcon, "DEFAULT").collectAsState(initial = "DEFAULT")
    val likedCount by vm.db.songDao().observeLiked().collectAsState(initial = emptyList())
    val playlistCount by vm.db.playlistDao().observeAll().collectAsState(initial = emptyList())
    val localCount by produceState(0) {
        value = try { if (hasAudioPermission(ctx)) vm.localSongs().size else 0 } catch (e: Exception) { 0 }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Surface(
                shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    AsyncImage(
                        model = when (appIcon.uppercase()) {
                            "TEAL" -> com.github.nothing3963.music.R.mipmap.ic_launcher_teal
                            "WHITE" -> com.github.nothing3963.music.R.drawable.icon_preview_white
                            "PURPLE" -> com.github.nothing3963.music.R.mipmap.ic_launcher_purple
                            "BLUE" -> com.github.nothing3963.music.R.mipmap.ic_launcher_blue
                            "CREAM" -> com.github.nothing3963.music.R.mipmap.ic_launcher_cream
                            else -> com.github.nothing3963.music.R.mipmap.ic_launcher
                        }, contentDescription = null,
                        modifier = Modifier.size(88.dp).clip(CircleShape).background(Color(0xFFBFD9F2)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.app_name), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text("何时葡萄先熟透，你要静候再静候", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(18.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ProfileStat(localCount.toString(), stringResource(com.github.nothing3963.music.R.string.local), Modifier.weight(1f)) { onOpen(Route.LocalSongs) }
                        VerticalDivider(Modifier.height(36.dp))
                        ProfileStat(likedCount.size.toString(), "收藏", Modifier.weight(1f)) { onOpenSongsTab(SongsTab.LIKED) }
                        VerticalDivider(Modifier.height(36.dp))
                        ProfileStat(playlistCount.size.toString(), stringResource(com.github.nothing3963.music.R.string.playlists), Modifier.weight(1f)) { onOpenSongsTab(SongsTab.PLAYLISTS) }
                    }
                }
            }
        }
        item { ProfileNavRow(Icons.Filled.Palette, stringResource(com.github.nothing3963.music.R.string.appearance_page)) { onOpen(Route.SettingsPage("appearance")) } }
        item { ProfileNavRow(Icons.Filled.PlayArrow, stringResource(com.github.nothing3963.music.R.string.player_audio_title)) { onOpen(Route.SettingsPage("player")) } }
        item { ProfileNavRow(Icons.Filled.List, stringResource(com.github.nothing3963.music.R.string.storage_title)) { onOpen(Route.SettingsPage("storage")) } }
        item { ProfileNavRow(Icons.Filled.Shield, stringResource(com.github.nothing3963.music.R.string.privacy_page)) { onOpen(Route.SettingsPage("privacy")) } }
        item { ProfileNavRow(Icons.Filled.MusicNote, stringResource(com.github.nothing3963.music.R.string.sources)) { onOpen(Route.SettingsPage("sources")) } }
        item {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("⚠", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.width(8.dp))
                        Text("重要声明", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("本软件仅供个人学习研究使用，不得用于任何商业用途。请勿传播本软件，使用本软件产生的任何后果由使用者自行承担。", style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun HistoryScreen(vm: AppViewModel, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onBack: () -> Unit) {
    var filtering by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    var removedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var infoSongItem by remember { mutableStateOf<SongItem?>(null) }
    val history by produceState<List<Triple<SongItem, Long, Int>>>(emptyList()) {
        value = try { vm.historyWithTime(200) } catch (e: Exception) { emptyList() }
    }
    val filtered = (if (filter.isBlank()) history else history.filter {
        it.first.title.contains(filter, ignoreCase = true) || artistTextOf(it.first).contains(filter, ignoreCase = true)
    }).filter { com.github.nothing3963.music.db.dbKeyOf(it.first) !in removedKeys }
    val grouped = filtered.groupBy { dayLabel(it.second) }
    val allSongs = filtered.map { it.first }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, stringResource(com.github.nothing3963.music.R.string.back)) }
                Text(stringResource(com.github.nothing3963.music.R.string.history), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { filtering = !filtering }) { Icon(Icons.Filled.Search, stringResource(com.github.nothing3963.music.R.string.search)) }
            }
            if (filtering) {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text(stringResource(com.github.nothing3963.music.R.string.search_history_hint)) }, singleLine = true, shape = RoundedCornerShape(28.dp)
                )
            }
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                grouped.forEach { (day, entries) ->
                    item {
                        Text(day, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                    }
                    itemsIndexed(entries) { _, (item, _, count) ->
                        val idx = allSongs.indexOf(item)
                        OrigSongRow(
                            item, vm, controller, SongRowVariant.Menu, SUB_PLAY_COUNT,
                            onClick = {
                                val mid = item.mediaId()
                                if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                            },
                            onOpen = {}, playCount = count, inLibrary = true,
                            selected = selectedKey == item.mediaId(),
                            showPlayMenuItem = true,
                            onLibraryRemoved = { removedKeys += com.github.nothing3963.music.db.dbKeyOf(item) },
                            onRemoveRecord = {
                                removedKeys += com.github.nothing3963.music.db.dbKeyOf(item)
                                scope.launch(Dispatchers.IO) { vm.removeHistory(com.github.nothing3963.music.db.dbKeyOf(item)) }
                            }
                        )
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(top = 96.dp), contentAlignment = Alignment.Center) {
                            Text(stringResource(com.github.nothing3963.music.R.string.history_empty_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (allSongs.isNotEmpty()) {
            androidx.compose.material3.FloatingActionButton(
                onClick = { onPlayList(allSongs.shuffled(), 0) },
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Filled.Shuffle, stringResource(com.github.nothing3963.music.R.string.shuffle_play), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val infoTarget = infoSongItem
        if (infoTarget != null) {
            SongInfoDialog(vm, infoTarget) { infoSongItem = null }
        }
    }
}

@Composable
fun ArtistBlacklistScreen(vm: AppViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val allArtists by vm.db.artistDao().observeAll().collectAsState(initial = emptyList())
    val names = allArtists.filter { it.blacklisted }.map { it.name }.sorted()
    Column(Modifier.fillMaxSize()) {
        OrigTopBar(stringResource(com.github.nothing3963.music.R.string.artist_blacklist), onBack)
        if (names.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(com.github.nothing3963.music.R.string.artist_blacklist_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(names) { name ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                            Text(name.firstOrNull()?.toString() ?: "?", fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            scope.launch(Dispatchers.IO) { vm.removeArtistFromBlacklist(name) }
                        }) { Icon(Icons.Filled.Close, stringResource(com.github.nothing3963.music.R.string.remove_from_blacklist)) }
                    }
                }
            }
        }
    }
}

@Composable
fun StatsScreen(vm: AppViewModel, controller: MediaController?, onBack: () -> Unit, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    var days by remember { mutableIntStateOf(7) }
    val scope = rememberCoroutineScope()
    var removedSongKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var removedArtistKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var infoSongItem by remember { mutableStateOf<SongItem?>(null) }
    val songs by produceState<List<SongItem>>(emptyList(), days) {
        value = try { vm.statsSongs(days) } catch (e: Exception) { emptyList() }
    }
    val artists by produceState<List<Pair<com.github.nothing3963.music.db.entities.Artist, Long>>>(emptyList(), days) {
        value = try { vm.statsArtists(days) } catch (e: Exception) { emptyList() }
    }
    Column(Modifier.fillMaxSize()) {
        OrigTopBar(stringResource(com.github.nothing3963.music.R.string.stats), onBack)
        val rangeWeek1 = stringResource(com.github.nothing3963.music.R.string.stats_range_week_1)
        val rangeMonth1 = stringResource(com.github.nothing3963.music.R.string.stats_range_month_1)
        val rangeMonths3 = stringResource(com.github.nothing3963.music.R.string.stats_range_months_3)
        val rangeMonths6 = stringResource(com.github.nothing3963.music.R.string.stats_range_months_6)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(7 to rangeWeek1, 30 to rangeMonth1, 90 to rangeMonths3, 180 to rangeMonths6)) { (d, label) ->
                FilterChip(selected = days == d, onClick = { days = d }, label = { Text(label) })
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item { Text(stringResource(com.github.nothing3963.music.R.string.most_played_songs), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) }
            if (songs.isEmpty()) item { Text(stringResource(com.github.nothing3963.music.R.string.stats_empty), Modifier.padding(horizontal = 16.dp)) }
            val visibleSongs = songs.filterNot { com.github.nothing3963.music.db.dbKeyOf(it) in removedSongKeys }
            itemsIndexed(visibleSongs) { i, item ->
                OrigSongRow(
                    item, vm, controller, SongRowVariant.Menu, SUB_DURATION,
                    onClick = {
                        val mid = item.mediaId()
                        if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                    },
                    onOpen = onOpen, inLibrary = true,
                    selected = selectedKey == item.mediaId(),
                    showPlayMenuItem = true,
                    onLibraryRemoved = { removedSongKeys += com.github.nothing3963.music.db.dbKeyOf(item) },
                    onRemoveRecord = {
                        removedSongKeys += com.github.nothing3963.music.db.dbKeyOf(item)
                        scope.launch(Dispatchers.IO) { vm.removeHistory(com.github.nothing3963.music.db.dbKeyOf(item)) }
                    }
                )
            }
            item {
                Text(stringResource(com.github.nothing3963.music.R.string.most_played_artists), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp))
            }
            val visibleArtists = artists.filterNot { it.first.id in removedArtistKeys }
            items(visibleArtists) { (artist, count) ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        val picked = com.github.nothing3963.music.db.pickSourceArtistId(artist.sourceIds, DEFAULT_CANDIDATE_ORDER)
                        when (picked?.first) {
                            Source.YOUTUBE -> onOpen(Route.Artist(picked.second, artist.name))
                            Source.QQ -> onOpen(Route.QqArtist(picked.second, artist.name))
                            Source.NETEASE -> onOpen(Route.NetEaseArtist(picked.second, artist.name))
                            Source.KUGOU -> onOpen(Route.KugouArtist(artist.name))
                            Source.KUWO -> onOpen(Route.KuwoArtist(picked.second, artist.name))
                            else -> {}
                        }
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                        Text(artist.name.firstOrNull()?.toString() ?: "?", fontWeight = FontWeight.Bold)
                        if (!artist.thumbnailUrl.isNullOrBlank()) AsyncImage(model = artist.thumbnailUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(artist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text(fmtDuration(count / 1000).ifBlank { "$count" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    var menuOpen by remember(artist.id) { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, stringResource(com.github.nothing3963.music.R.string.remove_record)) }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.remove_record)) }, onClick = {
                                menuOpen = false
                                removedArtistKeys += artist.id
                                scope.launch(Dispatchers.IO) { vm.removeArtistHistory(artist.name) }
                            })
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    val infoTarget = infoSongItem
    if (infoTarget != null) {
        SongInfoDialog(vm, infoTarget) { infoSongItem = null }
    }
}
