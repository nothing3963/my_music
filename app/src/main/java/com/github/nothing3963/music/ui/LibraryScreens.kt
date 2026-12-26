package com.github.nothing3963.music.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.playback.SourceClients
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
import com.github.nothing3963.music.vm.detachPlaylistOrigin
import com.github.nothing3963.music.vm.syncPlaylist
import com.github.nothing3963.music.vm.withArtistNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale
import com.github.nothing3963.music.db.entities.Playlist as DbPlaylist
import com.github.nothing3963.music.db.entities.Song as DbSong

private enum class LibrarySortField { DATE, NAME }

/** 按所选字段给曲库列表排序；名称用 [Collator]（中文按拼音）。 */
private fun <T> sortLibraryRows(
    list: List<T>,
    field: LibrarySortField,
    dateAscending: Boolean,
    nameAscending: Boolean,
    collator: Collator,
    dateOf: (T) -> Long,
    nameOf: (T) -> String,
): List<T> {
    val comparator = when (field) {
        LibrarySortField.DATE -> Comparator<T> { a, b -> dateOf(a).compareTo(dateOf(b)) }
        LibrarySortField.NAME -> Comparator<T> { a, b -> collator.compare(nameOf(a), nameOf(b)) }
    }
    val ascending = if (field == LibrarySortField.DATE) dateAscending else nameAscending
    return list.sortedWith(if (ascending) comparator else comparator.reversed())
}

/**
 * 单个字段排序图标：字段底图（日历 / A-Z）右下角叠加一个方向角标，
 * 正序 ArrowUpward、倒序 ArrowDownward，四个状态各有独立外观，无文字。
 */
@Composable
internal fun FieldSortIcon(base: ImageVector, ascending: Boolean, active: Boolean) {
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Box(Modifier.size(24.dp)) {
        Icon(
            base, contentDescription = null, tint = tint,
            modifier = Modifier.size(21.dp).align(Alignment.Center)
        )
        Icon(
            if (ascending) Icons.Filled.ArrowUpward else Icons.Filled.ArrowDownward,
            contentDescription = null, tint = tint,
            modifier = Modifier
                .size(12.dp)
                .align(Alignment.BottomEnd)
                .background(MaterialTheme.colorScheme.surface, CircleShape)
        )
    }
}

/** 日期 / 名字两个排序按钮，方向箭头叠加到字段图标上；当前生效字段高亮。 */
@Composable
private fun LibrarySortButtons(
    field: LibrarySortField,
    dateAscending: Boolean,
    nameAscending: Boolean,
    onDateClick: () -> Unit,
    onNameClick: () -> Unit,
) {
    IconButton(onClick = onDateClick) {
        FieldSortIcon(Icons.Filled.DateRange, dateAscending, field == LibrarySortField.DATE)
    }
    IconButton(onClick = onNameClick) {
        FieldSortIcon(Icons.Filled.SortByAlpha, nameAscending, field == LibrarySortField.NAME)
    }
}

