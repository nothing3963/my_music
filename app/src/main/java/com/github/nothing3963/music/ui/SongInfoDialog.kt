package com.github.nothing3963.music.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.github.nothing3963.music.models.AlbumInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.albumInfoFor
import com.github.nothing3963.music.vm.allSourceInfo
import com.github.nothing3963.music.vm.ensureSourceInfo
import com.github.nothing3963.music.vm.findLocalMediaId
import com.github.nothing3963.music.vm.libraryRowFor
import com.github.nothing3963.music.vm.refreshSongInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.github.nothing3963.music.db.entities.Song as DbSong

@Composable
fun SongInfoDialog(vm: AppViewModel, item: SongItem, onDismiss: () -> Unit) {
    val observedDbSong by vm.db.songDao().observeById(com.github.nothing3963.music.db.dbKeyOf(item)).collectAsState(initial = null)
    val dbSong by produceState<DbSong?>(null, observedDbSong) {
        value = observedDbSong ?: vm.libraryRowFor(item)
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var infoRefreshTick by remember { mutableIntStateOf(0) }
    var showAlbumDialog by remember { mutableStateOf(false) }
    val albumInfo by produceState<AlbumInfo?>(null, showAlbumDialog, dbSong) {
        value = if (showAlbumDialog) vm.albumInfoFor(item) else null
    }
    val refreshedStr = stringResource(com.github.nothing3963.music.R.string.song_info_refreshed)
    val refreshFailedStr = stringResource(com.github.nothing3963.music.R.string.song_info_refresh_failed)
    val dbArtistNames by produceState("", dbSong?.id, dbSong?.modifyDate) {
        value = dbSong?.id?.let { id ->
            try { vm.db.mapDao().artistsOfSong(id).joinToString(", ") { it.name } } catch (e: Exception) { "" }
        }.orEmpty()
    }
    val coverUrl = dbSong?.thumbnailUrl?.takeIf { it.isNotBlank() } ?: item.thumbnailUrl
    val sourceIdsMap = remember(dbSong?.sourceIds, item) {
        val m = mutableMapOf<String, String>()
        dbSong?.let { m.putAll(com.github.nothing3963.music.db.parseSourceIds(it.sourceIds)) }
        if (item.id.isNotBlank()) m[item.source.name] = item.id
        m
    }
    val tabSources = remember(sourceIdsMap) {
        (StreamResolver.candidateOrder + DEFAULT_CANDIDATE_ORDER + listOf(Source.LOCAL)).distinct()
            .filter { it.name in sourceIdsMap }
    }
    val detectedLocalId by produceState<String?>(null, sourceIdsMap, dbSong?.title, dbArtistNames) {
        value = if ("LOCAL" in sourceIdsMap) {
            null
        } else {
            val t = dbSong?.title?.takeIf { it.isNotBlank() } ?: item.title
            val a = dbArtistNames.ifBlank { artistTextOf(item) }
            val al = dbSong?.albumName ?: item.album?.title
            vm.findLocalMediaId(t, a.takeIf { it.isNotBlank() }, al)
        }
    }
    val localMediaId = remember(sourceIdsMap, detectedLocalId, item) {
        sourceIdsMap["LOCAL"]?.takeIf { it.isNotBlank() }
            ?: item.id.takeIf { item.source == Source.LOCAL && it.isNotBlank() }
            ?: detectedLocalId
    }
    val effectiveTabSources = remember(tabSources, localMediaId) {
        if (localMediaId != null && Source.LOCAL !in tabSources) tabSources + Source.LOCAL else tabSources
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    var sourceMenuOpen by remember { mutableStateOf(false) }
    // Selection 0 is "merged"; source i (1-based) maps to effectiveTabSources[i - 1].
    val safeTab = selectedTab.coerceIn(0, effectiveTabSources.size)
    val activeSource = if (safeTab > 0) effectiveTabSources[safeTab - 1] else null
    val activeRid = activeSource?.let {
        if (it == Source.LOCAL) localMediaId.orEmpty() else sourceIdsMap[it.name].orEmpty()
    }.orEmpty()
    val storedSources by produceState<Map<String, com.github.nothing3963.music.db.entities.SourceSong>>(emptyMap(), dbSong?.id, infoRefreshTick, localMediaId) {
        val id = dbSong?.id ?: com.github.nothing3963.music.db.dbKeyOf(item)
        value = try {
            vm.ensureSourceInfo(item, localMediaId)
            vm.allSourceInfo(id).associateBy { it.source }
        } catch (e: Exception) {
            emptyMap()
        }
    }
    val activeStored = activeSource?.let { storedSources[it.name] }
    val fileNameFromStored = activeStored?.filePath?.substringAfterLast('/', activeStored.filePath.orEmpty())
        ?.takeIf { it.isNotBlank() }
    val unknownStr = stringResource(com.github.nothing3963.music.R.string.field_unknown)
    val localFileName = fileNameFromStored ?: unknownStr
    val localStored = storedSources[Source.LOCAL.name]
    val sourceLabel = sourceLabels().firstOrNull { it.first == item.source.name }?.second ?: item.source.name
    val durationSec = dbSong?.duration?.takeIf { it > 0 }
        ?: item.duration.takeIf { it > 0 }
        ?: localStored?.duration?.takeIf { it > 0 }
    val dlText = stringResource(
        when (dbSong?.downloadState ?: 0) {
            2 -> com.github.nothing3963.music.R.string.field_dl_done
            1 -> com.github.nothing3963.music.R.string.field_dl_doing
            else -> com.github.nothing3963.music.R.string.field_dl_none
        }
    )
    val addedText = dbSong?.createDate?.takeIf { it > 0 }?.let { ts ->
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date(ts))
    } ?: unknownStr
    val rows = mutableListOf(
        com.github.nothing3963.music.R.string.field_song_name to (dbSong?.title?.takeIf { it.isNotBlank() } ?: item.title),
        com.github.nothing3963.music.R.string.artists to dbArtistNames.ifBlank { artistTextOf(item) }
            .ifBlank { localStored?.artists.orEmpty() },
        com.github.nothing3963.music.R.string.field_album to (
            dbSong?.albumName?.takeIf { !com.github.nothing3963.music.db.isMissingAlbum(it) }
                ?: item.album?.title?.takeIf { it.isNotBlank() }
                ?: localStored?.albumName?.takeIf { it.isNotBlank() }
                ?: ""
            ),
        com.github.nothing3963.music.R.string.field_duration to (durationSec?.let { fmtDuration(it) }.orEmpty()),
        com.github.nothing3963.music.R.string.field_track to (
            dbSong?.trackNumber?.takeIf { it > 0 }?.toString()
                ?: item.trackNumber.takeIf { it > 0 }?.toString()
                ?: localStored?.trackNumber?.takeIf { it > 0 }?.toString()
                ?: ""
            ),
        com.github.nothing3963.music.R.string.field_album_artist to (dbSong?.albumArtist?.takeIf { it.isNotBlank() } ?: item.albumArtist ?: ""),
        com.github.nothing3963.music.R.string.field_year to (
            dbSong?.releaseYear?.takeIf { it > 0 }?.toString()
                ?: item.releaseYear.takeIf { it > 0 }?.toString()
                ?: localStored?.releaseYear?.takeIf { it > 0 }?.toString()
                ?: ""
            ),
        com.github.nothing3963.music.R.string.field_source to sourceLabel,
        com.github.nothing3963.music.R.string.field_song_id to item.id,
        com.github.nothing3963.music.R.string.field_liked to stringResource(
            if (dbSong?.liked == true) com.github.nothing3963.music.R.string.field_yes else com.github.nothing3963.music.R.string.field_no
        ),
        com.github.nothing3963.music.R.string.field_play_time to fmtDuration((dbSong?.totalPlayTime ?: 0L) / 1000),
        com.github.nothing3963.music.R.string.field_added to addedText,
        com.github.nothing3963.music.R.string.field_download to dlText
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(com.github.nothing3963.music.R.string.view_song_info))
                if (effectiveTabSources.isNotEmpty()) {
                    Spacer(Modifier.weight(1f))
                    Box {
                        IconButton(onClick = { sourceMenuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, stringResource(com.github.nothing3963.music.R.string.more))
                        }
                        DropdownMenu(expanded = sourceMenuOpen, onDismissRequest = { sourceMenuOpen = false }) {
                            val labels = sourceLabels()
                            DropdownMenuItem(
                                text = { Text(stringResource(com.github.nothing3963.music.R.string.song_info_merged)) },
                                onClick = { selectedTab = 0; sourceMenuOpen = false },
                                leadingIcon = { if (safeTab == 0) Icon(Icons.Filled.Check, null) }
                            )
                            effectiveTabSources.forEachIndexed { idx, src ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (src == Source.LOCAL) stringResource(com.github.nothing3963.music.R.string.src_local)
                                            else labels.firstOrNull { it.first == src.name }?.second ?: src.name
                                        )
                                    },
                                    onClick = { selectedTab = idx + 1; sourceMenuOpen = false },
                                    leadingIcon = { if (safeTab == idx + 1) Icon(Icons.Filled.Check, null) }
                                )
                            }
                        }
                    }
                }
            }
        },
        text = {
            Column {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                val labels = sourceLabels()
                val activeCover: String?
                val activeRows: List<Pair<Int, String>>
                if (safeTab == 0) {
                    activeCover = coverUrl
                    activeRows = rows
                } else if (activeSource == Source.LOCAL) {
                    val s = activeStored
                    activeCover = s?.thumbnailUrl ?: coverUrl
                    activeRows = if (s != null) {
                        listOf(
                            com.github.nothing3963.music.R.string.field_song_name to s.title,
                            com.github.nothing3963.music.R.string.artists to s.artists,
                            com.github.nothing3963.music.R.string.field_album to (s.albumName ?: ""),
                            com.github.nothing3963.music.R.string.field_track to (s.trackNumber.takeIf { it > 0 }?.toString() ?: unknownStr),
                            com.github.nothing3963.music.R.string.field_year to (s.releaseYear.takeIf { it > 0 }?.toString() ?: unknownStr),
                            com.github.nothing3963.music.R.string.field_duration to (s.duration.takeIf { it > 0 }?.let { fmtDuration(it) } ?: unknownStr),
                            com.github.nothing3963.music.R.string.field_file_size to (s.fileSize.takeIf { it > 0 }?.let { fmtBytesHelp(it) } ?: unknownStr),
                            com.github.nothing3963.music.R.string.field_file_name to localFileName,
                            com.github.nothing3963.music.R.string.field_file_path to (s.filePath ?: unknownStr)
                        )
                    } else {
                        listOf(
                            com.github.nothing3963.music.R.string.field_file_name to localFileName,
                            com.github.nothing3963.music.R.string.field_song_name to item.title
                        )
                    }
                } else {
                    val s = activeStored
                    activeCover = s?.thumbnailUrl ?: coverUrl
                    activeRows = if (s != null) {
                        listOf(
                            com.github.nothing3963.music.R.string.field_source to (labels.firstOrNull { it.first == activeSource?.name }?.second ?: activeSource?.name.orEmpty()),
                            com.github.nothing3963.music.R.string.field_song_id to s.rawId,
                            com.github.nothing3963.music.R.string.field_song_name to s.title,
                            com.github.nothing3963.music.R.string.artists to s.artists,
                            com.github.nothing3963.music.R.string.field_album to (s.albumName ?: ""),
                            com.github.nothing3963.music.R.string.field_duration to (s.duration.takeIf { it > 0 }?.let { fmtDuration(it) } ?: unknownStr),
                            com.github.nothing3963.music.R.string.field_track to (s.trackNumber.takeIf { it > 0 }?.toString() ?: unknownStr),
                            com.github.nothing3963.music.R.string.field_year to (s.releaseYear.takeIf { it > 0 }?.toString() ?: unknownStr)
                        )
                    } else {
                        listOf(
                            com.github.nothing3963.music.R.string.field_source to (labels.firstOrNull { it.first == activeSource?.name }?.second ?: activeSource?.name.orEmpty()),
                            com.github.nothing3963.music.R.string.field_song_id to activeRid
                        )
                    }
                }
                Box(
                    Modifier.size(120.dp).clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    if (!activeCover.isNullOrBlank()) {
                        AsyncImage(
                            model = activeCover, contentDescription = null,
                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                        )
                    } else {
                        Icon(Icons.Filled.MusicNote, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(12.dp))
                activeRows.forEach { (labelRes, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(
                            stringResource(labelRes),
                            Modifier.weight(0.38f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val isAlbumRow = labelRes == com.github.nothing3963.music.R.string.field_album && value.isNotBlank()
                        Text(
                            value.ifBlank { unknownStr },
                            Modifier.weight(0.62f).then(
                                if (isAlbumRow) Modifier.clickable { showAlbumDialog = true } else Modifier
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isAlbumRow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(com.github.nothing3963.music.R.string.ok_btn)) }
        },
        dismissButton = {
            TextButton(
                enabled = !refreshing,
                onClick = {
                    refreshing = true
                    scope.launch(Dispatchers.IO) {
                        val ok = vm.refreshSongInfo(item)
                        withContext(Dispatchers.Main) {
                            refreshing = false
                            if (ok) infoRefreshTick++
                            Toast.makeText(ctx, if (ok) refreshedStr else refreshFailedStr, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            ) {
                Text(
                    stringResource(
                        if (refreshing) com.github.nothing3963.music.R.string.refreshing_text
                        else com.github.nothing3963.music.R.string.refresh_btn
                    )
                )
            }
        }
    )
    if (showAlbumDialog) {
        AlertDialog(
            onDismissRequest = { showAlbumDialog = false },
            title = { Text(stringResource(com.github.nothing3963.music.R.string.albums)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    val info = albumInfo
                    if (info == null) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(com.github.nothing3963.music.R.string.song_info_source_unavailable), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        if (!info.thumbnailUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = info.thumbnailUrl, contentDescription = null,
                                modifier = Modifier.size(140.dp).clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        listOf(
                            com.github.nothing3963.music.R.string.field_song_name to info.title,
                            com.github.nothing3963.music.R.string.field_album_artist to (info.artists.joinToString(", ") { it.name }.ifBlank { dbSong?.albumArtist.orEmpty() }),
                            com.github.nothing3963.music.R.string.field_year to (info.year?.takeIf { it > 0 }?.toString() ?: ""),
                            com.github.nothing3963.music.R.string.field_album_songs to (info.songCount.takeIf { it > 0 }?.toString() ?: ""),
                            com.github.nothing3963.music.R.string.field_duration to fmtDuration(info.duration),
                            com.github.nothing3963.music.R.string.field_album_desc to (info.description.orEmpty())
                        ).forEach { (labelRes, value) ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Text(stringResource(labelRes), Modifier.weight(0.38f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(value.ifBlank { unknownStr }, Modifier.weight(0.62f), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAlbumDialog = false }) { Text(stringResource(com.github.nothing3963.music.R.string.ok_btn)) }
            }
        )
    }
}

@Composable
internal fun LocalSongInfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, Modifier.width(76.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun LocalSongInfoContent(item: SongItem, meta: Pair<String, Long>?) {
    Column {
        LocalSongInfoRow(stringResource(com.github.nothing3963.music.R.string.field_title), item.title)
        LocalSongInfoRow(stringResource(com.github.nothing3963.music.R.string.field_artist), artistTextOf(item).ifBlank { "—" })
        LocalSongInfoRow(stringResource(com.github.nothing3963.music.R.string.field_album), item.album?.title?.takeIf { it.isNotBlank() } ?: "—")
        LocalSongInfoRow(stringResource(com.github.nothing3963.music.R.string.field_duration), fmtDuration(item.duration))
        LocalSongInfoRow(stringResource(com.github.nothing3963.music.R.string.field_file_size), meta?.second?.let { fmtBytesHelp(it) } ?: "—")
        LocalSongInfoRow(stringResource(com.github.nothing3963.music.R.string.field_file_path), meta?.first ?: "—")
    }
}
