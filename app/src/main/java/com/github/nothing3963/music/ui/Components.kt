package com.github.nothing3963.music.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.PlaylistInfo
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import androidx.compose.material3.Text
import androidx.media3.common.Player
import com.github.nothing3963.music.playback.MediaItemFactory
import com.github.nothing3963.music.playback.MusicService
import com.github.nothing3963.music.playback.QueueView
import com.github.nothing3963.music.playback.StreamPrefetcher
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.playback.filterNotInQueue
import com.github.nothing3963.music.playback.isInQueue
import com.github.nothing3963.music.playback.metadataQueueSongKey
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.addArtistToBlacklist
import com.github.nothing3963.music.vm.addToPlaylist
import com.github.nothing3963.music.vm.createPlaylist
import com.github.nothing3963.music.vm.detachPlaylistOrigin
import com.github.nothing3963.music.vm.download
import com.github.nothing3963.music.vm.downloadAll
import com.github.nothing3963.music.vm.hasValidLocalFile
import com.github.nothing3963.music.vm.isDownloaded
import com.github.nothing3963.music.vm.refreshSongInfo
import com.github.nothing3963.music.vm.removeFromLibrary
import com.github.nothing3963.music.vm.saveAsPlaylist
import com.github.nothing3963.music.vm.saveSongs
import com.github.nothing3963.music.vm.setPlaylistDefaultSource
import com.github.nothing3963.music.vm.setSongDefaultSource
import com.github.nothing3963.music.vm.syncPlaylist
import com.github.nothing3963.music.vm.toggleLike
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.roundToInt

@Composable
fun OrigTopBar(title: String, onBack: () -> Unit) {
    // Top strip is owned by the host (MainScreen's content top pad, or
    // the Scaffold top-bar pad for detail routes). No side cutout
    // avoidance here: landscape side-edge punch-holes are small and
    // tested fine without a side push (2026-12-25), and portrait top
    // holes are covered by the host's status strip.
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, stringResource(R.string.back)) }
        Text(
            title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Normal,
            modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Shared height of the capsule controls (search pill, pill tab bar,
 *  category chips) so they all line up at exactly the same height. */
internal val CapsuleControlHeight = 32.dp

@Composable
fun SearchBarPill(onClick: () -> Unit, modifier: Modifier = Modifier, horizontalPadding: Dp = 16.dp) {
    // No cutout avoidance on the pill itself: the host page's top
    // strip (status-bar height) already clears a portrait top hole,
    // and a landscape side-edge hole is small enough to sit beside
    // the pill without a side push (tested 2026-12-25).
    Surface(
        onClick = onClick, shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth().padding(horizontal = horizontalPadding)
    ) {
        Row(Modifier.heightIn(min = CapsuleControlHeight).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text("Search", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

const val SUB_ARTIST_ALBUM = 0
const val SUB_DURATION = 1
const val SUB_ARTIST_DURATION = 2
const val SUB_SEARCH = 3
const val SUB_PLAY_COUNT = 4

/**
 * Vertical equalizer fader: drag (or tap) anywhere on the track jumps the
 * thumb to that position; values snap to 0.5 dB steps. Up increases gain.
 */
@Composable
internal fun VerticalEqFader(
    valueDb: Float,
    minDb: Float,
    maxDb: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val range = (maxDb - minDb).takeIf { it > 0f } ?: 1f
    val fraction = ((valueDb - minDb) / range).coerceIn(0f, 1f)
    var trackHeightPx by remember { mutableFloatStateOf(0f) }
    val primary = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val thumbColor = if (enabled) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
    BoxWithConstraints(
        modifier
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }
            .onSizeChanged { trackHeightPx = it.height.toFloat() }
            .pointerInput(enabled, minDb, maxDb) {
                if (!enabled) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.changedToDown() } ?: continue
                        down.consume()
                        fun valueAt(y: Float): Float {
                            val h = trackHeightPx
                            if (h <= 0f) return valueDb
                            val f = 1f - (y / h).coerceIn(0f, 1f)
                            val snapped = ((minDb + f * range) * 2).roundToInt() / 2f
                            return snapped.coerceIn(minDb, maxDb)
                        }
                        onValueChange(valueAt(down.position.y))
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull() ?: break
                            change.consume()
                            if (!change.pressed) {
                                onValueChangeFinished()
                                break
                            }
                            onValueChange(valueAt(change.position.y))
                        }
                    }
                }
            }
    ) {
        val thumbHeight = 20.dp
        val travel = maxHeight - thumbHeight
        // Track
        Box(
            Modifier.align(Alignment.TopCenter)
                .offset(y = thumbHeight / 2)
                .width(4.dp)
                .height(travel)
                .clip(RoundedCornerShape(2.dp))
                .background(trackColor)
        )
        // Active segment between zero position and thumb
        val zeroFrac = ((0f - minDb) / range).coerceIn(0f, 1f)
        val topFrac = minOf(fraction, zeroFrac)
        val segHeight = travel * kotlin.math.abs(fraction - zeroFrac)
        if (segHeight > 0.dp) {
            Box(
                Modifier.align(Alignment.TopCenter)
                    .offset(y = thumbHeight / 2 + travel * topFrac)
                    .width(4.dp)
                    .height(segHeight)
                    .clip(RoundedCornerShape(2.dp))
                    .background(primary)
            )
        }
        // Zero detent tick
        Box(
            Modifier.align(Alignment.TopCenter)
                .offset(y = thumbHeight / 2 + travel * zeroFrac - 1.dp)
                .width(18.dp)
                .height(2.dp)
                .background(MaterialTheme.colorScheme.outline)
        )
        // Thumb
        Box(
            Modifier.align(Alignment.TopCenter)
                .offset(y = travel * (1f - fraction))
                .size(width = 34.dp, height = thumbHeight)
                .clip(RoundedCornerShape(6.dp))
                .background(thumbColor)
        )
    }
}

enum class SongRowVariant { Menu, Play }