@Composable
fun SongsScreen(vm: AppViewModel, onOpen: (Route) -> Unit, onPlayList: (List<SongItem>, Int) -> Unit, controller: MediaController?, tabSeed: Int = 0, tabTarget: SongsTab = SongsTab.LIBRARY, songSelectionMemory: MutableMap<String, Boolean>? = null) {
    val ctx = LocalContext.current
    val songsTabOrderRaw by Prefs.flow(ctx, Settings.SongsTabOrder, DEFAULT_SONGS_TAB_ORDER_VALUE).collectAsState(initial = DEFAULT_SONGS_TAB_ORDER_VALUE)
    val orderedTabs = remember(songsTabOrderRaw) { parseSongsTabOrder(songsTabOrderRaw) }
    var selectedTab by remember { mutableStateOf<SongsTab?>(null) }
    val tab = selectedTab ?: orderedTabs.first()
    LaunchedEffect(tabSeed) { if (tabSeed > 0) selectedTab = tabTarget }
    var sortField by remember { mutableStateOf(LibrarySortField.DATE) }
    var dateAscending by remember { mutableStateOf(false) }
    var nameAscending by remember { mutableStateOf(true) }
    val nameCollator = remember { Collator.getInstance(Locale.CHINA) }
    var filtering by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(tab) { filter = ""; filtering = false }
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    val allSongs by (if (sourcesMasterOn) vm.db.songDao().observeAll() else vm.db.songDao().observeAllLocal())
        .collectAsState(initial = emptyList())
    val likedSongs by (if (sourcesMasterOn) vm.db.songDao().observeLiked() else vm.db.songDao().observeLikedLocal())
        .collectAsState(initial = emptyList())
    val downloads by vm.db.miscDao().observeDownloads().collectAsState(initial = emptyList())
    val artists by (if (sourcesMasterOn) vm.db.artistDao().observeAll() else vm.db.artistDao().observeAllLocal())
        .collectAsState(initial = emptyList())
    val albums by (if (sourcesMasterOn) vm.db.albumDao().observeAll() else vm.db.albumDao().observeAllLocal())
        .collectAsState(initial = emptyList())
    val downloadedSongs = produceState<List<DbSong>>(emptyList(), downloads, allSongs) {
        val ids = downloads.map { it.songId }.toSet()
        value = allSongs.filter { it.id in ids }
    }
    val currentItems: List<SongItem> = sortLibraryRows(
        when (tab) {
            SongsTab.LIKED -> likedSongs
            SongsTab.DOWNLOADS -> downloadedSongs.value
            else -> allSongs
        },
        sortField, dateAscending, nameAscending, nameCollator,
        dateOf = { it.createDate },
        nameOf = { it.title },
    ).map { it.toItem() }
    val query = filter.trim()
    val visibleArtists = sortLibraryRows(
        if (query.isBlank()) artists else artists.filter { it.name.contains(query, ignoreCase = true) },
        sortField, dateAscending, nameAscending, nameCollator,
        dateOf = { it.createDate },
        nameOf = { it.name },
    )
    // Landscape two-column rows show a subtitle line (artist: in-library song
    // count; album: artist · year · song count). Artist counts come from the
    // already-loaded song table via the song_artist_map DAO snapshot, so no
    // new queries run per row.
    val artistSongCounts by produceState<Map<String, Int>>(emptyMap(), allSongs) {
        value = try {
            vm.db.mapDao().allSongArtistMaps().groupingBy { it.artistId }.eachCount()
        } catch (e: Exception) { emptyMap() }
    }
    val visibleAlbums = sortLibraryRows(
        if (query.isBlank()) albums else albums.filter { (it.title ?: "").contains(query, ignoreCase = true) },
        sortField, dateAscending, nameAscending, nameCollator,
        dateOf = { it.createDate },
        nameOf = { it.title ?: "" },
    )
    val saveTitle = when (tab) {
        SongsTab.LIKED -> stringResource(R.string.songs_i_like)
        SongsTab.DOWNLOADS -> stringResource(R.string.downloaded_songs)
        else -> stringResource(R.string.library_songs)
    }
    // Landscape (wide windows only): the pill tabs + count/toolbar rows
    // scroll away with the list instead of staying pinned — on a short
    // landscape screen a pinned header stack eats most of the height.
    // Portrait keeps the original pinned layout untouched.
    val scrollableHeader = LocalWindowAdaptive.current.isLandscape
    @Composable
    fun songsTabBar() {
        PillTabBar(
            tabs = orderedTabs.map { it.name to songsTabLabel(it) },
            selectedKey = tab.name,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        ) { key -> selectedTab = orderedTabs.first { it.name == key } }
    }
    @Composable
    fun songsToolbar() {
        if (tab != SongsTab.PLAYLISTS) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val countText = when (tab) {
                SongsTab.ARTISTS -> "${artists.size} 位歌手"
                SongsTab.ALBUMS -> "${albums.size} 张专辑"
                else -> stringResource(R.string.song_count_unit, currentItems.size)
            }
            Text(countText, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            LibrarySortButtons(
                field = sortField,
                dateAscending = dateAscending,
                nameAscending = nameAscending,
                onDateClick = {
                    if (sortField == LibrarySortField.DATE) dateAscending = !dateAscending else sortField = LibrarySortField.DATE
                },
                onNameClick = {
                    if (sortField == LibrarySortField.NAME) nameAscending = !nameAscending else sortField = LibrarySortField.NAME
                },
            )
            FilterToggleButton(
                active = filtering,
                onClick = {
                    filtering = !filtering
                    if (!filtering) filter = ""
                }
            )
            if (tab == SongsTab.ARTISTS) {
                var showBlacklistMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showBlacklistMenu = true }) { Icon(Icons.Filled.MoreHoriz, stringResource(R.string.artist_blacklist)) }
                    DropdownMenu(expanded = showBlacklistMenu, onDismissRequest = { showBlacklistMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.artist_blacklist)) },
                            onClick = {
                                showBlacklistMenu = false
                                onOpen(Route.ArtistBlacklist)
                            }
                        )
                    }
                }
            }
            if ((tab == SongsTab.LIBRARY || tab == SongsTab.LIKED || tab == SongsTab.DOWNLOADS) && currentItems.isNotEmpty()) {
                ListActionsMenu(currentItems, saveTitle, vm, controller, showRefreshAll = true, onPlayAll = { full -> onPlayList(full, 0) })
            }
        }
        if (filtering) {
            FilterTextField(value = filter, onValueChange = { filter = it })
        }
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (!scrollableHeader) {
            songsTabBar()
            songsToolbar()
        }
        when (tab) {
            SongsTab.ARTISTS -> {
                if (visibleArtists.isEmpty()) {
                    // Empty list has nothing to scroll: keep the header pinned
                    // so tabs stay reachable in landscape.
                    if (scrollableHeader) { songsTabBar(); songsToolbar() }
                    EmptySongsState(
                        if (query.isNotBlank()) stringResource(R.string.no_results) else stringResource(R.string.artists_empty),
                        bigIcon = Icons.Filled.MusicNote
                    )
                }
                else AdaptiveItemsColumn(visibleArtists, LocalWindowAdaptive.current.songListColumns, Modifier.fillMaxSize(), key = { it.id }, header = if (scrollableHeader) ({ songsTabBar(); songsToolbar() }) else null) { a ->
                        // Landscape two-column cells are half-width: keep the
                        // cover on the left but shrink it (48->40->32dp) so the
                        // name/subtitle column keeps the remaining width.
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val coverDp = when {
                                maxWidth < 300.dp -> 32.dp
                                maxWidth < 360.dp -> 40.dp
                                else -> 48.dp
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpen(Route.LibraryArtist(a.name)) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(coverDp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                    Text(a.name.firstOrNull()?.toString() ?: "?", fontWeight = FontWeight.Bold)
                                    if (!a.thumbnailUrl.isNullOrBlank()) AsyncImage(model = a.thumbnailUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val count = artistSongCounts[a.id]
                                    if (count != null && count > 0) {
                                        Text(
                                            stringResource(R.string.song_count_unit, count),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                }
            }
            SongsTab.ALBUMS -> {
                if (visibleAlbums.isEmpty()) {
                    if (scrollableHeader) { songsTabBar(); songsToolbar() }
                    EmptySongsState(
                        if (query.isNotBlank()) stringResource(R.string.no_results) else stringResource(R.string.albums_empty),
                        bigIcon = Icons.Filled.MusicNote
                    )
                }
                else AdaptiveItemsColumn(visibleAlbums, LocalWindowAdaptive.current.songListColumns, Modifier.fillMaxSize(), key = { it.id }, header = if (scrollableHeader) ({ songsTabBar(); songsToolbar() }) else null) { a ->
                        // Albums saved before the thumbnail was persisted have no
                        // cover of their own; fall back to a song's cover.
                        val cover = a.thumbnailUrl?.takeIf { it.isNotBlank() }
                            ?: allSongs.firstOrNull { it.albumId == a.id }?.thumbnailUrl
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val coverDp = when {
                                maxWidth < 300.dp -> 32.dp
                                maxWidth < 360.dp -> 40.dp
                                else -> 48.dp
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    onOpen(Route.LibraryAlbum(a.id, a.title))
                                }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(coverDp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                    if (!cover.isNullOrBlank()) AsyncImage(model = cover, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    else Icon(Icons.Filled.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(a.title ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val subtitle = listOfNotNull(
                                        a.artist?.takeIf { it.isNotBlank() },
                                        a.year?.takeIf { it > 0 }?.toString(),
                                        if (a.songCount > 0) stringResource(R.string.song_count_unit, a.songCount) else null
                                    ).joinToString(" · ")
                                    if (subtitle.isNotBlank()) {
                                        Text(
                                            subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                }
            }
            SongsTab.PLAYLISTS -> PlaylistsScreen(vm, onOpen, embedded = true, scrollableHeader = scrollableHeader, headerContent = { songsTabBar() })
            else -> {
                if (currentItems.isEmpty()) {
                    val msg = if (query.isNotBlank()) stringResource(R.string.no_results)
                    else when (tab) {
                        SongsTab.LIKED -> stringResource(R.string.liked_empty)
                        SongsTab.DOWNLOADS -> stringResource(R.string.downloaded_empty)
                        else -> stringResource(R.string.library_empty)
                    }
                    if (scrollableHeader) { songsTabBar(); songsToolbar() }
                    EmptySongsState(msg, bigIcon = Icons.Filled.MusicNote)
                } else {
                    SongDbList(currentItems, vm, controller, onPlayList, onOpen, songSelectionMemory = songSelectionMemory, filterQuery = query, headerContent = if (scrollableHeader) ({ songsTabBar(); songsToolbar() }) else null)
                }
            }
        }
    }
}

@Composable
fun PlaylistsScreen(vm: AppViewModel, onOpen: (Route) -> Unit, embedded: Boolean = false, scrollableHeader: Boolean = false, headerContent: (@Composable () -> Unit)? = null) {
    val ctx = LocalContext.current
    val syncDoneFmt = stringResource(R.string.sync_playlist_done_fmt)
    val syncUpToDate = stringResource(R.string.sync_playlist_up_to_date)
    val syncFailed = stringResource(R.string.sync_playlist_failed)
    val detachedDone = stringResource(R.string.detach_playlist_origin_done)
    var sortField by remember { mutableStateOf(LibrarySortField.DATE) }
    var dateAscending by remember { mutableStateOf(false) }
    var nameAscending by remember { mutableStateOf(true) }
    val nameCollator = remember { Collator.getInstance(Locale.CHINA) }
    var grid by remember { mutableStateOf(false) }
    var filtering by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var showCreate by remember { mutableStateOf(false) }
    var showMore by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<DbPlaylist?>(null) }
    val scope = rememberCoroutineScope()
    val sourcesMasterOn by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
    // Effective enabled sources (per-source global switches; empty while the
    // master switch is off) — the sync item below is hidden for playlists
    // whose origin source is currently disabled.
    val globalEnabledRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(ALL_SOURCES.toSet())).collectAsState(initial = formatSources(ALL_SOURCES.toSet()))
    val globalEnabled = if (sourcesMasterOn) parseSourceSet(globalEnabledRaw, ALL_SOURCES.toSet()) else emptySet()
    val playlists by (if (sourcesMasterOn) vm.db.playlistDao().observeAll() else vm.db.playlistDao().observeAllLocal())
        .collectAsState(initial = emptyList())
    val query = filter.trim()
    val visiblePlaylists = if (query.isBlank()) playlists else playlists.filter { it.name.contains(query, ignoreCase = true) }
    val sorted = sortLibraryRows(
        visiblePlaylists, sortField, dateAscending, nameAscending, nameCollator,
        dateOf = { it.createDate },
        nameOf = { it.name },
    )
    // Landscape embedded mode (host SongsScreen already scrolls its tab
    // bar away): this screen's search/count toolbar follows the list too.
    // Standalone and portrait keep the pinned toolbar.
    val landscapeScrollable = scrollableHeader && embedded
    @Composable
    fun playlistsToolbar() {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.playlists_count_fmt, sorted.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            LibrarySortButtons(
                field = sortField,
                dateAscending = dateAscending,
                nameAscending = nameAscending,
                onDateClick = {
                    if (sortField == LibrarySortField.DATE) dateAscending = !dateAscending else sortField = LibrarySortField.DATE
                },
                onNameClick = {
                    if (sortField == LibrarySortField.NAME) nameAscending = !nameAscending else sortField = LibrarySortField.NAME
                },
            )
            if (sourcesMasterOn) {
                IconButton(onClick = { onOpen(Route.ImportPlaylist) }) {
                    Icon(Icons.Filled.CloudDownload, stringResource(R.string.import_label))
                }
            }
            FilterToggleButton(
                active = filtering,
                onClick = {
                    filtering = !filtering
                    if (!filtering) filter = ""
                }
            )
            // 新建歌单 / 切换视图收进「更多」菜单，顶栏只保留常用图标。
            Box {
                IconButton(onClick = { showMore = true }) {
                    Icon(Icons.Filled.MoreHoriz, stringResource(R.string.more))
                }
                DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.new_playlist)) },
                        onClick = { showMore = false; showCreate = true }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.toggle_view)) },
                        onClick = { showMore = false; grid = !grid }
                    )
                }
            }
        }
        if (filtering) {
            FilterTextField(value = filter, onValueChange = { filter = it })
        }
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (!landscapeScrollable) {
                if (!embedded) SearchBarPill(onClick = { onOpen(Route.SearchPage) })
                playlistsToolbar()
            }
            if (sorted.isEmpty()) {
                // Nothing to scroll in landscape: keep header pinned so
                // the host tabs / toolbar stay reachable.
                if (landscapeScrollable) {
                    headerContent?.invoke()
                    playlistsToolbar()
                }
                if (query.isNotBlank()) EmptySongsState(stringResource(R.string.no_results), bigIcon = Icons.Filled.QueueMusic)
                else Column(Modifier.fillMaxWidth().padding(top = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.QueueMusic, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.playlists_empty), style = MaterialTheme.typography.bodyLarge)
                }
            } else if (grid) {
                val cols = LocalWindowAdaptive.current.playlistGridColumns
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp)) {
                    if (landscapeScrollable) {
                        item(key = "__playlists_header__") {
                            Column {
                                headerContent?.invoke()
                                playlistsToolbar()
                            }
                        }
                    }
                    items(sorted.chunked(cols)) { chunk ->
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            chunk.forEach { p ->
                            Column(Modifier.weight(1f).clickable { onOpen(Route.DbPlaylistRoute(p.id, p.name)) }) {
                                PlaylistCover(vm, p.id, p.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(1f))
                                Spacer(Modifier.height(6.dp))
                                Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                sourceLabelOf(p.originSource)?.let {
                                    Text(stringResource(R.string.playlist_origin_fmt, it), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            }
                            repeat(cols - chunk.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            } else {
                AdaptiveItemsColumn(sorted, LocalWindowAdaptive.current.songListColumns, Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 88.dp), key = { it.id }, header = if (landscapeScrollable) ({ headerContent?.invoke(); playlistsToolbar() }) else null) { p: DbPlaylist ->
                        var menu by remember(p.id) { mutableStateOf(false) }
                        // Half-width landscape cells: shrink the cover
                        // (52->44->36dp) so the name/subtitle column keeps
                        // most of the width; the MoreVert menu stays on the
                        // right end of the text column.
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val coverDp = when {
                                maxWidth < 300.dp -> 36.dp
                                maxWidth < 360.dp -> 44.dp
                                else -> 52.dp
                            }
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpen(Route.DbPlaylistRoute(p.id, p.name)) }.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                PlaylistCover(vm, p.id, p.thumbnailUrl, Modifier.size(coverDp))
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                                    val originLabel = sourceLabelOf(p.originSource)
                                    if (originLabel != null) {
                                        Text(
                                            stringResource(R.string.playlist_origin_fmt, originLabel) + (p.author?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                                        )
                                    } else if (!p.author.isNullOrBlank()) {
                                        Text(p.author ?: "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Box {
                                    IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.menu)) }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text(stringResource(R.string.open)) }, onClick = { menu = false; onOpen(Route.DbPlaylistRoute(p.id, p.name)) })
                                    // Hidden while the playlist's origin source is disabled
                                    // (its plugin is unloaded); PlaylistService also guards the sync.
                                    if (p.originSource in globalEnabled.map { it.name } && !p.originId.isNullOrBlank()) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.sync_playlist)) }, onClick = {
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
                                    if (!p.originSource.isNullOrBlank() && !p.originId.isNullOrBlank()) {
                                        DropdownMenuItem(text = { Text(stringResource(R.string.detach_playlist_origin)) }, onClick = {
                                            menu = false
                                            scope.launch(Dispatchers.IO) {
                                                vm.detachPlaylistOrigin(p.id)
                                                withContext(Dispatchers.Main) {
                                                    Toast.makeText(ctx, detachedDone, Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        })
                                    }
                                    DropdownMenuItem(text = { Text(stringResource(R.string.rename_playlist)) }, onClick = { menu = false; renameTarget = p })
                                    DropdownMenuItem(text = { Text(stringResource(R.string.delete)) }, onClick = {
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
    }

    if (showCreate) {
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text(stringResource(R.string.new_playlist)) },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("名称") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (newName.isNotBlank()) scope.launch(Dispatchers.IO) { vm.createPlaylist(newName.trim()) }
                    newName = ""; showCreate = false
                }) { Text(stringResource(R.string.create)) }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    val renameP = renameTarget
    if (renameP != null) {
        var draft by remember(renameP.id) { mutableStateOf(renameP.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(stringResource(R.string.rename_playlist)) },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it }, label = { Text(stringResource(R.string.playlist_name)) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = draft.isNotBlank(), onClick = {
                    scope.launch(Dispatchers.IO) { vm.renamePlaylist(renameP.id, draft.trim()) }
                    renameTarget = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
fun SongDbList(items: List<SongItem>, vm: AppViewModel, controller: MediaController?, onPlay: (List<SongItem>, Int) -> Unit, onOpen: (Route) -> Unit, songSelectionMemory: MutableMap<String, Boolean>? = null, filterQuery: String = "", headerContent: (@Composable () -> Unit)? = null) {
    // The selected row is remembered by song identity in process memory so a
    // detail round-trip (or tab switch) restores the exact previous highlight.
    var selectedKey by remember {
        mutableStateOf(
            songSelectionMemory?.entries?.firstOrNull { it.value == true }?.key?.takeIf { key -> items.any { it.mediaId() == key } }
        )
    }
    if (songSelectionMemory != null) {
        LaunchedEffect(selectedKey) {
            songSelectionMemory.keys.toList().forEach { if (songSelectionMemory[it] == true) songSelectionMemory.remove(it) }
            if (selectedKey != null) songSelectionMemory[selectedKey!!] = true
        }
    }
    var infoSongItem by remember { mutableStateOf<SongItem?>(null) }
    val enrichedItems by produceState(items, items) {
        value = vm.withArtistNames(items)
    }
    val visibleItems = if (filterQuery.isBlank()) enrichedItems else enrichedItems.filter { songMatches(it, filterQuery) }
    Box(Modifier.fillMaxSize()) {
        if (visibleItems.isEmpty() && filterQuery.isNotBlank()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.no_results)) }
        } else AdaptiveItemsColumn(visibleItems, LocalWindowAdaptive.current.songListColumns, Modifier.fillMaxSize(), key = { it.mediaId() }, header = headerContent) { item ->
                OrigSongRow(
                    item, vm, controller, SongRowVariant.Menu, SUB_SEARCH,
                    onClick = {
                        val mid = item.mediaId()
                        if (selectedKey == mid) infoSongItem = item else selectedKey = mid
                    },
                    onOpen = onOpen, inLibrary = true,
                    selected = selectedKey == item.mediaId(),
                    showPlayMenuItem = true,
                    libraryContext = true
                )
        }
        val infoTarget = infoSongItem
        if (infoTarget != null) {
            SongInfoDialog(vm, infoTarget, { infoSongItem = null }, onOpen, libraryContext = true)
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
    var sortField by remember { mutableStateOf(LibrarySortField.DATE) }
    var dateAscending by remember { mutableStateOf(false) }
    var nameAscending by remember { mutableStateOf(true) }
    val nameCollator = remember { Collator.getInstance(Locale.CHINA) }
    var loaded by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var infoSong by remember { mutableStateOf<SongItem?>(null) }
    var deleteSong by remember { mutableStateOf<SongItem?>(null) }
    var selectedKey by remember { mutableStateOf<String?>(null) }
    val deleteFailedStr = stringResource(R.string.delete_failed)
    val addedAllFmt = stringResource(R.string.added_all_to_library_fmt)
    val scope = rememberCoroutineScope()
    val deleteConsentLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            refresh++
            deleteSong?.let { removeFromQueueByMediaId(controller, it.mediaId()) }
        }
    }
    val songs by produceState<List<SongItem>>(emptyList(), granted, refresh) {
        value = if (!granted) emptyList() else try { vm.localSongs() } catch (e: Exception) { emptyList() }
        loaded = true
    }
    val filtered = sortLibraryRows(
        if (filter.isBlank()) songs else songs.filter { item ->
            item.title.contains(filter, ignoreCase = true) ||
                artistTextOf(item).contains(filter, ignoreCase = true) ||
                (item.album?.title?.contains(filter, ignoreCase = true) == true)
        },
        sortField, dateAscending, nameAscending, nameCollator,
        dateOf = { it.dateAdded },
        nameOf = { it.title },
    )
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, stringResource(R.string.back)) }
            Text(stringResource(R.string.local_songs), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (granted) {
                LibrarySortButtons(
                    field = sortField,
                    dateAscending = dateAscending,
                    nameAscending = nameAscending,
                    onDateClick = {
                        if (sortField == LibrarySortField.DATE) dateAscending = !dateAscending else sortField = LibrarySortField.DATE
                    },
                    onNameClick = {
                        if (sortField == LibrarySortField.NAME) nameAscending = !nameAscending else sortField = LibrarySortField.NAME
                    },
                )
                FilterToggleButton(active = filtering, onClick = {
                    filtering = !filtering
                    if (!filtering) filter = ""
                })
            }
            if (granted && filtered.isNotEmpty()) {
                ListActionsMenu(
                    filtered, stringResource(R.string.local_songs), vm, controller, hideDownload = true,
                    overflowExtra = {
                        val targets = filtered
                        scope.launch(Dispatchers.IO) {
                            val keys = vm.saveSongs(targets)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(ctx, addedAllFmt.format(keys.size), Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    overflowExtraLabelRes = R.string.add_all_to_library,
                    overflowExtraAtBottom = true,
                    onPlayAll = { full -> onPlayList(full, 0) }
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
                    Text(stringResource(R.string.storage_permission_required), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
                    placeholder = { Text(stringResource(R.string.local_search_hint)) }, singleLine = true, shape = RoundedCornerShape(28.dp)
                )
            }
            if (songs.isEmpty() && loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("暂无本地歌曲") }
            } else if (filtered.isEmpty() && loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("无匹配歌曲") }
            } else {
                AdaptiveItemsColumn(filtered, LocalWindowAdaptive.current.songListColumns, Modifier.fillMaxSize(), key = { it.mediaId() }) { item ->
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
        val infoTarget = infoSong
        if (infoTarget != null) {
            val infoMeta by produceState<Pair<String, Long>?>(null, infoTarget.id) {
                value = vm.localFileMeta(infoTarget)
            }
            AlertDialog(
                onDismissRequest = { infoSong = null },
                title = { Text(stringResource(R.string.view_song_info)) },
                text = { LocalSongInfoContent(infoTarget, infoMeta) },
                confirmButton = { TextButton(onClick = { infoSong = null }) { Text(stringResource(R.string.close)) } }
            )
        }
        val deleteTarget = deleteSong
        if (deleteTarget != null) {
            val deleteMeta by produceState<Pair<String, Long>?>(null, deleteTarget.id) {
                value = vm.localFileMeta(deleteTarget)
            }
            AlertDialog(
                onDismissRequest = { deleteSong = null },
                title = { Text(stringResource(R.string.delete_song_title)) },
                text = {
                    Column {
                        LocalSongInfoContent(deleteTarget, deleteMeta)
                        Spacer(Modifier.height(12.dp))
                        Text(stringResource(R.string.delete_song_confirm_body), color = MaterialTheme.colorScheme.error)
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
                                    deleteConsentLauncher.launch(IntentSenderRequest.Builder(r.sender).build())
                                }
                                else -> withContext(Dispatchers.Main) {
                                    Toast.makeText(ctx, deleteFailedStr, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }) { Text(stringResource(R.string.delete_song_title)) }
                },
                dismissButton = { TextButton(onClick = { deleteSong = null }) { Text(stringResource(R.string.cancel)) } }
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
    val importSteps = stringArrayResource(R.array.import_steps)
    val importedTitle = stringResource(R.string.imported_playlist)
    val unrecognizedError = stringResource(R.string.import_unrecognized)
    val importable by produceState<List<Source>>(emptyList()) {
        value = try { vm.importableSources() } catch (e: Exception) { emptyList() }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        OrigTopBar(stringResource(R.string.import_playlist_title), onBack)
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text(stringResource(R.string.import_howto_title), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                importSteps.forEach {
                    Text(it, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(6.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.import_supported_platforms), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    importable.forEach { src ->
                        val badge = SourceClients.descriptorInfoOf(src, null)?.badge
                        if (badge != null) {
                            PlatformBadge(badge.letter, Color(badge.backgroundArgb), Color(badge.foregroundArgb))
                        } else {
                            PlatformBadge("?", Color.Gray, Color.White)
                        }
                    }
                }
            }
        }
        OutlinedTextField(
            value = url, onValueChange = { url = it; error = null },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            placeholder = { Text(stringResource(R.string.import_link_hint)) }, singleLine = true, shape = RoundedCornerShape(12.dp)
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { clipboard.getText()?.text?.let { url = it } },
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(50)
            ) { Text(stringResource(R.string.import_paste_link)) }
            Button(
                onClick = {
                    importing = true
                    scope.launch(Dispatchers.IO) {
                        val id = try { vm.importPlaylistByUrl(url.trim()) } catch (e: Exception) { null }
                        withContext(Dispatchers.Main) {
                            importing = false
                            if (id != null) onOpen(Route.DbPlaylistRoute(id, importedTitle))
                            else error = unrecognizedError
                        }
                    }
                },
                enabled = url.isNotBlank() && !importing,
                modifier = Modifier.weight(1f), shape = RoundedCornerShape(50)
            ) { Text(if (importing) stringResource(R.string.import_in_progress) else stringResource(R.string.import_label)) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
    }
}
