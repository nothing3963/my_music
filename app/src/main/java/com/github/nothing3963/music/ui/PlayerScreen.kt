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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Bedtime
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
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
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
import com.github.nothing3963.music.playback.EqualizerManager
import com.github.nothing3963.music.playback.MusicService
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.download
import com.github.nothing3963.music.vm.fetchLyrics
import com.github.nothing3963.music.vm.hasValidLocalFile
import com.github.nothing3963.music.vm.isDownloaded
import com.github.nothing3963.music.vm.saveSongs
import com.github.nothing3963.music.vm.removeFromLibrary
import com.github.nothing3963.music.vm.toggleLike
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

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
    val position = if (tick >= 0) c.currentPosition else 0L
    // Slow vinyl-style rotation of the disc artwork while playing (18s/rev).
    val playingNow = tick >= 0 && c.isPlaying
    val coverStyle by Prefs.flow(ctx, Settings.PlayCoverStyle, "CIRCLE").collectAsState(initial = "CIRCLE")
    val isCircleCover = coverStyle != "SQUARE"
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
    var lyrics by remember(item?.mediaId) { mutableStateOf<ParsedLyrics?>(null) }
    var lyricsLoading by remember(item?.mediaId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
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
    val toastDownloaded = stringResource(R.string.downloaded)
    val toastDownloadFailed = stringResource(R.string.download_failed)
    val toastSavedLib = stringResource(R.string.saved_to_library)
    val toastRemovedLib = stringResource(R.string.removed_from_library)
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

    LaunchedEffect(showLyrics, item?.mediaId) {
        if (showLyrics && lyrics == null && !lyricsLoading) {
            lyricsLoading = true
            lyrics = try { vm.fetchLyrics(songItem) } catch (e: Exception) { null }
            lyricsLoading = false
        }
    }
    LaunchedEffect(sleepMins, item?.mediaId) {
        if (sleepMins > 0) {
            delay(sleepMins * 60_000L)
            c.pause()
            sleepMins = 0
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        if (!showLyrics) {
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .pointerInput(item?.mediaId) {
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
                                            // Horizontal swipe: left (x<0) -> previous, right (x>0) -> next.
                                            seekToVisibleIndex(c, if (totalX < 0) -1 else 1)
                                            swipeHandled = true
                                        }
                                        ay >= threshold -> {
                                            // Compose y grows downward: up (y<0) -> next, down (y>0) -> previous.
                                            seekToVisibleIndex(c, if (totalY > 0) -1 else 1)
                                            swipeHandled = true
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
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(280.dp).clip(if (isCircleCover) CircleShape else RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    AsyncImage(model = artwork, contentDescription = null, modifier = Modifier.fillMaxSize().then(if (isCircleCover) Modifier.rotate(spinAngle) else Modifier), contentScale = ContentScale.Crop)
                    if (artwork.isNullOrBlank()) {
                        Text("◎", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val l = lyrics
                if (lyricsLoading) {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Text(stringResource(R.string.loading_lyrics), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(24.dp))
                        Box(Modifier.width(260.dp).height(18.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.width(180.dp).height(18.dp).clip(RoundedCornerShape(9.dp)).background(MaterialTheme.colorScheme.surfaceVariant))
                    }
                } else if (l == null) {
                    Text("暂无歌词", Modifier.align(Alignment.Center))
                } else {
                    val listState = rememberLazyListState()
                    val curIdx = l.lineIndexAt(position)
                    LaunchedEffect(curIdx) {
                        if (curIdx > 0) {
                            // Keep the current line near the vertical centre
                            // of the viewport instead of pinning it to the top.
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
                        itemsIndexed(l.lines) { i, line ->
                            Text(
                                line.text.ifBlank { " " },
                                textAlign = playerTextAlign,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (i == curIdx) FontWeight.Bold else FontWeight.Normal,
                                color = if (i == curIdx) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.TranslateLyrics, !translate) } }) {
                    Icon(Icons.Filled.Translate, stringResource(R.string.translate_lyrics), tint = if (translate) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { showMore = true }) { Icon(Icons.Filled.MoreHoriz, stringResource(R.string.more)) }
            }
        }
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
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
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
                        Icons.Filled.Bedtime, stringResource(R.string.sleep_timer),
                        tint = if (sleepMins > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(onClick = { showSave = true }) { Icon(Icons.Filled.PlaylistAdd, stringResource(R.string.add_to_playlist)) }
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
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { scope.launch(Dispatchers.IO) { vm.toggleLike(songItem) } }) {
                Icon(
                    if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, stringResource(R.string.like),
                    tint = if (liked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(onClick = { seekToVisibleIndex(c, -1) }) { Icon(Icons.Filled.SkipPrevious, stringResource(R.string.previous), Modifier.size(32.dp)) }
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { if (c.isPlaying) c.pause() else c.play() },
                contentAlignment = Alignment.Center
            ) {
                Icon(if (c.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, stringResource(R.string.play_pause), Modifier.size(36.dp))
            }
            IconButton(onClick = { seekToVisibleIndex(c, 1) }) { Icon(Icons.Filled.SkipNext, stringResource(R.string.next), Modifier.size(32.dp)) }
            IconButton(onClick = {
                c.repeatMode = when (c.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }) {
                Icon(
                    if (c.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat, stringResource(R.string.repeat_mode),
                    tint = if (c.repeatMode == Player.REPEAT_MODE_OFF) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = {
                val idx = c.currentMediaItemIndex
                if (c.mediaItemCount > 1 && idx in 0 until c.mediaItemCount) {
                    // Move to the next visible song first (same rule as skip-next),
                    // then remove the original current item; ExoPlayer keeps the
                    // new current item valid when an earlier index is removed.
                    seekToVisibleIndex(c, 1)
                    if (c.currentMediaItemIndex == idx) seekToVisibleIndex(c, -1)
                    if (idx in 0 until c.mediaItemCount) c.removeMediaItem(idx)
                }
            }) {
                Icon(Icons.Filled.Delete, stringResource(R.string.remove_from_queue))
            }
        }
        Spacer(Modifier.height(20.dp))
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
                Column {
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

    if (showTempo) {
        var speed by remember { mutableFloatStateOf(c.playbackParameters.speed) }
        var pitch by remember { mutableFloatStateOf(c.playbackParameters.pitch) }
        AlertDialog(
            onDismissRequest = { showTempo = false },
            title = { Text(stringResource(R.string.tempo_pitch)) },
            text = {
                Column {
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
                Column(Modifier.fillMaxWidth()) {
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
                                        modifier = Modifier.height(180.dp).fillMaxWidth()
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
        ModalBottomSheet(onDismissRequest = { showMore = false }, sheetState = rememberModalBottomSheetState()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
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
                Spacer(Modifier.height(16.dp))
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
                Spacer(Modifier.height(28.dp))
            }
        }
    }

    toast?.let { msg ->
        LaunchedEffect(msg) { delay(2000); toast = null }
        Box(Modifier.fillMaxWidth().padding(8.dp)) { Text(msg, style = MaterialTheme.typography.labelMedium) }
    }

    if (showInfo) {
        val unknownStr = stringResource(R.string.field_unknown)
        val albumTitle = item?.mediaMetadata?.albumTitle?.toString().orEmpty()
        val trackFormat = remember(item?.mediaId) {
            runCatching {
                c.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
                    ?.getTrackFormat(0)
            }.getOrNull()
        }
        val bitrateText = trackFormat?.let { f ->
            val bitrate = trackBitrate(f)
            if (bitrate > 0) "${bitrate / 1000} kbps" else unknownStr
        } ?: unknownStr
        val formatText = trackFormat?.let { f ->
            val mime = f.sampleMimeType ?: ""
            val codec = f.codecs ?: ""
            listOfNotNull(
                when (mime) {
                    "audio/mpeg" -> "MP3"
                    "audio/mp4" -> "AAC/M4A"
                    "audio/webm" -> "Opus/WebM"
                    "audio/ogg" -> "Ogg"
                    "audio/flac" -> "FLAC"
                    "audio/wav" -> "WAV"
                    else -> mime.ifBlank { null }
                },
                codec.ifBlank { null }
            ).joinToString(" / ").ifBlank { unknownStr }
        } ?: unknownStr
        val sampleRateText = trackFormat?.let { f ->
            if (f.sampleRate > 0) "${f.sampleRate / 1000.0} kHz" else unknownStr
        } ?: unknownStr
        val channelsText = trackFormat?.let { f ->
            if (f.channelCount > 0) "${f.channelCount}" else unknownStr
        } ?: unknownStr
        val sourceLabel = sourceLabel(source)
        val dlState = likedSong?.downloadState ?: 0
        val dlText = stringResource(
            when (dlState) {
                2 -> R.string.field_dl_done
                1 -> R.string.field_dl_doing
                else -> R.string.field_dl_none
            }
        )
        val addedText = likedSong?.createDate?.takeIf { it > 0 }?.let { ts ->
            SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ts))
        } ?: unknownStr
        val rows = listOf(
            R.string.field_song_name to title,
            R.string.artists to artist,
            R.string.field_album to albumTitle.ifBlank { unknownStr },
            R.string.field_duration to fmtDuration(if (duration > 0) duration / 1000 else songItem.duration),
            R.string.field_bitrate to bitrateText,
            R.string.field_format to formatText,
            R.string.field_sample_rate to sampleRateText,
            R.string.field_channels to channelsText,
            R.string.field_source to sourceLabel,
            R.string.field_song_id to rawId,
            R.string.field_liked to stringResource(
                if (liked) R.string.field_yes else R.string.field_no
            ),
            R.string.field_play_time to fmtDuration((likedSong?.totalPlayTime ?: 0L) / 1000),
            R.string.field_added to addedText,
            R.string.field_download to dlText
        )
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(stringResource(R.string.info)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    rows.forEach { (labelRes, value) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                            Text(
                                stringResource(labelRes),
                                Modifier.weight(0.38f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                value.ifBlank { unknownStr },
                                Modifier.weight(0.62f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInfo = false }) { Text(stringResource(R.string.ok_btn)) }
            }
        )
    }
}

// Media3 unstable APIs are isolated here so call sites stay clean and lint
// sees a single, explicit @OptIn boundary.
@OptIn(UnstableApi::class)
private fun playerAudioSessionId(controller: MediaController): Int = controller.audioSessionId

@OptIn(UnstableApi::class)
private fun trackBitrate(format: androidx.media3.common.Format): Int = format.bitrate