@Composable
fun OrigSongRow(
    item: SongItem, vm: AppViewModel, controller: MediaController?,
    variant: SongRowVariant = SongRowVariant.Menu,
    subtitleMode: Int = SUB_ARTIST_ALBUM,
    onClick: () -> Unit, onOpen: (Route) -> Unit,
    queueIndex: Int = -1,
    showDragHandle: Boolean = false,
    dragHandleModifier: Modifier = Modifier,
    playCount: Int? = null,
    hideDownload: Boolean = false,
    inLibrary: Boolean = false,
    onRemoveRecord: (() -> Unit)? = null,
    onLibraryRemoved: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    onDeleteLocal: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    selected: Boolean = false,
    showPlayMenuItem: Boolean = false,
    onPlayNow: (() -> Unit)? = null,
    /** Song info was opened from a library/queue/playlist page (album stays in the library). */
    libraryContext: Boolean = false,
    /** Compact row (short landscape / two-column lists): smaller cover and tighter padding so more rows fit the scarce height. Defaults to the window's lowHeight so existing call sites pick it up automatically; queue keeps its 68dp rows by passing compact=false. */
    compact: Boolean = LocalWindowAdaptive.current.lowHeight
) {
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    val likedSong by vm.db.songDao().observeById(com.github.nothing3963.music.db.dbKeyOf(item)).collectAsState(initial = null)
    val liked = likedSong?.liked == true
    var toast by remember { mutableStateOf<String?>(null) }
    val isCurrent = controller != null && controller.mediaItemCount > 0 &&
        controller.currentMediaItem?.mediaId == item.mediaId()
    val isPlaying = isCurrent && controller.isPlaying
    // Play this song now without replacing the queue: seek to its existing
    // queue entry if present, otherwise insert right after the playing item.
    val playNow: () -> Unit = {
        val c = controller
        if (c == null) {
            onClick()
        } else if (isCurrent) {
            if (c.isPlaying) c.pause() else c.play()
        } else {
            val existingIndex = (0 until c.mediaItemCount)
                .firstOrNull { c.getMediaItemAt(it)?.mediaId == item.mediaId() }
            if (existingIndex != null) {
                c.seekTo(existingIndex, 0L)
                c.play()
            } else if (isInQueue(item, queueMediaIds(c), queueSongKeys(c))) {
                // Same recording from another source: seek to it instead of duplicating.
                val dupIndex = (0 until c.mediaItemCount).firstOrNull { idx ->
                    val mi = c.getMediaItemAt(idx)
                    mi?.mediaId == item.mediaId() || (mi != null && metadataQueueSongKey(mi.mediaMetadata.title?.toString(), mi.mediaMetadata.artist?.toString(), mi.mediaMetadata.albumTitle?.toString()) == com.github.nothing3963.music.db.dbKeyOf(item))
                }
                if (dupIndex != null) {
                    c.seekTo(dupIndex, 0L)
                    c.play()
                }
            } else {
                val wasEmpty = c.mediaItemCount == 0
                val pos = if (wasEmpty) 0 else (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount)
                c.addMediaItem(pos, MediaItemFactory.fromSongItem(item))
                if (wasEmpty) c.prepare()
                c.seekTo(pos, 0L)
                c.play()
            }
        }
    }
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected && !isCurrent) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
            .clickable { onClick() }.padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(if (compact) 40.dp else 52.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            AsyncImage(
                model = item.thumbnailUrl, contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
            )
            if (isCurrent) {
                Box(Modifier.fillMaxSize().background(Color(0xFF6B7280).copy(alpha = 0.55f)))
                Icon(Icons.Filled.Equalizer, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(26.dp))
            }
        }
        Spacer(Modifier.width(if (compact) 8.dp else 12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            val artist = artistTextOf(item)
            val album = item.album?.title
            val dur = fmtDuration(item.duration)
            val sub = when (subtitleMode) {
                SUB_DURATION -> dur
                SUB_ARTIST_DURATION -> listOfNotNull(artist.ifBlank { null }, dur.ifBlank { null }).joinToString(" • ")
                SUB_SEARCH -> listOfNotNull(artist.ifBlank { null }, album, dur.ifBlank { null }).joinToString(" • ")
                SUB_PLAY_COUNT -> listOfNotNull(
                    playCount?.let { stringResource(R.string.play_count_fmt, it) },
                    dur.ifBlank { null }
                ).joinToString(" • ")
                else -> when {
                    !artist.isBlank() && !album.isNullOrBlank() -> "$artist - $album"
                    !artist.isBlank() -> artist
                    !album.isNullOrBlank() -> album
                    else -> ""
                }
            }
            if (sub.isNotBlank()) Text(
                sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (showDragHandle) {
            Box(dragHandleModifier.size(if (compact) 40.dp else 48.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.DragHandle, stringResource(R.string.drag_reorder), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (variant == SongRowVariant.Play) {
            IconButton(
                onClick = playNow,
                modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    if (isPlaying) stringResource(R.string.pause) else stringResource(R.string.play),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.menu)) }
            SongMenuDropdown(
                item = item, vm = vm, controller = controller,
                expanded = menu, onDismiss = { menu = false },
                onOpen = onOpen, queueIndex = queueIndex,
                onSaveRequest = { showSave = true },
                onToast = { toast = it },
                hideDownload = hideDownload,
                inLibrary = inLibrary,
                onRemoveRecord = onRemoveRecord,
                onLibraryRemoved = onLibraryRemoved,
                onShowInfo = onShowInfo,
                onDeleteLocal = onDeleteLocal,
                onRemoveFromPlaylist = onRemoveFromPlaylist,
                onShowGenericInfo = { showInfo = true },
                showPlayMenuItem = showPlayMenuItem,
                onPlayNow = onPlayNow ?: playNow
            )
        }
    }
    if (showSave) SaveToPlaylistDialog(vm, listOf(item)) { showSave = false }
    if (showInfo) SongInfoDialog(vm, item, { showInfo = false }, onOpen, libraryContext = libraryContext)
    toast?.let { msg ->
        LaunchedEffect(msg) { delay(2000); toast = null }
        Box(Modifier.fillMaxWidth().padding(8.dp)) { Text(msg, style = MaterialTheme.typography.labelMedium) }
    }
}

@Composable
internal fun rememberDownloadConfirmer(): suspend (String) -> AppViewModel.DownloadConflictAction {
    val pendingState = remember {
        mutableStateOf<Pair<String, CancellableContinuation<AppViewModel.DownloadConflictAction>>?>(null)
    }
    val pending = pendingState.value
    if (pending != null) {
        val (fileName, cont) = pending
        var editing by remember(pending) { mutableStateOf(false) }
        var nameDraft by remember(pending) { mutableStateOf(fileName) }
        fun resumeAction(action: AppViewModel.DownloadConflictAction) {
            pendingState.value = null
            if (cont.isActive) cont.resume(action)
        }
        AlertDialog(
            onDismissRequest = { resumeAction(AppViewModel.DownloadConflictAction.Cancel) },
            title = { Text(stringResource(R.string.download_file_exists_title)) },
            text = {
                if (editing) {
                    OutlinedTextField(
                        value = nameDraft, onValueChange = { nameDraft = it },
                        label = { Text(stringResource(R.string.file_name)) },
                        singleLine = true
                    )
                } else {
                    Text(stringResource(R.string.download_file_exists_body, fileName))
                }
            },
            confirmButton = {
                if (editing) {
                    TextButton(onClick = {
                        resumeAction(AppViewModel.DownloadConflictAction.Rename(nameDraft.takeIf { it.isNotBlank() }))
                    }) { Text(stringResource(R.string.save)) }
                } else {
                    TextButton(onClick = { resumeAction(AppViewModel.DownloadConflictAction.Overwrite) }) {
                        Text(stringResource(R.string.overwrite_btn))
                    }
                }
            },
            dismissButton = {
                if (editing) {
                    TextButton(onClick = { resumeAction(AppViewModel.DownloadConflictAction.Cancel) }) {
                        Text(stringResource(R.string.cancel))
                    }
                } else {
                    Row {
                        TextButton(onClick = { editing = true }) {
                            Text(stringResource(R.string.rename_btn))
                        }
                        TextButton(onClick = { resumeAction(AppViewModel.DownloadConflictAction.Cancel) }) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                }
            }
        )
    }
    return remember {
        { fileName: String ->
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont: CancellableContinuation<AppViewModel.DownloadConflictAction> ->
                    pendingState.value = fileName to cont
                }
            }
        }
    }
}

@Composable
internal fun SongMenuDropdown(
    item: SongItem, vm: AppViewModel, controller: MediaController?,
    expanded: Boolean, onDismiss: () -> Unit, onOpen: (Route) -> Unit,
    queueIndex: Int = -1, onSaveRequest: () -> Unit, onToast: (String) -> Unit,
    hideDownload: Boolean = false,
    inLibrary: Boolean = false,
    onRemoveRecord: (() -> Unit)? = null,
    onLibraryRemoved: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    onDeleteLocal: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    /** Called with the picked source (null = 自动) after the 音源 submenu selection. */
    onPickDefaultSource: ((Source?) -> Unit)? = null,
    onShowGenericInfo: () -> Unit = {},
    showPlayMenuItem: Boolean = false,
    onPlayNow: (() -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val likedSong by vm.db.songDao().observeById(com.github.nothing3963.music.db.dbKeyOf(item)).collectAsState(initial = null)
    val liked = likedSong?.liked == true
    val toastAdded = stringResource(R.string.added_to_current)
    val toastAlreadyInQueue = stringResource(R.string.already_in_queue)
    val toastNotReady = stringResource(R.string.player_not_ready)
    val toastDownloaded = stringResource(R.string.downloaded)
    val toastDownloadFailed = stringResource(R.string.download_failed)
    val toastSavedLib = stringResource(R.string.saved_to_library)
    val toastRemovedLib = stringResource(R.string.removed_from_library)
    val noDownloadOption by produceState(false, expanded, item) {
        value = expanded && (vm.hasValidLocalFile(item) || vm.isDownloaded(item))
    }
    // Default-source picker shown under "歌曲信息": "音源: 自动/酷我/网易/...".
    // Null = menu closed; otherwise the picked source (null value inside the
    // holder means "auto" is selected). The submenu lists the sources merged
    // into this song's library row (falling back to the current item source).
    var sourceSubmenu by remember(item) { mutableStateOf<Pair<Source?, Boolean>?>(null) }
    val defaultSourceOneStr = stringResource(R.string.default_source_set_one)
    val autoSourceStr = stringResource(R.string.default_source_auto)
    val currentDefaultSource = likedSong?.defaultSource?.let { Source.fromStoredId(it) }
    val mergedSources: List<Source> = likedSong?.let { row ->
        (StreamResolver.candidateOrder + listOf(Source.LOCAL)).distinct()
            .filter { it == Source.LOCAL || StreamResolver.isSourceLoaded(it) }
            .filter { it.name in com.github.nothing3963.music.db.parseSourceIds(row.sourceIds) }
    } ?: listOf(item.source).filter { it == Source.LOCAL || StreamResolver.isSourceLoaded(it) }
    val downloadConfirmer = rememberDownloadConfirmer()
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (showPlayMenuItem && onPlayNow != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.play)) }, onClick = {
                onDismiss()
                onPlayNow.invoke()
            })
        }
        if (queueIndex >= 0) {
            DropdownMenuItem(text = { Text(stringResource(R.string.play_next)) }, onClick = {
                onDismiss()
                controller?.let { c ->
                    val cur = c.currentMediaItemIndex
                    if (queueIndex != cur) c.moveMediaItem(queueIndex, if (queueIndex > cur) cur + 1 else cur)
                }
            })
        } else {
            DropdownMenuItem(text = { Text(stringResource(R.string.play_next)) }, onClick = {
                onDismiss()
                controller?.let { c ->
                    if (isInQueue(item, queueMediaIds(c), queueSongKeys(c))) {
                        onToast(toastAlreadyInQueue)
                    } else {
                        val idx = (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount)
                        c.addMediaItem(idx, MediaItemFactory.fromSongItem(item))
                    }
                }
            })
            DropdownMenuItem(text = { Text(stringResource(R.string.add_to_current)) }, onClick = {
                onDismiss()
                controller?.let { c ->
                    if (isInQueue(item, queueMediaIds(c), queueSongKeys(c))) {
                        onToast(toastAlreadyInQueue)
                    } else {
                        val wasEmpty = c.mediaItemCount == 0
                        c.addMediaItem(MediaItemFactory.fromSongItem(item))
                        if (wasEmpty) c.prepare()
                        onToast(toastAdded)
                    }
                } ?: onToast(toastNotReady)
            })
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.save_to_local_playlist)) }, onClick = {
            onDismiss(); onSaveRequest()
        })
        if (inLibrary) {
            DropdownMenuItem(text = { Text(stringResource(R.string.remove_from_library)) }, onClick = {
                onDismiss()
                val removedKey = com.github.nothing3963.music.db.dbKeyOf(item)
                scope.launch(Dispatchers.IO) {
                    vm.removeFromLibrary(item)
                    withContext(Dispatchers.Main) {
                        controller?.let { c ->
                            val indices = (0 until c.mediaItemCount).filter { idx ->
                                val md = c.getMediaItemAt(idx)?.mediaMetadata
                                com.github.nothing3963.music.db.songKey(
                                    md?.title?.toString().orEmpty(),
                                    com.github.nothing3963.music.db.splitArtistNames(md?.artist?.toString()).firstOrNull(),
                                    md?.albumTitle?.toString()
                                ) == removedKey
                            }
                            indices.asReversed().forEach { c.removeMediaItem(it) }
                        }
                        onToast(toastRemovedLib)
                        onLibraryRemoved?.invoke()
                    }
                }
            })
        } else {
            DropdownMenuItem(text = { Text(stringResource(R.string.add_to_library)) }, onClick = {
                onDismiss()
                scope.launch(Dispatchers.IO) {
                    vm.saveSongs(listOf(item))
                    withContext(Dispatchers.Main) { onToast(toastSavedLib) }
                }
            })
        }
        if (onRemoveRecord != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.remove_record)) }, onClick = {
                onDismiss()
                onRemoveRecord.invoke()
            })
        }
        if (onRemoveFromPlaylist != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.remove_from_playlist)) }, onClick = {
                onDismiss()
                onRemoveFromPlaylist.invoke()
            })
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.view_song_info)) }, onClick = {
            onDismiss()
            if (onShowInfo != null) onShowInfo.invoke() else onShowGenericInfo()
        })
        // 音源 picker: below "歌曲信息". Tapping opens a submenu listing 自动 +
        // every merged source of this song; picking one saves it as the song's
        // default source (播放顺序: 本地 -> 默认音源 -> 候补).
        Box {
            val shownSource = currentDefaultSource?.let {
                if (it == Source.LOCAL) stringResource(R.string.src_local) else sourceLabel(it)
            } ?: autoSourceStr
            DropdownMenuItem(
                text = { Text(stringResource(R.string.song_source_label, shownSource)) },
                onClick = { sourceSubmenu = currentDefaultSource to true },
                trailingIcon = { Icon(Icons.Filled.KeyboardArrowRight, null) }
            )
            val sub = sourceSubmenu
            DropdownMenu(
                expanded = sub != null,
                onDismissRequest = { sourceSubmenu = null },
                modifier = Modifier.padding(start = 8.dp)
            ) {
                DropdownMenuItem(text = { Text(autoSourceStr) }, onClick = {
                    sourceSubmenu = null
                    if (onPickDefaultSource != null) {
                        onPickDefaultSource(null)
                        onDismiss()
                    } else {
                        scope.launch(Dispatchers.IO) {
                            vm.setSongDefaultSource(com.github.nothing3963.music.db.dbKeyOf(item), null)
                            withContext(Dispatchers.Main) { onToast(defaultSourceOneStr) }
                        }
                        onDismiss()
                    }
                }, leadingIcon = { if (currentDefaultSource == null) Icon(Icons.Filled.Check, null) })
                mergedSources.forEach { src ->
                    val label = if (src == Source.LOCAL) stringResource(R.string.src_local) else sourceLabel(src)
                    DropdownMenuItem(text = { Text(label) }, onClick = {
                        sourceSubmenu = null
                        if (onPickDefaultSource != null) {
                            onPickDefaultSource(src)
                            onDismiss()
                        } else {
                            scope.launch(Dispatchers.IO) {
                                vm.setSongDefaultSource(com.github.nothing3963.music.db.dbKeyOf(item), src)
                                withContext(Dispatchers.Main) { onToast(defaultSourceOneStr) }
                            }
                            onDismiss()
                        }
                    }, leadingIcon = { if (currentDefaultSource == src) Icon(Icons.Filled.Check, null) })
                }
            }
        }
        if (onDeleteLocal != null) {
            DropdownMenuItem(text = { Text(stringResource(R.string.delete_song_title)) }, onClick = {
                onDismiss()
                onDeleteLocal.invoke()
            })
        }
        if (queueIndex >= 0) {
            DropdownMenuItem(text = { Text(stringResource(R.string.remove_from_queue)) }, onClick = {
                onDismiss()
                controller?.removeMediaItem(queueIndex)
            })
        }
        if (item.source == Source.YOUTUBE) {
            item.album?.let { album ->
                album.id?.takeIf { it.isNotBlank() }?.let { aid ->
                    DropdownMenuItem(text = { Text(stringResource(R.string.albums)) }, onClick = { onDismiss(); onOpen(Route.Album(aid, album.title)) })
                }
            }
        }
        if (item.source != Source.LOCAL) {
            item.artists.firstOrNull { it.id != null }?.let { a ->
                DropdownMenuItem(text = { Text(stringResource(R.string.artist_name_fmt, a.name)) }, onClick = { onDismiss(); onOpen(Route.OnlineArtist(item.source, a.id!!, a.name, item.thumbnailUrl)) })
            }
        }
        DropdownMenuItem(text = { Text(if (liked) stringResource(R.string.unlike) else stringResource(R.string.like)) }, onClick = {
            onDismiss()
            scope.launch(Dispatchers.IO) { vm.toggleLike(item) }
        })
        if (!hideDownload && !noDownloadOption) {
            DropdownMenuItem(text = { Text(stringResource(R.string.download)) }, onClick = {
                onDismiss()
                vm.download(item, downloadConfirmer) { ok ->
                    if (ok != null) onToast(if (ok) toastDownloaded else toastDownloadFailed)
                }
            })
        }
    }
}

