package com.github.nothing3963.music.ui

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import coil3.compose.AsyncImage
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ParsedLyrics
import com.github.nothing3963.music.network.LYRICS_CAPABLE_SOURCES
import com.github.nothing3963.music.network.PublicLyricsSource
import com.github.nothing3963.music.network.formatPublicLyrics
import com.github.nothing3963.music.network.parsePublicLyricsEnabled
import com.github.nothing3963.music.network.parsePublicLyricsOrder
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.playback.EqualizerManager
import com.github.nothing3963.music.playback.MusicService
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.download
import com.github.nothing3963.music.vm.loadLyrics
import com.github.nothing3963.music.vm.hasValidLocalFile
import com.github.nothing3963.music.vm.isDownloaded
import com.github.nothing3963.music.vm.saveSongs
import com.github.nothing3963.music.vm.removeFromLibrary
import com.github.nothing3963.music.vm.toggleLike
import com.github.nothing3963.music.vm.invalidateLyrics
import com.github.nothing3963.music.vm.setLyricsSource
import com.github.nothing3963.music.vm.setLyricsOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Shared artwork area: drag/swipe to skip (same thresholds as narrow),
 * vinyl spin when circular. Reused by wide two-pane shell.
 */
@Composable
private fun CoverDragBox(
    modifier: Modifier,
    mediaId: String?,
    swipeHandled: Boolean,
    onSwipeHandled: (Boolean) -> Unit,
    artwork: String?,
    isCircleCover: Boolean,
    spinAngle: Float,
    controller: MediaController,
    verticalAlignment: Alignment = Alignment.Center
) {
    Box(
        modifier.pointerInput(mediaId) {
            var totalX = 0f
            var totalY = 0f
            detectDragGestures(
                onDragStart = { totalX = 0f; totalY = 0f },
                onDragEnd = {
                    if (!swipeHandled) {
                        val ax = kotlin.math.abs(totalX)
                        val ay = kotlin.math.abs(totalY)
                        val threshold = 80f
                        when {
                            ax >= threshold && ax >= ay -> {
                                seekToVisibleIndex(controller, if (totalX < 0) -1 else 1)
                                onSwipeHandled(true)
                            }
                            ay >= threshold -> {
                                seekToVisibleIndex(controller, if (totalY > 0) -1 else 1)
                                onSwipeHandled(true)
                            }
                        }
                    }
                },
                onDragCancel = { totalX = 0f; totalY = 0f }
            ) { _, dragAmount ->
                if (!swipeHandled) {
                    totalX += dragAmount.x
                    totalY += dragAmount.y
                }
            }
        },
        contentAlignment = verticalAlignment
    ) {
        BoxWithConstraints(contentAlignment = verticalAlignment) {
            val coverSize = minOf(maxWidth, maxHeight) * 0.82f
            Box(
                Modifier.size(coverSize).clip(if (isCircleCover) CircleShape else RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = artwork, contentDescription = null,
                    modifier = Modifier.fillMaxSize().then(if (isCircleCover) Modifier.rotate(spinAngle) else Modifier),
                    contentScale = ContentScale.Crop
                )
                if (artwork.isNullOrBlank()) {
                    Text("◎", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/**
 * Rolling current lyric shown above the cover in cover mode ("上方空白显示
 * 歌词"). Shows the current line large with the previous/next lines faded
 * around it, plus the translation when enabled. Blank (but height-reserved)
 * while loading, or when the track has no lyrics, so the layout never
 * jumps when the lyric arrives or the line changes.
 *
 * Landscape two-pane passes [fillAvailableHeight]: the strip then takes
 * the whole blank above the transport controls, centers the text block
 * in it, and shows extra previous/next lines as the blank grows (the
 * caller weights the strip into the leftover height).
 */
@Composable
private fun CurrentLyricStrip(
    modifier: Modifier,
    loading: Boolean,
    lyrics: ParsedLyrics?,
    position: Long,
    textAlign: TextAlign,
    showTranslation: Boolean,
    onClick: () -> Unit,
    fillAvailableHeight: Boolean = false
) {
    val curIdx = lyrics?.lineIndexAt(position).let { if (it != null && it >= 0) it else 0 }
    val line = lyrics?.lines?.getOrNull(curIdx)
    val horizontal = when (textAlign) {
        TextAlign.End -> Alignment.End
        TextAlign.Start -> Alignment.Start
        else -> Alignment.CenterHorizontally
    }
    val lyricsLabel = stringResource(R.string.view_lyrics)
    BoxWithConstraints(
        modifier.clickable { onClick() }
            .semantics { contentDescription = lyricsLabel },
        // Center the text block in the allocated height (portrait's
        // reserved strip, landscape's weighted blank) even when the
        // block itself is shorter than the box.
        contentAlignment = Alignment.Center
    ) {
        // Context lines that fit the blank: one previous/next pair by
        // default; landscape adds a pair per ~44dp of extra height
        // (two bodyMedium lines + spacers), capped at four pairs.
        val contextPairs = if (fillAvailableHeight && maxHeight.value.isFinite()) {
            val baseDp = 52.dp + if (showTranslation) 18.dp else 0.dp
            val extraPairs = ((maxHeight - baseDp).value.coerceAtLeast(0f) / 44f)
                .toInt().coerceIn(0, 3)
            1 + extraPairs
        } else 1
        Column(
            Modifier.then(if (fillAvailableHeight) Modifier.fillMaxSize() else Modifier),
            horizontalAlignment = horizontal,
            verticalArrangement = Arrangement.Center
        ) {
            for (dist in contextPairs downTo 1) {
                Text(
                    lyrics?.lines?.getOrNull(curIdx - dist)?.text.orEmpty(),
                    textAlign = textAlign,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = when (dist) {
                            1 -> 0.55f
                            2 -> 0.42f
                            3 -> 0.32f
                            else -> 0.24f
                        }
                    ),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
            }
            Text(
                line?.text.orEmpty().ifBlank { if (loading) "…" else " " },
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            if (showTranslation) {
                Text(
                    line?.translation.orEmpty().ifBlank { " " },
                    textAlign = textAlign,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.75f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            for (dist in 1..contextPairs) {
                Spacer(Modifier.height(2.dp))
                Text(
                    lyrics?.lines?.getOrNull(curIdx + dist)?.text.orEmpty(),
                    textAlign = textAlign,
                    modifier = Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                        alpha = when (dist) {
                            1 -> 0.55f
                            2 -> 0.42f
                            3 -> 0.32f
                            else -> 0.24f
                        }
                    ),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Small cover thumb shown with the lyrics in lyrics mode ("显示歌词时显示封面小
 * 图标"): above the lyrics in the wide shell, below them in the narrow shell.
 * Tapping it returns to cover mode.
 */
@Composable
private fun MiniCoverThumb(
    modifier: Modifier,
    artwork: String?,
    isCircleCover: Boolean,
    onClick: () -> Unit
) {
    val coverLabel = stringResource(R.string.view_cover)
    Box(
        modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(56.dp)
                .clip(if (isCircleCover) CircleShape else RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable { onClick() }
                .semantics { contentDescription = coverLabel },
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = artwork, contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            if (artwork.isNullOrBlank()) {
                Text("◎", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Shared lyrics area: loading skeleton, empty state, auto-centred lines.
 * Reused by wide two-pane shell. When [showTranslation] is on (the global
 * "translate lyrics" setting) each line with a provider translation shows
 * it as a smaller secondary line under the original. Lines without a
 * translation keep a blank spacer so toggling never jumps the list height.
 */
@Composable
private fun LyricsBox(
    modifier: Modifier,
    loading: Boolean,
    lyrics: ParsedLyrics?,
    position: Long,
    textAlign: TextAlign,
    showTranslation: Boolean = false
) {
    Box(modifier) {
        if (loading) {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(stringResource(R.string.loading_lyrics), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(24.dp))
                Box(Modifier.width(260.dp).height(18.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                Spacer(Modifier.height(14.dp))
                Box(Modifier.width(180.dp).height(18.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
            }
        } else if (lyrics == null) {
            Text("暂无歌词", Modifier.align(Alignment.Center))
        } else {
            val listState = rememberLazyListState()
            val curIdx = lyrics.lineIndexAt(position)
            LaunchedEffect(curIdx) {
                if (curIdx > 0) {
                    val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == curIdx }
                    val viewportHeight = listState.layoutInfo.viewportSize.height
                    if (info != null && viewportHeight > 0) {
                        val itemCenter = info.offset + info.size / 2
                        listState.animateScrollBy((itemCenter - viewportHeight / 2).toFloat())
                    } else {
                        listState.animateScrollToItem(curIdx)
                    }
                }
            }
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(lyrics.lines) { i, line ->
                    val isCurrent = i == curIdx
                    val translation = if (showTranslation) line.translation?.takeIf { it.isNotBlank() } else null
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 7.dp),
                        horizontalAlignment = when (textAlign) {
                            TextAlign.End -> Alignment.End
                            TextAlign.Start -> Alignment.Start
                            else -> Alignment.CenterHorizontally
                        }
                    ) {
                        Text(
                            line.text.ifBlank { " " },
                            textAlign = textAlign,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        if (showTranslation) {
                            Text(
                                translation ?: " ",
                                textAlign = textAlign,
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, UnstableApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel, controller: MediaController?, tick: Long, onShowQueueTab: () -> Unit = {}, onOpen: (Route) -> Unit) {
    val ctx = LocalContext.current
    val c = controller
    if (c == null || c.mediaItemCount == 0) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.nothing_playing)) }
        return
    }
    val item = c.currentMediaItem
    val title = item?.mediaMetadata?.title?.toString() ?: ""
    val artist = item?.mediaMetadata?.artist?.toString() ?: ""
    val artwork = item?.mediaMetadata?.artworkUri?.toString()
    val tickPosition = if (tick >= 0) c.currentPosition else 0L
    // The parent's 500ms tick quantizes position to up to 0.5s late, so the
    // rolling lyric (and the seek slider) lagged the instant the position
    // jumped — most importantly the auto-resume seek to the persisted
    // position on cold start, which showed the opening line for up to half
    // a second before correcting. Sample the controller at 100ms while
    // playing as the steady-state fallback, and refresh the instant the
    // position jumps via a Player.Listener (seeks, media-item transitions,
    // play/pause transitions), mirroring the mini bar's sampling in
    // MainScreen. seekTo() applies synchronously on the controller, so the
    // user-initiated scrub path already lands immediately.
    var livePosition by remember(item?.mediaId, controller) { mutableLongStateOf(tickPosition) }
    DisposableEffect(controller, item?.mediaId) {
        val ctrl = controller
        if (ctrl == null) {
            onDispose { }
        } else {
            fun refresh() {
                livePosition = if (ctrl.mediaItemCount > 0) ctrl.currentPosition else 0L
            }
            val listener = object : Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int,
                ) {
                    refresh()
                }

                override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                    refresh()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    refresh()
                }

                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    refresh()
                }
            }
            ctrl.addListener(listener)
            refresh()
            onDispose { ctrl.removeListener(listener) }
        }
    }
    LaunchedEffect(controller, item?.mediaId) {
        val ctrl = controller ?: return@LaunchedEffect
        while (true) {
            livePosition = if (ctrl.mediaItemCount > 0) ctrl.currentPosition else 0L
            delay(100)
        }
    }
    // Parent tick is only a fallback seed; the live sample above is what
    // the lyric strip and the slider read.
    val position = livePosition
    // Slow vinyl-style rotation of the disc artwork while playing (18s/rev).
    val playingNow = tick >= 0 && c.isPlaying
    val coverStyle by Prefs.flow(ctx, Settings.PlayCoverStyle, "CIRCLE").collectAsState(initial = "CIRCLE")
    val isCircleCover = coverStyle != "SQUARE"
    val landscapeCoverSide by Prefs.flow(ctx, Settings.LandscapeCoverSide, "LEFT").collectAsState(initial = "LEFT")
    val coverOnLeft = landscapeCoverSide.uppercase() != "RIGHT"
    var spinAngle by remember(item?.mediaId) { mutableFloatStateOf(0f) }
    LaunchedEffect(playingNow, isCircleCover) {
        if (!playingNow || !isCircleCover) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (true) {
            withFrameMillis { frame ->
                val dt = (frame - last).coerceIn(0, 50)
                last = frame
                spinAngle = (spinAngle + dt * 360f / 18000f) % 360f
            }
        }
    }
    val duration = c.duration.takeIf { it > 0 } ?: 0L
    var sliderPos by remember(item?.mediaId, duration) { mutableLongStateOf(position) }
    var scrubbing by remember { mutableStateOf(false) }
    LaunchedEffect(tick, scrubbing) { if (!scrubbing) sliderPos = position }
    val showLyricsDefault by Prefs.flow(ctx, Settings.ShowLyrics, false).collectAsState(initial = false)
    var showLyrics by remember(item?.mediaId, showLyricsDefault) { mutableStateOf(showLyricsDefault) }
    val textAlignPref by Prefs.flow(ctx, Settings.PlayerTextAlignment, "CENTER").collectAsState(initial = "CENTER")
    val playerTextAlign = when (textAlignPref.uppercase()) {
        "START" -> TextAlign.Start
        "END" -> TextAlign.End
        else -> TextAlign.Center
    }
    val scope = rememberCoroutineScope()
    val randomModeOn by StreamResolver.randomMode.collectAsState()
    val (source, rawId) = SongItem.fromMediaId(item?.mediaId ?: "")
    val songItem = SongItem(
        id = rawId, title = title, duration = if (duration > 0) duration / 1000 else -1,
        artists = com.github.nothing3963.music.db.artistRefsFrom(artist),
        album = item?.mediaMetadata?.albumTitle?.toString()?.takeIf { it.isNotBlank() }?.let { AlbumRef(null, it) },
        thumbnailUrl = artwork, source = source,
        artistText = com.github.nothing3963.music.db.normalizeArtistText(artist)
    )
    val likedSong by vm.db.songDao().observeById(com.github.nothing3963.music.db.dbKeyOf(songItem)).collectAsState(initial = null)
    val liked = likedSong?.liked == true
    // Per-song lyrics source/offset live on the song row (lyricsSource /
    // lyricsOffsetMs); the old global Prefs maps were migrated once at
    // startup into these columns.
    val lyricsSourceOverride = likedSong?.lyricsSource
    val publicLyricsMasterOn by Prefs.flow(ctx, Settings.PublicLyricsMasterEnabled, true).collectAsState(initial = true)
    val publicLyricsEnabledRaw by Prefs.flowNullable(ctx, Settings.PublicLyricsEnabled).collectAsState(initial = null)
    val publicLyricsEnabled = if (publicLyricsMasterOn) parsePublicLyricsEnabled(publicLyricsEnabledRaw) else emptySet()
    val publicLyricsOrderRaw by Prefs.flow(ctx, Settings.PublicLyricsOrder, formatPublicLyrics(PublicLyricsSource.DEFAULT_ORDER)).collectAsState(initial = formatPublicLyrics(PublicLyricsSource.DEFAULT_ORDER))
    val publicLyricsOrder = parsePublicLyricsOrder(publicLyricsOrderRaw)
    var showLyricsSourceMenu by remember(item?.mediaId) { mutableStateOf(false) }
    var lyrics by remember(item?.mediaId, lyricsSourceOverride) { mutableStateOf<ParsedLyrics?>(null) }
    var lyricsLoading by remember(item?.mediaId, lyricsSourceOverride) { mutableStateOf(false) }
    // Whether the lyrics currently shown were fetched with the duration
    // known; an unknown-duration fetch (auto-resume before READY) may have
    // picked a wrong-version timeline and is refetched once known.
    var lyricsKnown by remember(item?.mediaId, lyricsSourceOverride) { mutableStateOf(false) }
    val toastDownloaded = stringResource(R.string.downloaded)
    val toastDownloadFailed = stringResource(R.string.download_failed)
    val toastSavedLib = stringResource(R.string.saved_to_library)
    val toastRemovedLib = stringResource(R.string.removed_from_library)
    val toastLyricsUnavailable = stringResource(R.string.lyrics_source_unavailable)
    var showMore by remember { mutableStateOf(false) }
    val playingNoDownload by produceState(false, item?.mediaId, showMore) {
        value = showMore && (vm.hasValidLocalFile(songItem) || vm.isDownloaded(songItem))
    }
    val downloadConfirmer = rememberDownloadConfirmer()
    var showInfo by remember { mutableStateOf(false) }
    var showSave by remember { mutableStateOf(false) }
    var showTempo by remember { mutableStateOf(false) }
    var showEqualizer by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var sleepMins by remember(item?.mediaId) { mutableIntStateOf(0) }
    val translate by Prefs.flow(ctx, Settings.TranslateLyrics, false).collectAsState(initial = false)
    val coverToggleDesc = stringResource(if (isCircleCover) R.string.cover_style_square else R.string.cover_style_circle)
    var toast by remember { mutableStateOf<String?>(null) }
    var swipeHandled by remember(item?.mediaId) { mutableStateOf(false) }
    LaunchedEffect(item?.mediaId) { swipeHandled = false }
    LaunchedEffect(showLyrics, item?.mediaId, lyricsSourceOverride, duration > 0) {
        // Always fetch: cover mode shows the current lyric line above the
        // cover, so lyrics are needed even before the user opens the full
        // lyrics view (the old gate only fetched once showLyrics was on).
        // The fetch also reruns when the player first reports the real
        // duration: a fetch started before that (auto-resume) picked its
        // lyric version without the duration and can be misaligned for the
        // whole track; the service keeps the two cache entries separate.
        // No in-flight guard here: this effect restarts when the duration
        // becomes known, and the restarted invocation must fetch even if
        // the cancelled predecessor has not run its finally yet —
        // early-returning on lyricsLoading would leave the strip blank
        // until an unrelated key change (e.g. opening the lyrics view)
        // retriggered the effect. The service dedupes concurrent fetches
        // with the same cache key.
        if (lyrics != null && !(duration > 0 && !lyricsKnown)) return@LaunchedEffect
        lyricsLoading = true
        try {
            // Cover mode shows the rolling strip from this state, so a
            // null result must not leave it blank forever (the null is not
            // cached, but nothing would re-run this effect on its own).
            // Retry a few times on a short backoff before giving up for
            // this composition; once a non-null timeline lands, the
            // duration-known refetch above still replaces it if needed.
            var fetched = try { vm.loadLyrics(songItem, lyricsSourceOverride) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { null }
            var attempt = 0
            while (fetched == null && isActive && attempt < 4) {
                attempt++
                delay(2000L * attempt)
                if (!isActive) break
                fetched = try { vm.loadLyrics(songItem, lyricsSourceOverride) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { null }
            }
            if (!isActive) return@LaunchedEffect
            lyrics = fetched
            lyricsKnown = songItem.duration > 0
            if (fetched == null && !lyricsSourceOverride.isNullOrBlank() && !lyricsSourceOverride.equals("AUTO", ignoreCase = true)) {
                toast = toastLyricsUnavailable
            }
        } finally {
            lyricsLoading = false
        }
    }
    // Lyrics-vs-audio offset (ms) is stored per song: positive delays the
    // lyrics (line changes later), negative advances them.
    val lyricsOffsetMs = likedSong?.lyricsOffsetMs ?: 0
    var showLyricsOffset by remember(item?.mediaId) { mutableStateOf(false) }
    var lyricsOffsetDraft by remember(item?.mediaId, showLyricsOffset) { mutableIntStateOf(lyricsOffsetMs) }
    val effectiveLyricPosition = remember(position, lyricsOffsetMs) {
        (position + lyricsOffsetMs.toLong()).coerceAtLeast(0L)
    }
    LaunchedEffect(sleepMins, item?.mediaId) {
        if (sleepMins > 0) {
            delay(sleepMins * 60_000L)
            c.pause()
            sleepMins = 0
        }
    }

    val adaptive = LocalWindowAdaptive.current
    val twoPane = adaptive.twoPanePlayer
    val navBottom = navigationBarBottomDp()
    // Lyrics action row under the lyrics list (both shells): lyrics-source
    // switch next to the translate toggle. Picking a provider stores a
    // per-song override (AUTO clears it) and the fetch effect above
    // refetches from that single provider; the mini bar reads the same
    // override so rolling lyrics stay in sync.
    val lyricsActions: @Composable () -> Unit = {
        val switchLabel = stringResource(R.string.lyrics_source_switch)
        val autoLabel = stringResource(R.string.lyrics_source_auto)
        val lrcLibLabel = stringResource(R.string.lyrics_source_lrclib)
        val amllLabel = stringResource(R.string.lyrics_source_amll)
        val karalyrLabel = stringResource(R.string.lyrics_source_karalyr)
        val lastWaveLabel = stringResource(R.string.lyrics_source_lastwave)
        val lrcmuxLabel = stringResource(R.string.lyrics_source_lrcmux)
        val options = buildList {
            add("AUTO" to autoLabel)
            for (lib in publicLyricsOrder) {
                if (lib !in publicLyricsEnabled) continue
                when (lib) {
                    PublicLyricsSource.AMLL -> add(lib.name to amllLabel)
                    PublicLyricsSource.KARALYR -> add(lib.name to karalyrLabel)
                    PublicLyricsSource.LASTWAVE -> add(lib.name to lastWaveLabel)
                    PublicLyricsSource.LRCMUX -> add(lib.name to lrcmuxLabel)
                    PublicLyricsSource.LRCLIB -> add(lib.name to lrcLibLabel)
                }
            }
            // Candidate sources in the user's candidate order (including the
            // song's own source at its candidate position).
            val candidateOrder = (StreamResolver.candidateOrder + DEFAULT_CANDIDATE_ORDER).distinct()
            for (cand in listOfNotNull(source.takeIf { it in LYRICS_CAPABLE_SOURCES }) + candidateOrder) {
                if (cand == Source.LOCAL || cand !in LYRICS_CAPABLE_SOURCES) continue
                add(cand.storedId to sourceLabel(cand))
            }
        }.distinctBy { it.first.uppercase() }
        val overrideKey = lyricsSourceOverride?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != "AUTO" }
        // AUTO stays selected whenever no per-song override is stored; the
        // provider that actually answered is not a user pick.
        val selectedKey = overrideKey ?: "AUTO"
            Box {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showLyricsSourceMenu = true }) {
                    Icon(
                        Icons.Filled.SwapHoriz, switchLabel,
                        tint = if (overrideKey != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { showLyricsOffset = true }) {
                    Icon(
                        Icons.Filled.Tune, stringResource(R.string.lyrics_offset_title),
                        tint = if (lyricsOffsetMs != 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.TranslateLyrics, !translate) } }) {
                    Icon(Icons.Filled.Translate, stringResource(R.string.translate_lyrics), tint = if (translate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            DropdownMenu(expanded = showLyricsSourceMenu, onDismissRequest = { showLyricsSourceMenu = false }) {
                options.forEach { (value, label) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            showLyricsSourceMenu = false
                            scope.launch(Dispatchers.IO) {
                                // Picking AUTO clears the cached binding so the
                                // automatic chain re-resolves instead of reusing
                                // the timeline a previous pick left behind.
                                if (value.equals("AUTO", ignoreCase = true)) {
                                    vm.invalidateLyrics(songItem.mediaId())
                                }
                                vm.setLyricsSource(com.github.nothing3963.music.db.dbKeyOf(songItem), value)
                            }
                        },
                        leadingIcon = { if (selectedKey == value.uppercase()) Icon(Icons.Filled.Check, null) }
                    )
                }
            }
        }
    }
    // Shared control column (title/artist/buttons/slider/transport) used by
    // both the narrow single-column shell and the wide two-pane shell.
    val controlColumn: @Composable (Modifier) -> Unit = { colModifier ->
    Column(colModifier) {
        Text(
            title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            textAlign = playerTextAlign, modifier = Modifier.fillMaxWidth(), maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Text(
            artist, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = playerTextAlign, modifier = Modifier.fillMaxWidth()
                .then(if (source != Source.LOCAL && songItem.artists.firstOrNull()?.id != null) Modifier.clickable {
                    val a = songItem.artists.first()
                    onOpen(Route.OnlineArtist(source, a.id!!, a.name, songItem.thumbnailUrl))
                } else Modifier),
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        val lowH = LocalWindowAdaptive.current.lowHeight
        Spacer(Modifier.height(if (lowH) 6.dp else 14.dp))
        Row(Modifier.fillMaxWidth().heightIn(min = if (lowH) 40.dp else 48.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onShowQueueTab() }) { Icon(Icons.Filled.QueueMusic, stringResource(R.string.now_playing)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showLyrics = !showLyrics }) {
                    Icon(
                        Icons.Filled.Subtitles, stringResource(R.string.lyrics),
                        tint = if (showLyrics) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.PlayCoverStyle, if (isCircleCover) "SQUARE" else "CIRCLE") }
                    },
                    modifier = Modifier.semantics { contentDescription = coverToggleDesc }
                ) {
                    Box(
                        Modifier.size(22.dp)
                            .clip(if (isCircleCover) RoundedCornerShape(5.dp) else CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface)
                    )
                }
                IconButton(onClick = { showSleep = true }) {
                    Icon(
                        Icons.Filled.Schedule, stringResource(R.string.sleep_timer),
                        tint = if (sleepMins > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = { showMore = true }) { Icon(Icons.Filled.MoreHoriz, stringResource(R.string.more)) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Slider(
            value = sliderPos.toFloat(),
            onValueChange = { scrubbing = true; sliderPos = it.toLong() },
            onValueChangeFinished = { c.seekTo(sliderPos); scrubbing = false },
            valueRange = 0f..(duration.toFloat().coerceAtLeast(1f))
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmtDuration(sliderPos / 1000), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(fmtDuration(duration / 1000), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(if (lowH) 2.dp else 10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { scope.launch(Dispatchers.IO) { vm.toggleLike(songItem) } }) {
                Icon(
                    if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, stringResource(R.string.like),
                    tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(onClick = { seekToVisibleIndex(c, -1) }) { Icon(Icons.Filled.SkipPrevious, stringResource(R.string.previous), Modifier.size(32.dp)) }
            Box(
                Modifier.size(if (lowH) 52.dp else 64.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { if (c.isPlaying) c.pause() else c.play() },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (c.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(R.string.play_pause), Modifier.size(if (lowH) 30.dp else 36.dp))
            }
            IconButton(onClick = { seekToVisibleIndex(c, 1) }) { Icon(Icons.Filled.SkipNext, stringResource(R.string.next), Modifier.size(32.dp)) }
            IconButton(onClick = {
                // Four-position cycle: off -> all -> one -> random -> off.
                // Random mode carries its own progression (MusicService), so
                // the native repeat stays OFF while it is on; leaving it
                // clears the snapshot and restores the plain playlist view.
                if (randomModeOn) {
                    StreamResolver.randomMode.value = false
                    StreamResolver.randomSnapshot = null
                    StreamResolver.randomSnapshotMediaIds = null
                    c.repeatMode = Player.REPEAT_MODE_OFF
                    MusicService.instance?.rebuildQueueView()
                    MusicService.instance?.saveQueue()
                } else when (c.repeatMode) {
                    Player.REPEAT_MODE_OFF -> c.repeatMode = Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> c.repeatMode = Player.REPEAT_MODE_ONE
                    else -> {
                        c.repeatMode = Player.REPEAT_MODE_OFF
                        StreamResolver.randomMode.value = true
                        StreamResolver.randomSnapshot = null
                        StreamResolver.randomSnapshotMediaIds = null
                        MusicService.instance?.rebuildQueueView()
                        MusicService.instance?.saveQueue()
                        scope.launch(Dispatchers.IO) {
                            StreamResolver.loadTodayCounts(ctx)
                            withContext(Dispatchers.Main) {
                                MusicService.instance?.rebuildQueueView()
                            }
                        }
                    }
                }
            }) {
                Icon(
                    if (randomModeOn) Icons.Filled.Shuffle
                    else if (c.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne
                    else Icons.Filled.Repeat,
                    if (randomModeOn) stringResource(R.string.random_mode) else stringResource(R.string.repeat_mode),
                    tint = if (!randomModeOn && c.repeatMode == Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )
            }
        }
        Spacer(Modifier.height(if (lowH) 8.dp else 20.dp))
    }
    }

    if (twoPane) {
        // Wide/landscape: the artwork side is the main display (big cover,
        // or the full lyrics list in lyrics mode); the controls side sits
        // at the bottom with the complementary info above it — the current
        // lyric line while the cover is showing, a small cover thumb while
        // the lyrics list is showing. Both modes fetch lyrics.
        // Settings.LandscapeCoverSide picks which side the artwork sits on;
        // the showLyrics toggle switches the pane between the two modes.
        val artworkPane: @Composable (Modifier) -> Unit = { paneModifier ->
            Column(paneModifier) {
                if (!showLyrics) {
                    CoverDragBox(
                        Modifier.fillMaxWidth().weight(1f),
                        item?.mediaId, swipeHandled, { value -> swipeHandled = value },
                        artwork, isCircleCover, spinAngle, c
                    )
                } else {
                    LyricsBox(
                        Modifier.weight(1f).fillMaxWidth(),
                        lyricsLoading, lyrics, effectiveLyricPosition, playerTextAlign,
                        showTranslation = translate
                    )
                    lyricsActions()
                }
            }
        }
        // Complementary display above the transport controls on the
        // right pane: cover mode -> the rolling current lyric line;
        // lyrics mode -> a small cover thumb (tap returns to cover).
        // ColumnScope receiver so the lyric strip can weight itself into
        // the blank above the controls.
        val controlsTopSlot: @Composable ColumnScope.() -> Unit = {
            if (!showLyrics) {
                // Fill the whole blank above the controls: the strip
                // centers its text in that height and shows more
                // context lines the taller the blank is.
                CurrentLyricStrip(
                    Modifier.weight(1f).fillMaxWidth(),
                    lyricsLoading, lyrics, effectiveLyricPosition, playerTextAlign,
                    showTranslation = translate,
                    onClick = { showLyrics = true },
                    fillAvailableHeight = true
                )
            } else {
                MiniCoverThumb(
                    Modifier.padding(top = 6.dp, bottom = 10.dp),
                    artwork, isCircleCover,
                    onClick = { showLyrics = false }
                )
            }
        }
        val controlsPane: @Composable (Modifier) -> Unit = { paneModifier ->
            // Short landscape: scrollable column so the transport row
            // stays reachable instead of being clipped off the bottom.
            // fillMaxHeight keeps the bottom-anchored look when it fits;
            // Spacer(weight) inside a scrollable Column would collapse to
            // zero (unbounded height), so use BoxWithConstraints instead.
            // Cover mode: the lyric strip sits above the controls in the
            // remaining blank area; scrolling is unnecessary there because
            // controls stay visible below the strip even at low heights
            // (the cover on the left keeps the big display). Lyrics mode
            // keeps the scrollable column so the little cover thumb on top
            // never clips the transport row at very short heights.
            val lowH = LocalWindowAdaptive.current.lowHeight
            if (lowH && showLyrics) {
                Column(paneModifier.fillMaxHeight().verticalScroll(rememberScrollState())) {
                    controlsTopSlot()
                    Spacer(Modifier.height(8.dp))
                    controlColumn(Modifier.fillMaxWidth())
                }
            } else {
                Column(paneModifier.fillMaxHeight()) {
                    controlsTopSlot()
                    // Cover mode: the weighted lyric strip already fills
                    // the blank. Lyrics mode: keep pushing the controls
                    // to the bottom.
                    if (showLyrics) Spacer(Modifier.weight(1f))
                    else Spacer(Modifier.height(MaterialTheme.typography.titleMedium.lineHeight.value.dp))
                    controlColumn(Modifier.fillMaxWidth())
                }
            }
        }
        // Landscape: no side cutout avoidance on either pane (small
        // punch-hole on a short edge is fine under cover art and
        // beside controls; tested 2026-12-25). Only the gesture-bar
        // bottom inset is shared, so transport never sits under it.
        Row(Modifier.fillMaxSize().padding(bottom = navBottom)) {
            if (coverOnLeft) {
                artworkPane(Modifier.weight(1f).fillMaxHeight())
                Spacer(Modifier.width(24.dp))
                controlsPane(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 20.dp))
            } else {
                controlsPane(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 20.dp))
                Spacer(Modifier.width(24.dp))
                artworkPane(Modifier.weight(1f).fillMaxHeight())
            }
        }
    } else
    Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, bottom = navBottom)) {
        if (!showLyrics) {
            CoverDragBox(
                Modifier.weight(1f).fillMaxWidth(),
                item?.mediaId, swipeHandled, { value -> swipeHandled = value },
                artwork, isCircleCover, spinAngle, c,
                // Portrait shell: sit the cover near the bottom of its
                // weighted area instead of dead-center, so it reads as
                // resting just above the lyric strip instead of floating
                // high. The drag box still spans the full area.
                verticalAlignment = Alignment.BottomCenter
            )
            // Cover bottom -> title gap: the strip reserves only the
            // previous/current/next lines, so with Arranged.Center the
            // bottom padding is one line; then a spacer to the title.
            Spacer(Modifier.height(4.dp))
            CurrentLyricStrip(
                Modifier.fillMaxWidth().heightIn(min = 62.dp),
                lyricsLoading, lyrics, effectiveLyricPosition, playerTextAlign,
                showTranslation = translate,
                onClick = { showLyrics = true }
            )
            // Blank band between the lyric strip and the title below:
            // one full lyric-current-line height (titleMedium line height)
            // left empty so the rolling lines never crowd the song title.
            // The weighted cover area above absorbs the difference.
            Spacer(Modifier.height(MaterialTheme.typography.titleMedium.lineHeight.value.dp))
        } else {
            LyricsBox(
                Modifier.weight(1f).fillMaxWidth(),
                lyricsLoading, lyrics, effectiveLyricPosition, playerTextAlign,
                showTranslation = translate
            )
            lyricsActions()
            MiniCoverThumb(
                Modifier.padding(top = 10.dp, bottom = 6.dp),
                artwork, isCircleCover,
                onClick = { showLyrics = false }
            )
        }
        controlColumn(Modifier.fillMaxWidth())
    }

    if (showSleep) {
        val sleepCloseStr = stringResource(R.string.close)
        val sleepMinutesFmt = stringResource(R.string.sleep_minutes_fmt)
        val sleepStopAfterFmt = stringResource(R.string.sleep_stop_after_fmt)
        val sleepCancelledStr = stringResource(R.string.sleep_cancelled)
        AlertDialog(
            onDismissRequest = { showSleep = false },
            title = { Text(stringResource(R.string.sleep_timer)) },
            text = {
                val dlgMaxH = if (LocalWindowAdaptive.current.lowHeight) 240.dp else 360.dp
                Column(Modifier.heightIn(max = dlgMaxH).verticalScroll(rememberScrollState())) {
                    listOf(0, 5, 10, 15, 30, 45, 60).forEach { m ->
                        Row(
                            Modifier.fillMaxWidth().clickable { sleepMins = m; showSleep = false; toast = if (m == 0) sleepCancelledStr else sleepStopAfterFmt.format(m) }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = sleepMins == m, onClick = { sleepMins = m; showSleep = false })
                            Spacer(Modifier.width(8.dp))
                            Text(if (m == 0) sleepCloseStr else sleepMinutesFmt.format(m))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSleep = false }) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (showSave) SaveToPlaylistDialog(vm, listOf(songItem)) { showSave = false }

    if (showLyricsOffset) {
        AlertDialog(
            onDismissRequest = { showLyricsOffset = false },
            title = { Text(stringResource(R.string.lyrics_offset_title)) },
            text = {
                val dlgMaxH = if (LocalWindowAdaptive.current.lowHeight) 240.dp else 360.dp
                Column(Modifier.heightIn(max = dlgMaxH).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.lyrics_offset_ms_fmt, String.format(Locale.US, "%+d", lyricsOffsetDraft)))
                    Slider(
                        value = lyricsOffsetDraft.toFloat(),
                        onValueChange = { v ->
                            val ms = v.roundToInt()
                            lyricsOffsetDraft = ms
                            scope.launch(Dispatchers.IO) {
                                vm.setLyricsOffset(com.github.nothing3963.music.db.dbKeyOf(songItem), ms)
                            }
                        },
                        valueRange = -30000f..30000f,
                        steps = 119
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showLyricsOffset = false }) { Text(stringResource(R.string.done_btn)) } },
            dismissButton = {
                TextButton(onClick = {
                    lyricsOffsetDraft = 0
                    scope.launch(Dispatchers.IO) {
                        vm.setLyricsOffset(com.github.nothing3963.music.db.dbKeyOf(songItem), 0)
                    }
                }) { Text(stringResource(R.string.reset_btn)) }
            }
        )
    }

    if (showTempo) {
        var speed by remember { mutableFloatStateOf(c.playbackParameters.speed) }
        var pitch by remember { mutableFloatStateOf(c.playbackParameters.pitch) }
        AlertDialog(
            onDismissRequest = { showTempo = false },
            title = { Text(stringResource(R.string.tempo_pitch)) },
            text = {
                val dlgMaxH = if (LocalWindowAdaptive.current.lowHeight) 240.dp else 360.dp
                Column(Modifier.heightIn(max = dlgMaxH).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.tempo_speed_fmt, String.format(Locale.US, "%.2f", speed)))
                    Slider(value = speed, onValueChange = {
                        speed = it
                        c.playbackParameters = PlaybackParameters(speed, pitch)
                    }, valueRange = 0.5f..2f)
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.tempo_pitch_fmt, String.format(Locale.US, "%.2f", pitch)))
                    Slider(value = pitch, onValueChange = {
                        pitch = it
                        c.playbackParameters = PlaybackParameters(speed, pitch)
                    }, valueRange = 0.5f..2f)
                }
            },
            confirmButton = { TextButton(onClick = { showTempo = false }) { Text(stringResource(R.string.done_btn)) } },
            dismissButton = {
                TextButton(onClick = {
                    speed = 1f; pitch = 1f
                    c.playbackParameters = PlaybackParameters(1f, 1f)
                }) { Text(stringResource(R.string.reset_btn)) }
            }
        )
    }

    if (showEqualizer) {
        val eqState by EqualizerManager.state.collectAsState()
        val info by EqualizerManager.bandInfo.collectAsState()
        LaunchedEffect(Unit) { EqualizerManager.applyTo(playerAudioSessionId(c)) }
        AlertDialog(
            onDismissRequest = { showEqualizer = false; EqualizerManager.persist() },
            title = { Text(stringResource(R.string.equalizer)) },
            text = {
                val dlgLowH = LocalWindowAdaptive.current.lowHeight
                Column(Modifier.fillMaxWidth().heightIn(max = if (dlgLowH) 300.dp else 460.dp).verticalScroll(rememberScrollState())) {
                    val bandInfo = info
                    if (bandInfo == null) {
                        Text(stringResource(R.string.equalizer_unavailable))
                    } else {
                        var presetExpanded by remember { mutableStateOf(false) }
                        val eqUnsupportedStr = stringResource(R.string.eq_system_unsupported)
                        val presetLabel: @Composable (String) -> String = { id ->
                            when (id) {
                                EqualizerManager.PRESET_FLAT -> stringResource(R.string.preset_flat)
                                EqualizerManager.PRESET_POP -> stringResource(R.string.preset_pop)
                                EqualizerManager.PRESET_ROCK -> stringResource(R.string.preset_rock)
                                EqualizerManager.PRESET_JAZZ -> stringResource(R.string.preset_jazz)
                                EqualizerManager.PRESET_CLASSICAL -> stringResource(R.string.preset_classical)
                                EqualizerManager.PRESET_SYSTEM -> stringResource(R.string.preset_system)
                                EqualizerManager.PRESET_CUSTOM -> stringResource(R.string.equalizer_custom)
                                else -> id
                            }
                        }
                        ExposedDropdownMenuBox(expanded = presetExpanded, onExpandedChange = { presetExpanded = !presetExpanded }) {
                            OutlinedTextField(
                                value = presetLabel(eqState.preset),
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.equalizer_preset)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetExpanded) },
                                modifier = Modifier.menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable).fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = presetExpanded, onDismissRequest = { presetExpanded = false }) {
                                EqualizerManager.presetIds.forEach { id ->
                                    DropdownMenuItem(
                                        text = { Text(presetLabel(id)) },
                                        onClick = {
                                            presetExpanded = false
                                            EqualizerManager.selectPreset(id)
                                            if (id == EqualizerManager.PRESET_SYSTEM) {
                                                try {
                                                    val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).apply {
                                                        putExtra("android.media.audiofx.extra.AUDIO_SESSION_ID", playerAudioSessionId(c))
                                                        putExtra(AudioEffect.EXTRA_PACKAGE_NAME, ctx.packageName)
                                                        putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
                                                    }
                                                    ctx.startActivity(intent)
                                                } catch (e: Exception) {
                                                    toast = eqUnsupportedStr
                                                }
                                            }
                                        }
                                    )
                                }
                                if (eqState.preset == EqualizerManager.PRESET_CUSTOM) {
                                    DropdownMenuItem(
                                        text = { Text(presetLabel(EqualizerManager.PRESET_CUSTOM)) },
                                        onClick = { presetExpanded = false }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        if (eqState.preset == EqualizerManager.PRESET_SYSTEM) {
                            Text(
                                stringResource(R.string.eq_system_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.equalizer_enabled), Modifier.weight(1f))
                            Switch(checked = eqState.enabled, onCheckedChange = { EqualizerManager.setEnabled(it) })
                        }
                        Spacer(Modifier.height(8.dp))
                        val minDb = bandInfo.minMb / 100f
                        val maxDb = bandInfo.maxMb / 100f
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            bandInfo.centerFreqsHz.forEachIndexed { band, hz ->
                                val db = (eqState.bandsMb.getOrElse(band) { 0 }) / 100f
                                val freqText = if (hz < 1000f) "${hz.toInt()}Hz" else {
                                    val khz = hz / 1000f
                                    if (khz >= 10f) "${khz.toInt()}kHz" else String.format(Locale.US, "%.1fkHz", khz)
                                }
                                Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        String.format(Locale.US, "%+.1f", db),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (eqState.enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    VerticalEqFader(
                                        valueDb = db,
                                        minDb = minDb,
                                        maxDb = maxDb,
                                        enabled = eqState.enabled,
                                        onValueChange = { v -> EqualizerManager.setBand(band, (v * 100).roundToInt()) },
                                        onValueChangeFinished = { EqualizerManager.persist() },
                                        modifier = Modifier.height(if (dlgLowH) 120.dp else 180.dp).fillMaxWidth()
                                    )
                                    Text(freqText, style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        }
                    }
                    BoolSetting(stringResource(R.string.audio_normalization), null, Settings.AudioNormalization, false, Icons.Filled.VolumeUp, onChanged = { MusicService.instance?.applyNormalization() })
                }
            },
            confirmButton = { TextButton(onClick = { showEqualizer = false; EqualizerManager.persist() }) { Text(stringResource(R.string.done_btn)) } },
            dismissButton = {
                TextButton(onClick = { EqualizerManager.selectPreset(EqualizerManager.PRESET_FLAT) }) { Text(stringResource(R.string.reset_btn)) }
            }
        )
    }

    if (showMore) {
        val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        var vol by remember { mutableFloatStateOf(if (maxVol > 0) audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol else 0f) }
        ModalBottomSheet(onDismissRequest = { showMore = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            val sheetLowH = LocalWindowAdaptive.current.lowHeight
            Column(Modifier.fillMaxWidth().heightIn(max = if (sheetLowH) 300.dp else 520.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.VolumeUp, null)
                    Spacer(Modifier.width(12.dp))
                    Slider(
                        value = vol,
                        onValueChange = {
                            vol = it
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (it * maxVol).toInt(), 0)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(if (sheetLowH) 8.dp else 16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MoreAction(Icons.Filled.PlaylistAdd, stringResource(R.string.add_to_playlist)) { showMore = false; showSave = true }
                    if (!playingNoDownload) {
                        MoreAction(Icons.Filled.Download, stringResource(R.string.download)) {
                            showMore = false
                            vm.download(songItem, downloadConfirmer) { ok ->
                                if (ok != null) toast = if (ok) toastDownloaded else toastDownloadFailed
                            }
                        }
                    }
                    if (likedSong != null) {
                        MoreAction(Icons.Filled.Delete, stringResource(R.string.remove_from_library)) {
                            showMore = false
                            // Remove current from the playing queue and jump to the next visible song.
                            val idx = c.currentMediaItemIndex
                            if (c.mediaItemCount > 1 && idx in 0 until c.mediaItemCount) {
                                seekToVisibleIndex(c, 1)
                                if (c.currentMediaItemIndex == idx) seekToVisibleIndex(c, -1)
                                if (idx in 0 until c.mediaItemCount) c.removeMediaItem(idx)
                            }
                            scope.launch(Dispatchers.IO) {
                                vm.removeFromLibrary(songItem)
                                withContext(Dispatchers.Main) { toast = toastRemovedLib }
                            }
                        }
                    } else {
                        MoreAction(Icons.Filled.LibraryAdd, stringResource(R.string.add_to_library)) {
                            showMore = false
                            scope.launch(Dispatchers.IO) {
                                vm.saveSongs(listOf(songItem))
                                withContext(Dispatchers.Main) { toast = toastSavedLib }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MoreAction(Icons.Filled.Equalizer, stringResource(R.string.equalizer)) {
                        showMore = false
                        showEqualizer = true
                    }
                    MoreAction(Icons.Filled.Timer, stringResource(R.string.tempo_pitch)) { showMore = false; showTempo = true }
                    MoreAction(Icons.Filled.Info, stringResource(R.string.info)) { showMore = false; showInfo = true }
                }
                Spacer(Modifier.height(if (sheetLowH) 12.dp else 28.dp))
            }
        }
    }

    toast?.let { msg ->
        LaunchedEffect(msg) { delay(2000); toast = null }
        Box(Modifier.fillMaxWidth().padding(8.dp)) { Text(msg, style = MaterialTheme.typography.labelMedium) }
    }

    if (showInfo) {
        // Same dialog as the list entry points (SongInfoDialog), so the
        // fields/interactions match everywhere. The bitrate/format rows the
        // old player-only dialog read from the live track format are dropped;
        // SongInfoDialog covers them via the song row + stored sources.
        SongInfoDialog(vm, songItem, { showInfo = false }, onOpen)
    }
}

// Media3 unstable APIs are isolated here so call sites stay clean and lint
// sees a single, explicit @OptIn boundary.
@OptIn(UnstableApi::class)
private fun playerAudioSessionId(controller: MediaController): Int = controller.audioSessionId
