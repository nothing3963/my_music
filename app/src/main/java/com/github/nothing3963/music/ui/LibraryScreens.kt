package com.github.nothing3963.music.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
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
import com.github.nothing3963.music.vm.createPlaylist
import com.github.nothing3963.music.vm.deleteLocalFile
import com.github.nothing3963.music.vm.importPlaylistByUrl
import com.github.nothing3963.music.vm.importableSources
import com.github.nothing3963.music.vm.localFileMeta
import com.github.nothing3963.music.vm.localSongs
import com.github.nothing3963.music.vm.renamePlaylist
import com.github.nothing3963.music.vm.saveSongs
import com.github.nothing3963.music.vm.syncPlaylist
import com.github.nothing3963.music.vm.withArtistNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.github.nothing3963.music.db.entities.Playlist as DbPlaylist
import com.github.nothing3963.music.db.entities.Song as DbSong

@Composable
fun SongsScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onPlayList: (List<SongItem>, Int) -> Unit, controller: MediaController?, tabSeed: Int = 0, tabTarget: SongsTab = SongsTab.LIBRARY) {
    val ctx = LocalContext.current
    val songsTabOrderRaw by Prefs.flow(ctx, Settings.SongsTabOrder, DEFAULT_SONGS_TAB_ORDER_VALUE).collectAsState(initial = DEFAULT_SONGS_TAB_ORDER_VALUE)
    val orderedTabs = remember(songsTabOrderRaw) { parseSongsTabOrder(songsTabOrderRaw) }
    var selectedTab by remember { mutableStateOf<SongsTab?>(null) }
    val tab = selectedTab ?: orderedTabs.first()
    LaunchedEffect(tabSeed) { if (tabSeed > 0) selectedTab = tabTarget }
    var sortDesc by remember { mutableStateOf(true) }
    val allSongs by vm.db.songDao().observeAll().collectAsState(initial = emptyList())
    val likedSongs by vm.db.songDao().observeLiked().collectAsState(initial = emptyList())
    val downloads by vm.db.miscDao().observeDownloads().collectAsState(initial = emptyList())
    val artists by vm.db.artistDao().observeAll().collectAsState(initial = emptyList())
    val albums by vm.db.albumDao().observeAll().collectAsState(initial = emptyList())
    val downloadedSongs = produceState<List<DbSong>>(emptyList(), downloads, allSongs) {
        val ids = downloads.map { it.songId }.toSet()
        value = allSongs.filter { it.id in ids }
    }
    fun sortedSongs(list: List<DbSong>): List<SongItem> {
        val sorted = if (sortDesc) list.sortedByDescending { it.createDate } else list.sortedBy { it.createDate }
        return sorted.map { it.toItem() }
    }
    val currentItems: List<SongItem> = when (tab) {
        SongsTab.LIKED -> sortedSongs(likedSongs)
        SongsTab.DOWNLOADS -> downloadedSongs.value.map { it.toItem() }
        else -> sortedSongs(allSongs)
    }
    val saveTitle = when (tab) {
        SongsTab.LIKED -> stringResource(com.github.nothing3963.music.R.string.songs_i_like)
        SongsTab.DOWNLOADS -> stringResource(com.github.nothing3963.music.R.string.downloaded_songs)
        else -> stringResource(com.github.nothing3963.music.R.string.library_songs)
    }
    Column(Modifier.fillMaxSize()) {
        SearchBarPill { onOpen(Route.SearchPage) }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShortcutCard(Icons.Filled.History, stringResource(com.github.nothing3963.music.R.string.history), Color(0xFF7BD3A8), Modifier.weight(1f).height(64.dp)) { onOpen(Route.HistoryPage) }
            ShortcutCard(Icons.Filled.BarChart, stringResource(com.github.nothing3963.music.R.string.stats), Color(0xFFFFB287), Modifier.weight(1f).height(64.dp)) { onOpen(Route.StatsPage) }
            ShortcutCard(Icons.Filled.Folder, stringResource(com.github.nothing3963.music.R.string.local), Color(0xFFF7A8C4), Modifier.weight(1f).height(64.dp)) { onOpen(Route.LocalSongs) }
            ShortcutCard(Icons.Filled.CloudDownload, stringResource(com.github.nothing3963.music.R.string.import_label), Color(0xFF82BFF0), Modifier.weight(1f).height(64.dp)) { onOpen(Route.ImportPlaylist) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(orderedTabs) { _, t ->
                FilterChip(selected = tab == t, onClick = { selectedTab = t }, label = { Text(songsTabLabel(t)) })
            }
        }
        if (tab != SongsTab.PLAYLISTS) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(com.github.nothing3963.music.R.string.date_added), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable { sortDesc = !sortDesc }
            )
            Icon(
                if (sortDesc) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                stringResource(com.github.nothing3963.music.R.string.sort), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { sortDesc = !sortDesc }
            )
            Spacer(Modifier.weight(1f))
            val countText = when (tab) {
                SongsTab.ARTISTS -> "${artists.size} 位歌手"
                SongsTab.ALBUMS -> "${albums.size} 张专辑"
                else -> stringResource(com.github.nothing3963.music.R.string.song_count_unit, currentItems.size)
            }
            Text(countText, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (tab == SongsTab.ARTISTS) {
                var showBlacklistMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showBlacklistMenu = true }) { Icon(Icons.Filled.MoreHoriz, stringResource(com.github.nothing3963.music.R.string.artist_blacklist)) }
                    DropdownMenu(expanded = showBlacklistMenu, onDismissRequest = { showBlacklistMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(com.github.nothing3963.music.R.string.artist_blacklist)) },
                            onClick = {
                                showBlacklistMenu = false
                                onOpen(Route.ArtistBlacklist)
                            }
                        )
                    }
                }
            }
            if ((tab == SongsTab.LIBRARY || tab == SongsTab.LIKED || tab == SongsTab.DOWNLOADS) && currentItems.isNotEmpty()) {
                ListActionsMenu(currentItems, saveTitle, vm, controller, showRefreshAll = true, onPlayAll = { onPlayList(currentItems, 0) })
            }
        }
        }
        when (tab) {
            SongsTab.ARTISTS -> {
                if (artists.isEmpty()) EmptySongsState(stringResource(com.github.nothing3963.music.R.string.artists_empty), bigIcon = Icons.Filled.MusicNote)
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(artists, key = { it.id }) { a ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                val picked = com.github.nothing3963.music.db.pickSourceArtistId(a.sourceIds, DEFAULT_CANDIDATE_ORDER)
                                when (picked?.first) {
                                    Source.YOUTUBE -> onOpen(Route.Artist(picked.second, a.name))
                                    Source.QQ -> onOpen(Route.QqArtist(picked.second, a.name))
                                    Source.NETEASE -> onOpen(Route.NetEaseArtist(picked.second, a.name))
                                    Source.KUGOU -> onOpen(Route.KugouArtist(a.name))
                                    Source.KUWO -> onOpen(Route.KuwoArtist(picked.second, a.name))
                                    else -> {}
                                }
                            }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                Text(a.name.firstOrNull()?.toString() ?: "?", fontWeight = FontWeight.Bold)
                                if (!a.thumbnailUrl.isNullOrBlank()) AsyncImage(model = a.thumbnailUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            SongsTab.ALBUMS -> {
                if (albums.isEmpty()) EmptySongsState(stringResource(com.github.nothing3963.music.R.string.albums_empty), bigIcon = Icons.Filled.MusicNote)
                else LazyColumn(Modifier.fillMaxSize()) {
                    items(albums, key = { it.id }) { a ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (a.id.startsWith("MPRE") || a.id.startsWith("OLAK")) onOpen(Route.Album(a.id, a.title))
                            }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(model = a.thumbnailUrl, contentDescription = null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                            Spacer(Modifier.width(12.dp))
                            Text(a.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            SongsTab.PLAYLISTS -> PlaylistsScreen(vm, onOpen, embedded = true)
            else -> {
                if (currentItems.isEmpty()) {
                    val msg = when (tab) {
                        SongsTab.LIKED -> stringResource(com.github.nothing3963.music.R.string.liked_empty)
                        SongsTab.DOWNLOADS -> stringResource(com.github.nothing3963.music.R.string.downloaded_empty)
                        else -> stringResource(com.github.nothing3963.music.R.string.library_empty)
                    }
                    EmptySongsState(msg, bigIcon = Icons.Filled.MusicNote)
                } else {
                    SongDbList(currentItems, vm, controller, onPlayList, onOpen)
                }
            }
        }
    }
}

@Composable
fun PlaylistsScreen(vm: AppViewModel, onOpen: (Route) -> Unit, embedded: Boolean = false) {
    val ctx = LocalContext.current
    val syncDoneFmt = stringResource(com.github.nothing3963.music.R.string.sync_playlist_done_fmt)
    val syncUpToDate = stringResource(com.github.nothing3963.music.R.string.sync_playlist_up_to_date)
    val syncFailed = stringResource(com.github.nothing3963.music.R.string.sync_playlist_failed)
    var sortDesc by remember { mutableStateOf(true) }
    var grid by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<DbPlaylist?>(null) }
    val scope = rememberCoroutineScope()
    val playlists by vm.db.playlistDao().observeAll().collectAsState(initial = emptyList())
    val sorted = if (sortDesc) playlists.sortedByDescending { it.createDate } else playlists.sortedBy { it.createDate }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!embedded) SearchBarPill { onOpen(Route.SearchPage) }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(com.github.nothing3963.music.R.string.date_added), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium, modifier = Modifier.clickable { sortDesc = !sortDesc })
                Icon(
                    if (sortDesc) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                    stringResource(com.github.nothing3963.music.R.string.sort), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.clickable { sortDesc = !sortDesc }
                )
                Spacer(Modifier.weight(1f))
                Text(stringResource(com.github.nothing3963.music.R.string.playlists_count_fmt, sorted.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                IconButton(onClick = { grid = !grid }) {
                    Icon(if (grid) Icons.Filled.List else Icons.Filled.GridView, stringResource(com.github.nothing3963.music.R.string.toggle_view))
                }
            }
            if (sorted.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(top = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.QueueMusic, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.playlists_empty), style = MaterialTheme.typography.bodyLarge)
                }
            } else if (grid) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(sorted.chunked(2)) { chunk ->
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            chunk.forEach { p ->
                                Column(Modifier.weight(1f).clickable { onOpen(Route.DbPlaylistRoute(p.id, p.name)) }) {
                                    PlaylistCover(vm, p.id, p.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(1f))
                                    Spacer(Modifier.height(6.dp))
                                    Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (chunk.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                    items(sorted, key = { it.id }) { p: DbPlaylist ->
                        var menu by remember(p.id) { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpen(Route.DbPlaylistRoute(p.id, p.name)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PlaylistCover(vm, p.id, p.thumbnailUrl, Modifier.size(52.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                if (!p.author.isNullOrBlank()) Text(p.author ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(com.github.nothing3963.music.R.string.menu)) }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.open)) }, onClick = { menu = false; onOpen(Route.DbPlaylistRoute(p.id, p.name)) })
                                    if (!p.originSource.isNullOrBlank() && !p.originId.isNullOrBlank()) {
                                        DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.sync_playlist)) }, onClick = {
                                            menu = false
                                            scope.launch(Dispatchers.IO) {
                                                val added = vm.syncPlaylist(p.id)
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(
                                                        ctx,
                                                        when {
                                                            added < 0 -> syncFailed
                                                            added == 0 -> syncUpToDate
                                                            else -> syncDoneFmt.format(added)
                                                        },
                                                        Toast.LENGTH_SHORT
                                                    ).show()
                                                }
                                            }
                                        })
                                    }
                                    DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.rename_playlist)) }, onClick = { menu = false; renameTarget = p })
                                    DropdownMenuItem(text = { Text(stringResource(com.github.nothing3963.music.R.string.delete)) }, onClick = {
                                        menu = false
                                        scope.launch(Dispatchers.IO) { vm.db.playlistDao().delete(p) }
                                    })
                                }
                            }
                        }
                    }
                }
            }
        }
        androidx.compose.material3.FloatingActionButton(
            onClick = { showCreate = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Filled.Add, stringResource(com.github.nothing3963.music.R.string.new_playlist), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text(stringResource(com.github.nothing3963.music.R.string.new_playlist)) },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("名称") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) scope.launch(Dispatchers.IO) { vm.createPlaylist(newName.trim()) }
                    newName = ""; showCreate = false
                }) { Text(stringResource(com.github.nothing3963.music.R.string.create)) }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text(stringResource(com.github.nothing3963.music.R.string.cancel)) } }
        )
    }

    val renameP = renameTarget
    if (renameP != null) {
        var draft by remember(renameP.id) { mutableStateOf(renameP.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(com.github.nothing3963.music.R.string.rename_playlist)) },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text(stringResource(com.github.nothing3963.music.R.string.playlist_name)) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = draft.isNotBlank(), onClick = {
                    scope.launch(Dispatchers.IO) { vm.renamePlaylist(renameP.id, draft.trim()) }
                    renameTarget = null
                }) { Text(stringResource(com.github.nothing3963.music.R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(com.github.nothing3963.music.R.string.cancel)) } }
        )
    }
}

