package com.github.nothing3963.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.ArtistInfo
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.addToPlaylist
import com.github.nothing3963.music.vm.albumDetail
import com.github.nothing3963.music.vm.artistDetail
import com.github.nothing3963.music.vm.artistSongs
import com.github.nothing3963.music.vm.playlistDetail
import com.github.nothing3963.music.vm.rankingSongs
import com.github.nothing3963.music.vm.removeSongFromPlaylist
import com.github.nothing3963.music.vm.renamePlaylist
import com.github.nothing3963.music.vm.saveSongs
import com.github.nothing3963.music.vm.withArtistNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Composable
fun OrigDetailScreen(
    vm: AppViewModel, controller: MediaController?,
    headerImage: String?, title: String, subtitle1: String?, subtitle2: String?,
    songs: List<SongItem>, loading: Boolean, failed: Boolean,
    errorLine1: String, errorLine2: String?,
    onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit, saveTitle: String,
    origin: Pair<Source, String>? = null,
    hideSaveAsLocal: Boolean = false,
    syncPlaylistId: String? = null,
    coverUrl: String? = null,
    overflowExtra: (() -> Unit)? = null,
    overflowExtraLabelRes: Int = com.github.nothing3963.music.R.string.add_artist_blacklist,
    onEditTitle: (() -> Unit)? = null,
    onRemoveSongFromPlaylist: ((SongItem) -> Unit)? = null
) {
    var selectedKey by remember { mutableStateOf<String?>(null) }
    var infoSongItem by remember { mutableStateOf<SongItem?>(null) }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(16.dp)) {
                var headerFailed by remember(headerImage) { mutableStateOf(false) }
                Box(
                    Modifier.size(128.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (headerImage.isNullOrBlank() || headerFailed) {
                        Icon(Icons.Filled.MusicNote, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        AsyncImage(
                            model = headerImage, contentDescription = null,
                            onError = { headerFailed = true },
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f).padding(top = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (onEditTitle != null) {
                            IconButton(onClick = onEditTitle) { Icon(Icons.Filled.Edit, stringResource(com.github.nothing3963.music.R.string.rename_playlist)) }
                        }
                    }
                    subtitle1?.let { Spacer(Modifier.height(10.dp)); Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    subtitle2?.let { Spacer(Modifier.height(8.dp)); Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        if (songs.isNotEmpty() || overflowExtra != null) {
            item {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    ListActionRow(
                        songs, saveTitle, vm, controller,
                        overflowExtra = overflowExtra,
                        overflowExtraLabelRes = overflowExtraLabelRes,
                        origin = origin,
                        hideSaveAsLocal = hideSaveAsLocal,
                        syncPlaylistId = syncPlaylistId,
                        coverUrl = coverUrl
                    ) { if (songs.isNotEmpty()) onPlayList(songs, 0) }
                }
            }
        }
        item {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
        }
        if (failed) {
            item {
                Column(Modifier.fillMaxWidth().padding(vertical = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(errorLine1, style = MaterialTheme.typography.bodyLarge)
                    errorLine2?.let { Spacer(Modifier.height(12.dp)); Text(it, style = MaterialTheme.typography.bodyLarge) }
                }
            }
        } else if (loading) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        } else if (songs.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Text(stringResource(com.github.nothing3963.music.R.string.no_songs_yet)) }
            }
        } else {
            itemsIndexed(songs) { i, item ->
                OrigSongRow(
                    item, vm, controller, SongRowVariant.Play, SUB_ARTIST_ALBUM,
                    onClick = {
                        val mid = item.mediaId()
                        if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                    },
                    onOpen = onOpen,
                    selected = selectedKey == item.mediaId(),
                    onRemoveFromPlaylist = onRemoveSongFromPlaylist?.let { cb -> { cb(item) } }
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }
    val infoTarget = infoSongItem
    if (infoTarget != null) {
        SongInfoDialog(vm, infoTarget) { infoSongItem = null }
    }
}

@Composable
fun AlbumScreen(vm: AppViewModel, albumId: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    var failed by remember(albumId) { mutableStateOf(false) }
    val state by produceState<Pair<AlbumInfo?, List<SongItem>>?>(null, albumId) {
        value = try {
            vm.albumDetail(Source.YOUTUBE, albumId, "")
        } catch (e: Exception) { failed = true; null }
    }
    LaunchedEffect(state?.second) {
        state?.second?.takeIf { it.isNotEmpty() }?.let { vm.saveSongs(it) }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: stringResource(com.github.nothing3963.music.R.string.albums),
        subtitle1 = null,
        subtitle2 = state?.let { stringResource(com.github.nothing3963.music.R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_album), errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = state?.first?.title ?: stringResource(com.github.nothing3963.music.R.string.albums)
    )
}

@Composable
fun ArtistScreen(vm: AppViewModel, artistId: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    var failed by remember(artistId) { mutableStateOf(false) }
    val state by produceState<Pair<ArtistInfo?, List<SongItem>>?>(null, artistId) {
        value = try {
            vm.artistDetail(Source.YOUTUBE, artistId, "")
        } catch (e: Exception) { failed = true; null }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.name ?: stringResource(com.github.nothing3963.music.R.string.artists),
        subtitle1 = null,
        subtitle2 = state?.let { stringResource(com.github.nothing3963.music.R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = "获取歌手失败", errorLine2 = null,
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = state?.first?.name ?: stringResource(com.github.nothing3963.music.R.string.artists),
        overflowExtra = { state?.first?.name?.let { blacklistArtistEverywhere(vm, controller, it) } }
    )
}

@Composable
fun YtPlaylistScreen(vm: AppViewModel, playlistId: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit) {
    var failed by remember(playlistId) { mutableStateOf(false) }
    val state by produceState<Pair<PlaylistInfo?, List<SongItem>>?>(null, playlistId) {
        value = try {
            vm.playlistDetail(Source.YOUTUBE, playlistId, "")
        } catch (e: Exception) { failed = true; null }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: stringResource(com.github.nothing3963.music.R.string.playlists),
        subtitle1 = null,
        subtitle2 = state?.let { stringResource(com.github.nothing3963.music.R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = "获取歌单失败", errorLine2 = "歌单ID: $playlistId",
        onPlayList = onPlayList, onOpen = onOpen,
        saveTitle = state?.first?.title ?: stringResource(com.github.nothing3963.music.R.string.playlists),
        origin = Source.YOUTUBE to playlistId,
        coverUrl = state?.first?.thumbnailUrl
    )
}

@Composable
fun KuwoPlaylistScreen(vm: AppViewModel, pid: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(pid) { mutableStateOf(false) }
    val state by produceState<Pair<PlaylistInfo?, List<SongItem>>?>(null, pid) {
        value = try {
            val r = vm.playlistDetail(Source.KUWO, pid, routeTitle ?: "")
            if (r.second.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; null }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.playlist_details),
        subtitle1 = state?.let { stringResource(com.github.nothing3963.music.R.string.playlist_contains_fmt, it.second.size) },
        subtitle2 = state?.let { stringResource(com.github.nothing3963.music.R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_playlist), errorLine2 = stringResource(com.github.nothing3963.music.R.string.playlist_id_fmt, pid),
        onPlayList = onPlayList, onOpen = {},
        saveTitle = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.playlist_details),
        origin = Source.KUWO to pid,
        coverUrl = state?.first?.thumbnailUrl
    )
}

@Composable
fun KuwoRankingScreen(vm: AppViewModel, bangId: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(bangId) { mutableStateOf(false) }
    val songs by produceState<List<SongItem>>(emptyList(), bangId) {
        value = try {
            val r = vm.rankingSongs(Source.KUWO, bangId)
            if (r.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; emptyList() }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = null,
        title = routeTitle ?: stringResource(com.github.nothing3963.music.R.string.chart),
        subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, songs.size) else null,
        songs = songs,
        loading = songs.isEmpty() && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_ranking), errorLine2 = stringResource(com.github.nothing3963.music.R.string.ranking_id_fmt, bangId),
        onPlayList = onPlayList, onOpen = {},
        saveTitle = routeTitle ?: stringResource(com.github.nothing3963.music.R.string.chart)
    )
}

@Composable
fun KuwoArtistScreen(vm: AppViewModel, artistId: String, artistName: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(artistId) { mutableStateOf(false) }
    val songs by produceState<List<SongItem>>(emptyList(), artistId) {
        value = try {
            val r = vm.artistSongs(Source.KUWO, artistId, artistName, 0)
            if (r.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; emptyList() }
    }
    val dbThumb by produceState<String?>(null, artistName) {
        value = try { vm.db.artistDao().getByName(artistName)?.thumbnailUrl } catch (e: Exception) { null }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = dbThumb ?: songs.firstOrNull()?.thumbnailUrl,
        title = artistName,
        subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, songs.size) else null,
        songs = songs,
        loading = songs.isEmpty() && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_artist_songs), errorLine2 = null,
        onPlayList = onPlayList, onOpen = {},
        saveTitle = artistName,
        overflowExtra = { blacklistArtistEverywhere(vm, controller, artistName) }
    )
}

@Composable
fun DbPlaylistScreen(vm: AppViewModel, playlistId: String, name: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    val scope = rememberCoroutineScope()
    var showRename by remember { mutableStateOf(false) }
    var showAddSongs by remember { mutableStateOf(false) }
    val songs by vm.db.playlistDao().observeSongs(playlistId).collectAsState(initial = emptyList())
    val items by produceState(songs.map { it.toItem() }, songs) {
        value = vm.withArtistNames(songs.map { it.toItem() })
    }
    val playlists by vm.db.playlistDao().observeAll().collectAsState(initial = emptyList())
    val currentPlaylist = playlists.firstOrNull { it.id == playlistId }
    val displayName = currentPlaylist?.name?.takeIf { it.isNotBlank() } ?: name
    val canSync = !currentPlaylist?.originSource.isNullOrBlank() &&
        !currentPlaylist?.originId.isNullOrBlank()
    OrigDetailScreen(
        vm, controller,
        headerImage = currentPlaylist?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: songs.firstOrNull()?.thumbnailUrl,
        title = displayName,
        subtitle1 = null,
        subtitle2 = if (items.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, items.size) else null,
        songs = items,
        loading = false, failed = false,
        errorLine1 = "歌单为空", errorLine2 = null,
        onPlayList = onPlayList, onOpen = {},
        saveTitle = displayName,
        hideSaveAsLocal = true,
        syncPlaylistId = playlistId.takeIf { canSync },
        overflowExtra = { showAddSongs = true },
        overflowExtraLabelRes = com.github.nothing3963.music.R.string.add_songs_to_playlist,
        onEditTitle = { showRename = true },
        onRemoveSongFromPlaylist = { item ->
            scope.launch(Dispatchers.IO) { vm.removeSongFromPlaylist(playlistId, item) }
        }
    )
    if (showRename) {
        var draft by remember(displayName) { mutableStateOf(displayName) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            title = { Text(stringResource(com.github.nothing3963.music.R.string.rename_playlist)) },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text(stringResource(com.github.nothing3963.music.R.string.playlist_name)) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = draft.isNotBlank(), onClick = {
                    scope.launch(Dispatchers.IO) { vm.renamePlaylist(playlistId, draft.trim()) }
                    showRename = false
                }) { Text(stringResource(com.github.nothing3963.music.R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text(stringResource(com.github.nothing3963.music.R.string.cancel)) } }
        )
    }
    if (showAddSongs) {
        AddSongsToPlaylistDialog(
            vm, playlistId,
            existingKeys = items.map { it.dbKey ?: com.github.nothing3963.music.db.dbKeyOf(it) }.toSet()
        ) { showAddSongs = false }
    }
}

@Composable
fun AddSongsToPlaylistDialog(vm: AppViewModel, playlistId: String, existingKeys: Set<String>, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val allSongs by vm.db.songDao().observeAll().collectAsState(initial = emptyList())
    var filter by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    val candidates = allSongs.filter { it.id !in existingKeys }
    val filtered = if (filter.isBlank()) candidates else candidates.filter {
        it.title.contains(filter, ignoreCase = true) || (it.albumName?.contains(filter, ignoreCase = true) == true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(com.github.nothing3963.music.R.string.add_songs_to_playlist)) },
        text = {
            Column {
                OutlinedTextField(
                    value = filter, onValueChange = { filter = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(com.github.nothing3963.music.R.string.search_library_hint)) },
                    singleLine = true, shape = RoundedCornerShape(28.dp)
                )
                Spacer(Modifier.height(8.dp))
                if (filtered.isEmpty()) {
                    Text(stringResource(com.github.nothing3963.music.R.string.no_songs_to_add), color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(filtered) { s ->
                            val isSel = s.id in selected
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    selected = if (isSel) selected - s.id else selected + s.id
                                }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(model = s.thumbnailUrl, contentDescription = null, modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentScale = ContentScale.Crop)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(s.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(s.albumName ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                Checkbox(checked = isSel, onCheckedChange = { checked ->
                                    selected = if (checked) selected + s.id else selected - s.id
                                })
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    val toAdd = candidates.filter { it.id in selected }.map { it.toItem() }
                    scope.launch(Dispatchers.IO) { vm.addToPlaylist(playlistId, toAdd) }
                    onDismiss()
                }
            ) { Text(stringResource(com.github.nothing3963.music.R.string.add_songs_to_playlist) + if (selected.isNotEmpty()) " (${selected.size})" else "") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(com.github.nothing3963.music.R.string.cancel)) } }
    )
}


@Composable
fun KugouArtistScreen(vm: AppViewModel, name: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(name) { mutableStateOf(false) }
    val songs by produceState<List<SongItem>>(emptyList(), name) {
        value = try {
            val r = vm.artistSongs(Source.KUGOU, null, name, 0)
            if (r.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; emptyList() }
    }
    OrigDetailScreen(
        vm, controller, headerImage = null, title = name, subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, songs.size) else null,
        songs = songs, loading = songs.isEmpty() && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_artist_songs), errorLine2 = null,
        onPlayList = onPlayList, onOpen = {}, saveTitle = name,
        overflowExtra = { blacklistArtistEverywhere(vm, controller, name) }
    )
}

@Composable
fun QqArtistScreen(vm: AppViewModel, mid: String, name: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(mid) { mutableStateOf(false) }
    val songs by produceState<List<SongItem>>(emptyList(), mid) {
        value = try {
            val r = vm.artistSongs(Source.QQ, mid, name, 0)
            if (r.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; emptyList() }
    }
    OrigDetailScreen(
        vm, controller, headerImage = null, title = name, subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, songs.size) else null,
        songs = songs, loading = songs.isEmpty() && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_artist_songs), errorLine2 = null,
        onPlayList = onPlayList, onOpen = {}, saveTitle = name,
        overflowExtra = { blacklistArtistEverywhere(vm, controller, name) }
    )
}

@Composable
fun QqAlbumScreen(vm: AppViewModel, albumMid: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(albumMid) { mutableStateOf(false) }
    val songs by produceState<List<SongItem>>(emptyList(), albumMid) {
        value = try {
            val r = vm.albumDetail(Source.QQ, albumMid, routeTitle ?: "").second
            if (r.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; emptyList() }
    }
    OrigDetailScreen(
        vm, controller, headerImage = null, title = routeTitle ?: stringResource(com.github.nothing3963.music.R.string.albums), subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, songs.size) else null,
        songs = songs, loading = songs.isEmpty() && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_album), errorLine2 = null,
        onPlayList = onPlayList, onOpen = {}, saveTitle = routeTitle ?: stringResource(com.github.nothing3963.music.R.string.albums)
    )
}

@Composable
fun QqPlaylistScreen(vm: AppViewModel, dissid: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(dissid) { mutableStateOf(false) }
    val state by produceState<Pair<PlaylistInfo?, List<SongItem>>?>(null, dissid) {
        value = try {
            val r = vm.playlistDetail(Source.QQ, dissid, routeTitle ?: "")
            if (r.second.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; null }
    }
    val songs = state?.second ?: emptyList()
    OrigDetailScreen(
        vm, controller, headerImage = state?.first?.thumbnailUrl, title = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.playlist_details),
        subtitle1 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.playlist_contains_fmt, songs.size) else null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, songs.size) else null,
        songs = songs, loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_playlist), errorLine2 = stringResource(com.github.nothing3963.music.R.string.playlist_id_fmt, dissid),
        onPlayList = onPlayList, onOpen = {}, saveTitle = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.playlist_details),
        origin = Source.QQ to dissid,
        coverUrl = state?.first?.thumbnailUrl
    )
}

@Composable
fun NetEaseArtistScreen(vm: AppViewModel, artistId: String, artistName: String, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(artistId) { mutableStateOf(false) }
    val songs by produceState<List<SongItem>>(emptyList(), artistId) {
        value = try {
            val r = vm.artistSongs(Source.NETEASE, artistId, artistName, 0)
            if (r.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; emptyList() }
    }
    OrigDetailScreen(
        vm, controller, headerImage = null, title = artistName, subtitle1 = null,
        subtitle2 = if (songs.isNotEmpty()) stringResource(com.github.nothing3963.music.R.string.song_count_fmt, songs.size) else null,
        songs = songs, loading = songs.isEmpty() && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_artist_songs), errorLine2 = null,
        onPlayList = onPlayList, onOpen = {}, saveTitle = artistName,
        overflowExtra = { blacklistArtistEverywhere(vm, controller, artistName) }
    )
}

@Composable
fun NetEasePlaylistScreen(vm: AppViewModel, pid: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(pid) { mutableStateOf(false) }
    val state by produceState<Pair<PlaylistInfo?, List<SongItem>>?>(null, pid) {
        value = try {
            val r = vm.playlistDetail(Source.NETEASE, pid, routeTitle ?: "")
            if (r.second.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; null }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.playlist_details),
        subtitle1 = state?.let { stringResource(com.github.nothing3963.music.R.string.playlist_contains_fmt, it.second.size) },
        subtitle2 = state?.let { stringResource(com.github.nothing3963.music.R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_playlist), errorLine2 = stringResource(com.github.nothing3963.music.R.string.playlist_id_fmt, pid),
        onPlayList = onPlayList, onOpen = {},
        saveTitle = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.playlist_details),
        origin = Source.NETEASE to pid,
        coverUrl = state?.first?.thumbnailUrl
    )
}

@Composable
fun NetEaseAlbumScreen(vm: AppViewModel, albumId: String, routeTitle: String?, controller: MediaController?, onPlayList: (List<SongItem>, Int) -> Unit) {
    var failed by remember(albumId) { mutableStateOf(false) }
    val state by produceState<Pair<AlbumInfo?, List<SongItem>>?>(null, albumId) {
        value = try {
            val r = vm.albumDetail(Source.NETEASE, albumId, routeTitle ?: "")
            if (r.second.isEmpty()) failed = true
            r
        } catch (e: Exception) { failed = true; null }
    }
    OrigDetailScreen(
        vm, controller,
        headerImage = state?.first?.thumbnailUrl,
        title = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.albums),
        subtitle1 = null,
        subtitle2 = state?.let { stringResource(com.github.nothing3963.music.R.string.song_count_fmt, it.second.size) },
        songs = state?.second ?: emptyList(),
        loading = state == null && !failed, failed = failed,
        errorLine1 = stringResource(com.github.nothing3963.music.R.string.fail_album), errorLine2 = null,
        onPlayList = onPlayList, onOpen = {},
        saveTitle = state?.first?.title ?: routeTitle ?: stringResource(com.github.nothing3963.music.R.string.albums)
    )
}