internal fun SongItem.rawIdForRow(): String = id


@Composable
fun SongRow(
    item: SongItem, vm: AppViewModel, controller: MediaController?,
    onClick: () -> Unit, onOpen: (Route) -> Unit, onPlayListIndex: () -> Unit
) {
    OrigSongRow(item, vm, controller, SongRowVariant.Menu, SUB_ARTIST_ALBUM, onClick, onOpen)
}

@Composable
fun SaveToPlaylistDialog(vm: AppViewModel, items: List<SongItem>, onDismiss: () -> Unit) {
    val playlists by vm.db.playlistDao().observeAll().collectAsState(initial = emptyList())
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_to_playlist)) },
        text = {
            // Short landscape windows: cap the list and scroll it, so the
            // dialog never spills off a <500dp-high screen (15 rows at
            // ~44dp plus the header already overflowed).
            val dlgAdaptive = LocalWindowAdaptive.current
            Column(Modifier.heightIn(max = if (dlgAdaptive.lowHeight) 260.dp else 360.dp).verticalScroll(rememberScrollState())) {
                if (creating) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.playlist_name)) }, singleLine = true)
                } else {
                    if (playlists.isEmpty()) Text(stringResource(R.string.no_local_playlists))
                    playlists.take(15).forEach { p ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                scope.launch(Dispatchers.IO) { vm.addToPlaylist(p.id, items) }
                                onDismiss()
                            }.padding(horizontal = 4.dp, vertical = if (dlgAdaptive.lowHeight) 6.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.QueueMusic, null)
                            Spacer(Modifier.width(12.dp))
                            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (creating) TextButton(onClick = {
                if (name.isNotBlank()) scope.launch(Dispatchers.IO) {
                    val pl = vm.createPlaylist(name.trim())
                    vm.addToPlaylist(pl.id, items)
                }
                onDismiss()
            }) { Text(stringResource(R.string.create)) }
        },
        dismissButton = {
            TextButton(onClick = { if (creating) creating = false else creating = true }) {
                Text(if (creating) stringResource(R.string.cancel) else stringResource(R.string.new_playlist))
            }
        }
    )
}