@Composable
fun SongDbList(items: List<SongItem>, vm: AppViewModel, controller: MediaController?, onPlay: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var infoSongItem by remember { mutableStateOf<SongItem?>(null) }
    val enrichedItems by produceState(items, items) {
        value = vm.withArtistNames(items)
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(enrichedItems) { i, item ->
                OrigSongRow(
                    item, vm, controller, SongRowVariant.Menu, SUB_SEARCH,
                    onClick = {
                        val mid = item.mediaId()
                        if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                    },
                    onOpen = onOpen, inLibrary = true,
                    selected = selectedKey == item.mediaId(),
                    showPlayMenuItem = true
                )
            }
        }
        val infoTarget = infoSongItem
        if (infoTarget != null) {
            SongInfoDialog(vm, infoTarget) { infoSongItem = null }
        }
    }
}


@Composable
fun LocalSongsScreen(vm: AppViewModel, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(hasAudioPermission(ctx)) }
    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { res ->
        granted = res || hasAudioPermission(ctx)
    }
    var filtering by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var infoSong by remember { mutableStateOf<SongItem?>(null) }
    var deleteSong by remember { mutableStateOf<SongItem?>(null) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val deleteFailedStr = stringResource(com.github.nothing3963.music.R.string.delete_failed)
    val addedAllFmt = stringResource(com.github.nothing3963.music.R.string.added_all_to_library_fmt)
    val scope = rememberCoroutineScope()
    val deleteConsentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            refresh++
            deleteSong?.let { removeFromQueueByMediaId(controller, it.mediaId()) }
        }
    }
    val songs by produceState<List<SongItem>>(emptyList(), granted, refresh) {
        value = if (!granted) emptyList() else try { vm.localSongs() } catch (e: Exception) { emptyList() }
        loaded = true
    }
    val filtered = if (filter.isBlank()) songs else songs.filter { item ->
        item.title.contains(filter, ignoreCase = true) ||
            artistTextOf(item).contains(filter, ignoreCase = true) ||
            (item.album?.title?.contains(filter, ignoreCase = true) == true)
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, stringResource(com.github.nothing3963.music.R.string.back)) }
            Text(stringResource(com.github.nothing3963.music.R.string.local_songs), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (granted) {
                IconButton(onClick = {
                    filtering = !filtering
                    if (!filtering) filter = ""
                }) { Icon(Icons.Filled.Search, stringResource(com.github.nothing3963.music.R.string.search)) }
            }
            if (granted && filtered.isNotEmpty()) {
                ListActionsMenu(
                    filtered, stringResource(com.github.nothing3963.music.R.string.local_songs), vm, controller, hideDownload = true,
                    overflowExtra = {
                        val targets = filtered
                        scope.launch(Dispatchers.IO) {
                            val keys = vm.saveSongs(targets)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(ctx, addedAllFmt.format(keys.size), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    overflowExtraLabelRes = com.github.nothing3963.music.R.string.add_all_to_library,
                    overflowExtraAtBottom = true,
                    onPlayAll = { onPlayList(filtered, 0) }
                )
            }
        }
        if (!granted) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(84.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(44.dp))
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(com.github.nothing3963.music.R.string.storage_permission_required), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(10.dp))
                    Text("需要存储权限来扫描本地音乐文件", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = { launcher.launch(perm) }, shape = RoundedCornerShape(50)) { Text("授予权限") }
                }
            }
        } else {
            if (filtering) {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text(stringResource(com.github.nothing3963.music.R.string.local_search_hint)) }, singleLine = true, shape = RoundedCornerShape(28.dp)
                )
            }
            if (songs.isEmpty() && loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("暂无本地歌曲") }
            } else if (filtered.isEmpty() && loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("无匹配歌曲") }
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(filtered) { i, item ->
                        OrigSongRow(
                            item, vm, controller, SongRowVariant.Play, SUB_ARTIST_ALBUM,
                            onClick = {
                                val mid = item.mediaId()
                                if (selectedKey == mid) infoSong = item else selectedKey = mid
                            },
                            onOpen = {}, hideDownload = true,
                            selected = selectedKey == item.mediaId(),
                            onShowInfo = { infoSong = item }, onDeleteLocal = { deleteSong = item }
                        )
                    }
                }
            }
        }
        val infoTarget = infoSong
        if (infoTarget != null) {
            val infoMeta by produceState<Pair<String, Long>?>(null, infoTarget.id) {
                value = vm.localFileMeta(infoTarget)
            }
            AlertDialog(
                onDismissRequest = { infoSong = null },
                title = { Text(stringResource(com.github.nothing3963.music.R.string.view_song_info)) },
                text = { LocalSongInfoContent(infoTarget, infoMeta) },
                confirmButton = { TextButton(onClick = { infoSong = null }) { Text(stringResource(com.github.nothing3963.music.R.string.close)) } }
            )
        }
        val deleteTarget = deleteSong
        if (deleteTarget != null) {
            val deleteMeta by produceState<Pair<String, Long>?>(null, deleteTarget.id) {
                value = vm.localFileMeta(deleteTarget)
            }
            AlertDialog(
                onDismissRequest = { deleteSong = null },
                title = { Text(stringResource(com.github.nothing3963.music.R.string.delete_song_title)) },
                text = {
                    Column {
                        LocalSongInfoContent(deleteTarget, deleteMeta)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(com.github.nothing3963.music.R.string.delete_song_confirm_body), color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        deleteSong = null
                        scope.launch(Dispatchers.IO) {
                            when (val r = vm.deleteLocalFile(deleteTarget)) {
                                is AppViewModel.LocalDeleteResult.Deleted -> withContext(Dispatchers.Main) {
                                    removeFromQueueByMediaId(controller, deleteTarget.mediaId())
                                    refresh++
                                }
                                is AppViewModel.LocalDeleteResult.NeedsConsent -> withContext(Dispatchers.Main) {
                                    deleteConsentLauncher.launch(androidx.activity.result.IntentSenderRequest.Builder(r.sender).build())
                                }
                                else -> withContext(Dispatchers.Main) {
                                    Toast.makeText(ctx, deleteFailedStr, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }) { Text(stringResource(com.github.nothing3963.music.R.string.delete_song_title)) }
                },
                dismissButton = { TextButton(onClick = { deleteSong = null }) { Text(stringResource(com.github.nothing3963.music.R.string.cancel)) } }
            )
        }
    }
}

@Composable
fun ImportPlaylistScreen(vm: AppViewModel, onBack: () -> Unit, onOpen: (Route) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var url by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val importable by produceState<List<Source>>(emptyList()) {
        value = try { vm.importableSources() } catch (e: Exception) { emptyList() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        OrigTopBar("导入歌单", onBack)
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("💡 如何获取歌单链接？", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                listOf(
                    "1. 打开支持的第三方音乐软件",
                    "2. 找到要导入的歌单",
                    "3. 点击「分享」按钮",
                    "4. 选择「复制链接」",
                    "5. 粘贴到下方输入框"
                ).forEach {
                    Text(it, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(6.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text("🎵 支持的平台", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    importable.forEach { src ->
                        val (letter, bg, fg) = when (src) {
                            Source.KUWO -> Triple("K", Color(0xFFFFEB3B), Color(0xFFD32F2F))
                            Source.NETEASE -> Triple("N", Color(0xFFE60023), Color.White)
                            Source.QQ -> Triple("Q", Color(0xFF31C27C), Color.White)
                            Source.YOUTUBE -> Triple("Y", Color(0xFFFF0000), Color.White)
                            Source.KUGOU -> Triple("K", Color(0xFF00A1FF), Color.White)
                            else -> Triple("?", Color.Gray, Color.White)
                        }
                        PlatformBadge(letter, bg, fg)
                    }
                }
            }
        }
        OutlinedTextField(
            value = url, onValueChange = { url = it; error = null },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text("歌单链接") }, singleLine = true, shape = RoundedCornerShape(12.dp)
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { clipboard.getText()?.text?.let { url = it } },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(50)
            ) { Text("粘贴链接") }
            Button(
                onClick = {
                    importing = true
                    scope.launch(Dispatchers.IO) {
                        val id = try { vm.importPlaylistByUrl(url.trim()) } catch (e: Exception) { null }
                        withContext(Dispatchers.Main) {
                            importing = false
                            if (id != null) onOpen(Route.DbPlaylistRoute(id, "导入的歌单"))
                            else error = "无法识别该链接（支持酷我/网易/QQ/YouTube/酷狗歌单链接）"
                        }
                    }
                },
                enabled = url.isNotBlank() && !importing,
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(50)
            ) { Text(if (importing) "导入中…" else stringResource(com.github.nothing3963.music.R.string.import_label)) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
    }
}