/** Overflow actions for a whole song list: add-all-to-queue / save-as-local-playlist. */
@Composable
fun ListActionsMenu(items: List<SongItem>, title: String, vm: AppViewModel, controller: MediaController?, hideDownload: Boolean = false, overflowExtra: (() -> Unit)? = null, overflowExtraLabelRes: Int = R.string.add_artist_blacklist, overflowExtraAtBottom: Boolean = false, showRefreshAll: Boolean = false, onPlayAll: ((List<SongItem>) -> Unit)? = null, origin: Pair<Source, String>? = null, hideSaveAsLocal: Boolean = false, syncPlaylistId: String? = null, coverUrl: String? = null, onExpandAll: (suspend () -> List<SongItem>)? = null, onFetchAll: (() -> Unit)? = null, fetchingAll: Boolean = false, onLoadMore: (() -> Unit)? = null, loadingMore: Boolean = false, detachPlaylistId: String? = null, playlistDefaultSourceId: String? = null) {
    var menu by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }
    var showBulkDefaultSource by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    /** Batch actions use the full list: when the screen is paginated, fetch all pages first. */
    suspend fun allItems(): List<SongItem> = onExpandAll?.invoke()?.takeIf { it.isNotEmpty() } ?: items
    val toastAdded = stringResource(R.string.added_to_current)
    val toastAlreadyInQueue = stringResource(R.string.already_in_queue)
    val toastNotReady = stringResource(R.string.player_not_ready)
    val toastDownloadingAll = stringResource(R.string.download_all_started)
    val toastAllDoneFmt = stringResource(R.string.download_all_done_fmt)
    val toastSavedPlaylist = stringResource(R.string.saved_as_local_playlist)
    val toastSyncDoneFmt = stringResource(R.string.sync_playlist_done_fmt)
    val toastSyncUpToDate = stringResource(R.string.sync_playlist_up_to_date)
    val toastSyncFailed = stringResource(R.string.sync_playlist_failed)
    val toastDetached = stringResource(R.string.detach_playlist_origin_done)
    val toastRefreshedAllFmt = stringResource(R.string.refreshed_all_fmt)
    val toastBulkDefaultSourceFmt = stringResource(R.string.default_source_set_fmt)
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.list_actions)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (onPlayAll != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.play_all)) }, onClick = {
                    menu = false
                    if (onExpandAll != null) scope.launch(Dispatchers.IO) {
                        val full = allItems()
                        withContext(Dispatchers.Main) { onPlayAll(full) }
                    } else onPlayAll(items)
                })
            }
            if (overflowExtra != null && !overflowExtraAtBottom) {
                DropdownMenuItem(text = { Text(stringResource(overflowExtraLabelRes)) }, onClick = {
                    menu = false
                    overflowExtra.invoke()
                })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.add_to_current)) }, onClick = {
                menu = false
                scope.launch(Dispatchers.IO) {
                    val full = allItems()
                    withContext(Dispatchers.Main) {
                        controller?.let { c ->
                            val toAdd = filterNotInQueue(full.filterNot { StreamResolver.isBlacklisted(it) }, queueMediaIds(c), queueSongKeys(c))
                            if (toAdd.isEmpty()) {
                                toast = toastAlreadyInQueue
                            } else {
                                val wasEmpty = c.mediaItemCount == 0
                                c.addMediaItems(toAdd.map { MediaItemFactory.fromSongItem(it) })
                                if (wasEmpty) {
                                    c.prepare()
                                    StreamPrefetcher.prefetchSongs(toAdd, 0)
                                }
                                toast = toastAdded
                            }
                        } ?: run { toast = toastNotReady }
                    }
                }
            })
            if (!hideDownload) {
                DropdownMenuItem(text = { Text(stringResource(R.string.download_all)) }, onClick = {
                    menu = false
                    toast = toastDownloadingAll
                    scope.launch(Dispatchers.IO) {
                        val full = allItems()
                        vm.downloadAll(full) { okCount, total ->
                            toast = toastAllDoneFmt.format(okCount, total)
                        }
                    }
                })
            }
            if (!hideSaveAsLocal) {
                DropdownMenuItem(text = { Text(stringResource(R.string.save_as_local_playlist)) }, onClick = {
                    menu = false
                    scope.launch(Dispatchers.IO) {
                        val full = allItems()
                        vm.saveAsPlaylist(title, full, origin, coverUrl = coverUrl)
                        // Warm stream URLs for the saved playlist in the background.
                        StreamPrefetcher.prefetchSongs(full)
                        withContext(Dispatchers.Main) { toast = toastSavedPlaylist }
                    }
                })
            }
            if (syncPlaylistId != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.sync_playlist)) }, onClick = {
                    menu = false
                    // Warm the queue's first streams while the network sync runs.
                    controller?.let { c -> StreamPrefetcher.prefetchNext(c, depth = 2) }
                    scope.launch(Dispatchers.IO) {
                        val added = vm.syncPlaylist(syncPlaylistId)
                        withContext(Dispatchers.Main) {
                            toast = when {
                                added < 0 -> toastSyncFailed
                                added == 0 -> toastSyncUpToDate
                                else -> toastSyncDoneFmt.format(added)
                            }
                        }
                    }
                })
            }
            if (detachPlaylistId != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.detach_playlist_origin)) }, onClick = {
                    menu = false
                    scope.launch(Dispatchers.IO) {
                        vm.detachPlaylistOrigin(detachPlaylistId)
                        withContext(Dispatchers.Main) { toast = toastDetached }
                    }
                })
            }
            if (playlistDefaultSourceId != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.set_all_default_source)) }, onClick = {
                    menu = false
                    showBulkDefaultSource = true
                })
            }
            if (overflowExtra != null && overflowExtraAtBottom) {
                DropdownMenuItem(text = { Text(stringResource(overflowExtraLabelRes)) }, onClick = {
                    menu = false
                    overflowExtra.invoke()
                })
            }
            if (showRefreshAll) {
                DropdownMenuItem(text = { Text(stringResource(R.string.refresh_all_song_info)) }, onClick = {
                    menu = false
                    scope.launch(Dispatchers.IO) {
                        val targets = allItems().distinctBy { it.mediaId() }
                        var okCount = 0
                        for (t in targets) {
                            if (vm.refreshSongInfo(t)) okCount++
                        }
                        withContext(Dispatchers.Main) { toast = toastRefreshedAllFmt.format(okCount, targets.size) }
                    }
                })
            }
            if (onFetchAll != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.fetch_all_songs)) }, onClick = {
                    menu = false
                    if (!fetchingAll) onFetchAll.invoke()
                }, enabled = !fetchingAll)
            }
            if (onLoadMore != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.load_more)) }, onClick = {
                    menu = false
                    if (!loadingMore) onLoadMore.invoke()
                }, enabled = !loadingMore)
            }
        }
    }
    if (showBulkDefaultSource) {
        val playlistId = playlistDefaultSourceId
        if (playlistId != null) {
            val bulkSources = (StreamResolver.candidateOrder + DEFAULT_CANDIDATE_ORDER + ALL_SOURCES).distinct()
                .filter { it != Source.LOCAL && StreamResolver.isSourceLoaded(it) }
            val dlgAdaptive = LocalWindowAdaptive.current
            AlertDialog(
                onDismissRequest = { showBulkDefaultSource = false },
                title = { Text(stringResource(R.string.set_all_default_source)) },
                text = {
                    Column(
                        Modifier
                            .heightIn(max = if (dlgAdaptive.lowHeight) 260.dp else 360.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        bulkSources.forEach { src ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    showBulkDefaultSource = false
                                    scope.launch(Dispatchers.IO) {
                                        val ok = vm.setPlaylistDefaultSource(playlistId, src)
                                        withContext(Dispatchers.Main) {
                                            toast = toastBulkDefaultSourceFmt.format(ok)
                                        }
                                    }
                                }.padding(horizontal = 4.dp, vertical = if (dlgAdaptive.lowHeight) 6.dp else 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(sourceLabel(src), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showBulkDefaultSource = false }) { Text(stringResource(R.string.cancel)) } }
            )
        } else {
            showBulkDefaultSource = false
        }
    }
    toast?.let { msg ->
        LaunchedEffect(msg) { delay(2000); toast = null }
        Box(Modifier.fillMaxWidth().padding(8.dp)) { Text(msg, style = MaterialTheme.typography.labelMedium) }
    }
}

/** Play-all pill plus overflow menu (add to queue / save as playlist). */
@Composable
fun ListActionRow(items: List<SongItem>, title: String, vm: AppViewModel, controller: MediaController?, hideDownload: Boolean = false, overflowExtra: (() -> Unit)? = null, overflowExtraLabelRes: Int = R.string.add_artist_blacklist, origin: Pair<Source, String>? = null, hideSaveAsLocal: Boolean = false, syncPlaylistId: String? = null, coverUrl: String? = null, filterActive: Boolean = false, onToggleFilter: (() -> Unit)? = null, onPlayAll: ((List<SongItem>) -> Unit)? = null, onExpandAll: (suspend () -> List<SongItem>)? = null, onFetchAll: (() -> Unit)? = null, fetchingAll: Boolean = false, onLoadMore: (() -> Unit)? = null, loadingMore: Boolean = false, detachPlaylistId: String? = null, playlistDefaultSourceId: String? = null) {
    val scope = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // "Fetch all" always lives in the "..." menu now. "Load more" stays
        // in the row while the play-all pill keeps ~144dp; in narrower rows
        // (e.g. the ~280dp landscape detail left column) it joins fetch-all
        // in the menu so the pill does not collapse into a circle.
        val fixedIcons = 48.dp * ((if (onToggleFilter != null) 1 else 0) + 1)
        val loadWidth = if (onLoadMore != null) 48.dp else 0.dp
        val showLoadMoreInRow = onLoadMore != null && (maxWidth - fixedIcons - loadWidth) >= 144.dp
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = {
                if (onExpandAll != null) scope.launch(Dispatchers.IO) {
                    val full = onExpandAll().takeIf { it.isNotEmpty() } ?: items
                    withContext(Dispatchers.Main) { onPlayAll?.invoke(full) }
                } else onPlayAll?.invoke(items)
            }, shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.weight(1f)
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.play_all), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
            }
        }
        if (onToggleFilter != null) {
            FilterToggleButton(active = filterActive, onClick = onToggleFilter)
        }
        // "Load more" sits immediately left of the "..." overflow menu.
        // "Fetch all" is menu-only now: with a "load more" icon in the row,
        // the cloud-download fetch-all button is redundant here and only
        // crowds narrow landscape rows. It lives in the "..." menu below.
        // "Load more" sits immediately left of the "..." overflow menu when
        // it fits in the row; otherwise ListActionsMenu shows it there.
        if (showLoadMoreInRow) {
            IconButton(onClick = { onLoadMore?.invoke() }, enabled = !loadingMore) {
                if (loadingMore) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.ExpandMore, contentDescription = stringResource(R.string.load_more))
                }
            }
        }
        ListActionsMenu(
            items, title, vm, controller,
            hideDownload = hideDownload,
            overflowExtra = overflowExtra,
            overflowExtraLabelRes = overflowExtraLabelRes,
            origin = origin,
            hideSaveAsLocal = hideSaveAsLocal,
            syncPlaylistId = syncPlaylistId,
            coverUrl = coverUrl,
            onExpandAll = onExpandAll,
            onFetchAll = onFetchAll,
            fetchingAll = fetchingAll,
            onLoadMore = if (showLoadMoreInRow) null else onLoadMore,
            loadingMore = loadingMore,
            detachPlaylistId = detachPlaylistId,
            playlistDefaultSourceId = playlistDefaultSourceId
        )
    }
    }
}

/** Grid density from the appearance setting: SMALL cells -> more columns. */
internal fun gridColumnsFor(style: String): Int = when (style.uppercase()) {
    "SMALL" -> 4
    "LARGE" -> 2
    else -> 3
}

@Composable
fun PlaylistGridCard(p: PlaylistInfo, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable { onClick() }) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            AsyncImage(
                model = p.thumbnailUrl, contentDescription = null,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
                contentScale = ContentScale.Crop
            )
            val badge = fmtPlayCountNet(p.playCount)
            if (badge.isNotBlank()) {
                Surface(
                    color = Color.Black.copy(alpha = 0.45f), shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                ) {
                    Text(badge, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(p.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
}


@Composable
fun LoadingBox(error: String?, onRetry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (error != null) {
            Text(error, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        } else {
            CircularProgressIndicator()
        }
    }
}

internal val artistRemoveScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Blacklists an artist and removes their songs from library/playlists (DB) and the play queue. */
internal fun blacklistArtistEverywhere(vm: AppViewModel, controller: MediaController?, artistName: String) {
    artistRemoveScope.launch {
        vm.addArtistToBlacklist(artistName)
        withContext(Dispatchers.Main) {
            val c = controller ?: return@withContext
            val target = com.github.nothing3963.music.db.normalizeKeyPart(artistName)
            val indices = (0 until c.mediaItemCount).filter { i ->
                val md = c.getMediaItemAt(i)?.mediaMetadata
                val primary = com.github.nothing3963.music.db.splitArtistNames(md?.artist?.toString()).firstOrNull().orEmpty()
                com.github.nothing3963.music.db.normalizeKeyPart(primary) == target
            }
            indices.asReversed().forEach { c.removeMediaItem(it) }
        }
    }
}

@Composable
internal fun EmptySongsState(msg: String, bigIcon: ImageVector) {
    Column(Modifier.fillMaxWidth().padding(top = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(bigIcon, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.height(16.dp))
        Text(msg, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
internal fun PlaylistCover(vm: AppViewModel, pid: String, thumbnailUrl: String?, modifier: Modifier = Modifier) {
    val thumb by produceState(thumbnailUrl, pid) {
        value = thumbnailUrl ?: try {
            vm.db.playlistDao().observeSongs(pid).first().firstOrNull()?.thumbnailUrl
        } catch (e: Exception) { null }
    }
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!thumb.isNullOrBlank()) {
            AsyncImage(model = thumb, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
internal fun MoreAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp).clickable { onClick() }.padding(vertical = 8.dp)) {
        Icon(icon, null, Modifier.size(28.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}


@Composable
internal fun SourceSwitchRow(title: String, checked: Boolean, subtitle: String? = null, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun localizedQualityLabel(label: String): String = when {
    label == "不限" -> stringResource(R.string.quality_unlimited)
    label == "320kbps 以上" -> stringResource(R.string.quality_ultra)
    label.endsWith(" 以下") -> stringResource(R.string.quality_below_fmt, label.removeSuffix(" 以下"))
    else -> label
}

@Composable
internal fun QualityChoiceRow(title: String, options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val selLabel = options.firstOrNull { it.first == selected }?.second?.let { localizedQualityLabel(it) } ?: selected
    Row(
        Modifier.fillMaxWidth().clickable { show = true }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(selLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { (v, label) ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onSelect(v); show = false }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = v == selected, onClick = { onSelect(v); show = false })
                            Spacer(Modifier.width(8.dp))
                            Text(localizedQualityLabel(label))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { show = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
fun BoolSetting(title: String, subtitle: String? = null, key: Preferences.Key<Boolean>, default: Boolean, icon: ImageVector? = null, onChanged: ((Boolean) -> Unit)? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val v by Prefs.flow(ctx, key, default).collectAsState(initial = default)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = v, onCheckedChange = { newValue ->
            scope.launch(Dispatchers.IO) { Prefs.write(ctx, key, newValue) }
            onChanged?.invoke(newValue)
        })
    }
}

@Composable
fun ChoiceSetting(
    title: String, subtitle: String? = null,
    key: Preferences.Key<String>, default: String,
    options: List<String>, icon: ImageVector? = null,
    labelMapper: (String) -> String = { it },
    onChanged: ((String) -> Unit)? = null
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val v by Prefs.flow(ctx, key, default).collectAsState(initial = default)
    var show by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { show = true }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(subtitle ?: labelMapper(v), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { o ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                scope.launch(Dispatchers.IO) { Prefs.write(ctx, key, o) }
                                onChanged?.invoke(o)
                                show = false
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = o == v, onClick = {
                                scope.launch(Dispatchers.IO) { Prefs.write(ctx, key, o) }
                                onChanged?.invoke(o)
                                show = false
                            })
                            Spacer(Modifier.width(8.dp))
                            Text(labelMapper(o))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { show = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }
}

@Composable
internal fun songsTabLabel(tab: SongsTab): String = when (tab) {
    SongsTab.LIBRARY -> stringResource(R.string.songs)
    SongsTab.PLAYLISTS -> stringResource(R.string.playlists)
    SongsTab.LIKED -> stringResource(R.string.tab_liked)
    SongsTab.DOWNLOADS -> stringResource(R.string.download)
    SongsTab.ARTISTS -> stringResource(R.string.artists)
    SongsTab.ALBUMS -> stringResource(R.string.albums)
}

/**
 * 首页「推荐 / 榜单 / 分类」同款切换栏：胶囊形 surfaceVariant 容器 + 圆角可点分段，
 * 选中段填充 primary/onPrimary，未选中段透明/onSurfaceVariant。条目少时等宽平铺填满整条，
 * 放不下时自动切换为横向滚动。歌曲页、历史统计页复用本组件以保持样式一致。
 */
@Composable
internal fun PillTabBar(
    tabs: List<Pair<String, String>>,
    selectedKey: String,
    modifier: Modifier = Modifier,
    tabIcons: Map<String, ImageVector> = emptyMap(),
    compact: Boolean = false,
    onSelect: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
    ) {
        BoxWithConstraints {
            val minTabWidth = 64.dp
            val needed = minTabWidth * tabs.size + 2.dp * (tabs.size - 1).coerceAtLeast(0) + 6.dp
            val fits = maxWidth >= needed
            Row(
                (if (fits) Modifier.fillMaxWidth() else Modifier.horizontalScroll(rememberScrollState()))
                    .heightIn(min = CapsuleControlHeight)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEach { (key, label) ->
                    val sel = key == selectedKey
                    Box(
                        (if (fits) Modifier.weight(1f) else Modifier.widthIn(min = minTabWidth))
                            .heightIn(min = CapsuleControlHeight - 4.dp)
                            .clip(RoundedCornerShape(50))
                            .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .clickable { onSelect(key) }
                            .padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val icon = tabIcons[key]
                            if (icon != null) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(if (compact) 15.dp else 18.dp),
                                    tint = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                label,
                                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 漏斗形过滤按钮：点击切换过滤输入框的显示，激活态用 primary 着色。
 * 歌曲各分页、歌单详情、本地/历史/统计页共用，保持样式一致。
 */
@Composable
internal fun FilterToggleButton(
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(
            Icons.Filled.FilterList,
            contentDescription = stringResource(R.string.filter),
            tint = if (active) MaterialTheme.colorScheme.primary else LocalContentColor.current
        )
    }
}

/**
 * 过滤关键词输入框，占位提示统一用 filter_hint。
 */
@Composable
internal fun FilterTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        singleLine = true,
        placeholder = { Text(stringResource(R.string.filter_hint)) },
        leadingIcon = { Icon(Icons.Filled.FilterList, contentDescription = null) }
    )
}

/** 歌曲是否匹配过滤关键词：标题 / 歌手 / 专辑任一命中即可。 */
internal fun songMatches(song: SongItem, query: String): Boolean {
    if (query.isBlank()) return true
    val q = query.trim()
    if (q.isBlank()) return true
    return song.title.contains(q, ignoreCase = true) ||
        (song.artistText?.contains(q, ignoreCase = true) == true) ||
        song.artists.any { it.name.contains(q, ignoreCase = true) } ||
        (song.album?.title?.contains(q, ignoreCase = true) == true)
}

@Composable
internal fun SongsTabOrderSetting() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val raw by Prefs.flow(ctx, Settings.SongsTabOrder, DEFAULT_SONGS_TAB_ORDER_VALUE).collectAsState(initial = DEFAULT_SONGS_TAB_ORDER_VALUE)
    val ordered = parseSongsTabOrder(raw)
    fun persist(order: List<SongsTab>) {
        scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.SongsTabOrder, formatSongsTabOrder(order)) }
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.songs_tab_order_hint),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        ordered.forEachIndexed { index, tab ->
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("${index + 1}. ${songsTabLabel(tab)}", Modifier.weight(1f))
                IconButton(onClick = { persist(moveSongsTab(ordered, tab, -1)) }, enabled = index > 0) {
                    Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up))
                }
                IconButton(onClick = { persist(moveSongsTab(ordered, tab, 1)) }, enabled = index < ordered.lastIndex) {
                    Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { persist(DEFAULT_SONGS_TAB_ORDER) }) {
                Text(stringResource(R.string.reset_default_order))
            }
        }
    }
}

@Composable
internal fun SectionHeader(text: String) {
    Text(
        text, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
    )
}

fun fmtBytesHelp(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024L * 1024L -> "${bytes / 1024} KB"
    bytes < 1024L * 1024L * 1024L -> "${bytes / 1024 / 1024} MB"
    else -> String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
}

fun hasAudioPermission(ctx: Context): Boolean {
    val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
    return ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED
}

@Composable
internal fun ProfileStat(count: String, label: String, modifier: Modifier = Modifier, horizontal: Boolean = false, onClick: () -> Unit) {
    if (horizontal) {
        Row(modifier.clickable { onClick() }.padding(vertical = 4.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(count, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    } else {
        Column(modifier.clickable { onClick() }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(count, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ProfileNavRow(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 20.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(28.dp))
        Spacer(Modifier.width(20.dp))
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun dayLabel(ts: Long): String {
    val locale = LocalConfiguration.current.locales[0]
    val cal = Calendar.getInstance(locale)
    val today = Calendar.getInstance(locale)
    fun sameDay(a: Calendar, b: Calendar) =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    cal.timeInMillis = ts
    val yesterday = Calendar.getInstance(locale).apply { add(Calendar.DAY_OF_YEAR, -1) }
    return when {
        sameDay(cal, today) -> stringResource(R.string.today)
        sameDay(cal, yesterday) -> stringResource(R.string.yesterday)
        else -> SimpleDateFormat("yyyy年M月d日", locale).format(Date(ts))
    }
}

internal fun queueMediaIds(controller: MediaController): Set<String> =
    (0 until controller.mediaItemCount).mapNotNull { controller.getMediaItemAt(it)?.mediaId }.toSet()

internal fun queueSongKeys(controller: MediaController): Set<String> =
    (0 until controller.mediaItemCount).mapNotNull { controller.getMediaItemAt(it) }.map { mi ->
        metadataQueueSongKey(
            mi.mediaMetadata.title?.toString(),
            mi.mediaMetadata.artist?.toString(),
            mi.mediaMetadata.albumTitle?.toString()
        )
    }.toSet()

internal fun seekToVisibleIndex(c: MediaController, direction: Int) {
    if (StreamResolver.randomMode.value) {
        MusicService.instance?.seekInRandom(direction)
        return
    }
    val mediaIds = (0 until c.mediaItemCount).map { c.getMediaItemAt(it)?.mediaId ?: "" }
    val view = QueueView.build(mediaIds, StreamResolver.globalEnabled, c.currentMediaItemIndex)
    val cur = c.currentMediaItemIndex
    val target = if (direction < 0) {
        view.visibleIndices.lastOrNull { it < cur } ?: -1
    } else {
        view.nextAfter(cur)
    }
    if (target >= 0) {
        c.seekTo(target, 0L)
        c.play()
    } else if (direction > 0) {
        val first = view.visibleIndices.firstOrNull()
        if (first != null && c.repeatMode == Player.REPEAT_MODE_ALL) {
            c.seekTo(first, 0L)
            c.play()
        }
    } else if (direction < 0 && c.repeatMode == Player.REPEAT_MODE_ALL) {
        val last = view.visibleIndices.lastOrNull()
        if (last != null) {
            c.seekTo(last, 0L)
            c.play()
        }
    }
}

internal fun removeFromQueueByMediaId(controller: MediaController?, mediaId: String) {
    val c = controller ?: return
    val indices = (0 until c.mediaItemCount).filter { c.getMediaItemAt(it)?.mediaId == mediaId }
    indices.asReversed().forEach { c.removeMediaItem(it) }
}

@Composable
internal fun PlatformBadge(letter: String, bg: Color, fg: Color) {
    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(bg), contentAlignment = Alignment.Center) {
        Text(letter, color = fg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun OrigChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick, shape = RoundedCornerShape(50),
        color = if (selected) Color(0xFF3E4A63) else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Box(Modifier.heightIn(min = CapsuleControlHeight).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(
                text,
                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}


// ---------- home cache (background-refresh on top of last good data) ----------

/** Decodes Kugou's `data:image/png;base64,...` QR payload into a bitmap. */
internal fun decodeQrImage(dataUri: String?): Bitmap? {
    val payload = dataUri?.substringAfter(',', "")?.takeIf { it.isNotBlank() } ?: return null
    return try {
        val bytes = Base64.decode(payload, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (e: Exception) {
        null
    }
}
