package com.github.nothing3963.music.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.nothing3963.music.R
import com.github.nothing3963.music.applyAppIconAlias
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.ALL_SOURCES
import com.github.nothing3963.music.network.Capability
import com.github.nothing3963.music.network.DEFAULT_CANDIDATE_ORDER
import com.github.nothing3963.music.network.DEFAULT_CATEGORIES_ENABLED_SOURCES
import com.github.nothing3963.music.network.DEFAULT_RANKINGS_ENABLED_SOURCES
import com.github.nothing3963.music.network.LYRICS_CAPABLE_SOURCES
import com.github.nothing3963.music.network.PublicLyricsSource
import com.github.nothing3963.music.network.RECOMMENDATION_CAPABLE_SOURCES
import com.github.nothing3963.music.network.SOURCE_QUALITY_OPTIONS
import com.github.nothing3963.music.network.SourceSession
import com.github.nothing3963.music.network.defaultQualityFor
import com.github.nothing3963.music.network.formatPublicLyrics
import com.github.nothing3963.music.network.formatPublicLyricsEnabled
import com.github.nothing3963.music.network.formatQualityMap
import com.github.nothing3963.music.network.formatSources
import com.github.nothing3963.music.network.parsePublicLyricsEnabled
import com.github.nothing3963.music.network.parsePublicLyricsOrder
import com.github.nothing3963.music.network.parseQualityMap
import com.github.nothing3963.music.network.parseSourceOrder
import com.github.nothing3963.music.network.parseSourceSet
import com.github.nothing3963.music.playback.EqualizerManager
import com.github.nothing3963.music.playback.MusicService
import com.github.nothing3963.music.playback.SessionBridge
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.BackupManager
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import com.github.nothing3963.music.vm.cacheSizeBytes
import com.github.nothing3963.music.vm.clearDownloads
import com.github.nothing3963.music.vm.clearListenHistory
import com.github.nothing3963.music.vm.clearSearchHistory
import com.github.nothing3963.music.vm.downloadedSizeBytes
import com.github.nothing3963.music.vm.rebuildLibraryDatabase
import com.github.nothing3963.music.vm.refreshSourceConfig
import com.github.nothing3963.music.vm.songSource
import com.github.nothing3963.music.vm.songSourceOrNull
import com.github.nothing3963.music.vm.sourceCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

@Composable
internal fun SettingsScaffoldPage(
    title: String,
    onBack: () -> Unit,
    // True when the two-pane landscape host supplies its own category rail
    // and top-bar clearance; the detail pane then fills the remaining width
    // without a duplicated back/title bar.
    embedded: Boolean = false,
    content: LazyListScope.() -> Unit
) {
    val maxW = LocalWindowAdaptive.current.contentMaxWidth
    Column(Modifier.fillMaxSize()) {
        // Cap the top bar together with the list on wide windows: a
        // full-width bar over a centered column threw the back button and
        // title to opposite edges of a tablet.
        if (embedded) {
            // No top bar: the category rail header carries the back
            // affordance and the host shows the section title.
        } else if (maxW == androidx.compose.ui.unit.Dp.Unspecified) {
            OrigTopBar(title, onBack)
        } else {
            Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.TopCenter) {
                Box(Modifier.fillMaxWidth().widthIn(max = maxW)) { OrigTopBar(title, onBack) }
            }
        }
        CenteredMaxWidth(if (embedded) androidx.compose.ui.unit.Dp.Unspecified else maxW) {
            LazyColumn(Modifier.fillMaxSize()) { content() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsPageScreen(vm: AppViewModel, page: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val publicLyricsMasterOn by Prefs.flow(ctx, Settings.PublicLyricsMasterEnabled, true)
        .collectAsState(initial = true)
    // Landscape two-pane: only when the expanded size class is available
    // (width >= 840dp) and the window is landscape, so the category rail
    // never crowds portrait phones. Narrower or portrait windows keep the
    // single-page flow with its own top bar.
    val adaptive = LocalWindowAdaptive.current
    val twoPane = adaptive.isLandscape && adaptive.expanded
    if (twoPane) {
        var selected by remember(page) { mutableStateOf(page) }
        val categories = listOf(
            "appearance" to stringResource(R.string.appearance_page),
            "player" to stringResource(R.string.player_audio_title),
            "storage" to stringResource(R.string.storage_title),
            "privacy" to stringResource(R.string.privacy_page),
            "sources" to stringResource(R.string.sources)
        )
        val icons = mapOf(
            "appearance" to Icons.Filled.Palette,
            "player" to Icons.Filled.PlayArrow,
            "storage" to Icons.Filled.List,
            "privacy" to Icons.Filled.Shield,
            "sources" to Icons.Filled.MusicNote
        )
        val selectedTitle = categories.firstOrNull { it.first == selected }?.second ?: page
        Row(Modifier.fillMaxSize()) {
            Column(
                Modifier.width(280.dp).fillMaxHeight()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().clickable { onBack() }.padding(vertical = 12.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.KeyboardArrowLeft, null, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleMedium)
                }
                categories.forEach { (key, label) ->
                    val isSel = key == selected
                    Row(
                        Modifier.fillMaxWidth()
                            .background(
                                if (isSel) MaterialTheme.colorScheme.primaryContainer
                                else androidx.compose.ui.graphics.Color.Transparent,
                                androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                            )
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .clickable { selected = key }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val tint = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        Icon(icons[key] ?: Icons.Filled.MusicNote, null, tint = tint, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = tint,
                            fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
            VerticalDivider(Modifier.fillMaxHeight())
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Text(
                    selectedTitle,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
                // Force the detail to recompose under the new selection.
                key(selected) {
                    SettingsDetailScreen(vm, selected, onBack, embedded = true)
                }
            }
        }
        return
    }
    SettingsDetailScreen(vm, page, onBack, embedded = false)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDetailScreen(
    vm: AppViewModel,
    page: String,
    onBack: () -> Unit,
    embedded: Boolean
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val publicLyricsMasterOn by Prefs.flow(ctx, Settings.PublicLyricsMasterEnabled, true)
        .collectAsState(initial = true)
    when (page) {
        "player" -> SettingsScaffoldPage(stringResource(R.string.player_audio_title), onBack, embedded = embedded) {
            item { SectionHeader(stringResource(R.string.section_player)) }
            item {
                val ultraStr = stringResource(R.string.quality_ultra)
                ChoiceSetting(stringResource(R.string.default_listen_quality), stringResource(R.string.quality_default_hint), Settings.AudioQuality, "HIGH",
                    listOf("LOW", "MEDIUM", "HIGH", "ULTRA"), Icons.Filled.MusicNote,
                    labelMapper = { v ->
                        when (v) {
                            "LOW" -> "128kbps"
                            "MEDIUM" -> "192kbps"
                            "ULTRA" -> ultraStr
                            else -> "320kbps"
                        }
                    })
            }
            item {
                val ultraStr = stringResource(R.string.quality_ultra)
                ChoiceSetting(stringResource(R.string.default_download_quality), stringResource(R.string.quality_default_hint), Settings.DownloadAudioQuality, "HIGH",
                    listOf("LOW", "MEDIUM", "HIGH", "ULTRA"), Icons.Filled.MusicNote,
                    labelMapper = { v ->
                        when (v) {
                            "LOW" -> "128kbps"
                            "MEDIUM" -> "192kbps"
                            "ULTRA" -> ultraStr
                            else -> "320kbps"
                        }
                    })
            }
            item { BoolSetting(stringResource(R.string.skip_silence), null, Settings.SkipSilence, false, Icons.Filled.FastForward, onChanged = { MusicService.instance?.applySkipSilence() }) }
            item { SectionHeader(stringResource(R.string.bluetooth_artwork_section)) }
            item {
                BoolSetting(
                    stringResource(R.string.bluetooth_artwork_enabled),
                    stringResource(R.string.bluetooth_artwork_enabled_desc),
                    Settings.BluetoothArtworkEnabled, true, Icons.Filled.Bluetooth
                )
            }
            item {
                ChoiceSetting(
                    stringResource(R.string.bluetooth_artwork_size), null,
                    Settings.BluetoothArtworkSize, "200",
                    listOf("160", "200", "256", "512"), Icons.Filled.Image,
                    labelMapper = { v -> "$v × $v" }
                )
            }
            item {
                ChoiceSetting(
                    stringResource(R.string.bluetooth_artwork_format), null,
                    Settings.BluetoothArtworkFormat, "JPEG",
                    listOf("JPEG", "PNG"), Icons.Filled.MusicNote,
                    labelMapper = { v -> if (v == "PNG") "PNG" else "JPEG" }
                )
            }
            item { SectionHeader(stringResource(R.string.local_scan_section)) }
            item {
                val noFilterStr = stringResource(R.string.no_filter)
                ChoiceSetting(stringResource(R.string.local_min_size_title), stringResource(R.string.local_min_size_subtitle), Settings.LocalMinAudioSizeMb, "1",
                    listOf("0", "1", "2", "5", "10"), Icons.Filled.Folder,
                    labelMapper = { v -> if (v == "0") noFilterStr else "$v MB" })
            }
            item {
                val noFilterStr = stringResource(R.string.no_filter)
                val secUnit = stringResource(R.string.local_duration_unit)
                ChoiceSetting(stringResource(R.string.local_min_duration_title), stringResource(R.string.local_min_duration_subtitle), Settings.LocalMinDurationSec, "30",
                    listOf("0", "15", "30", "60"), Icons.Filled.Timer,
                    labelMapper = { v -> if (v == "0") noFilterStr else "$v $secUnit" })
            }
            item { BoolSetting(stringResource(R.string.proxy_enabled), null, Settings.ProxyEnabled, false, Icons.Filled.VpnKey, onChanged = { MusicService.instance?.applyProxyNow() }) }
            item {
                ChoiceSetting(stringResource(R.string.proxy_type), null, Settings.ProxyType, "HTTP",
                    listOf("HTTP", "SOCKS"), Icons.Filled.List,
                    onChanged = { MusicService.instance?.applyProxyNow() })
            }
            item {
                var showProxyDialog by remember { mutableStateOf(false) }
                var proxyDraft by remember { mutableStateOf("") }
                val proxyUrlValue by Prefs.flow(ctx, Settings.ProxyUrl, "").collectAsState(initial = "")
                Row(
                    Modifier.fillMaxWidth().clickable { proxyDraft = proxyUrlValue; showProxyDialog = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Link, null, Modifier.size(24.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.proxy_url))
                        Text(
                            proxyUrlValue.ifBlank { stringResource(R.string.proxy_not_set) },
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (showProxyDialog) {
                    AlertDialog(
                        onDismissRequest = { showProxyDialog = false },
                        title = { Text(stringResource(R.string.proxy_url)) },
                        text = { OutlinedTextField(value = proxyDraft, onValueChange = { proxyDraft = it }, label = { Text("host:port") }, singleLine = true) },
                        confirmButton = {
                            TextButton(onClick = {
                                scope.launch(Dispatchers.IO) {
                                    Prefs.write(ctx, Settings.ProxyUrl, proxyDraft.trim())
                                    MusicService.instance?.applyProxyNow()
                                }
                                showProxyDialog = false
                            }) { Text(stringResource(R.string.save)) }
                        },
                        dismissButton = { TextButton(onClick = { showProxyDialog = false }) { Text(stringResource(R.string.cancel)) } }
                    )
                }
            }
            item { SectionHeader(stringResource(R.string.section_lyrics)) }
            item { BoolSetting(stringResource(R.string.show_lyrics_default), null, Settings.ShowLyrics, false, Icons.Filled.Subtitles) }
            item { BoolSetting(stringResource(R.string.translate_lyrics), null, Settings.TranslateLyrics, false, Icons.Filled.Translate) }
            item { SectionHeader(stringResource(R.string.public_lyrics_section)) }
            item { BoolSetting(stringResource(R.string.enable_public_lyrics), null, Settings.PublicLyricsMasterEnabled, true, Icons.Filled.Subtitles) }
            if (publicLyricsMasterOn) {
            item {
                Text(
                    stringResource(R.string.public_lyrics_order_hint),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item {
                val orderRaw by Prefs.flow(ctx, Settings.PublicLyricsOrder, formatPublicLyrics(PublicLyricsSource.DEFAULT_ORDER)).collectAsState(initial = formatPublicLyrics(PublicLyricsSource.DEFAULT_ORDER))
                val enabledRaw by Prefs.flowNullable(ctx, Settings.PublicLyricsEnabled).collectAsState(initial = null)
                val order = parsePublicLyricsOrder(orderRaw)
                val enabled = parsePublicLyricsEnabled(enabledRaw)
                @Composable
                fun libLabel(lib: PublicLyricsSource): String = when (lib) {
                    PublicLyricsSource.AMLL -> stringResource(R.string.lyrics_source_amll)
                    PublicLyricsSource.KARALYR -> stringResource(R.string.lyrics_source_karalyr)
                    PublicLyricsSource.LASTWAVE -> stringResource(R.string.lyrics_source_lastwave)
                    PublicLyricsSource.LRCMUX -> stringResource(R.string.lyrics_source_lrcmux)
                    PublicLyricsSource.LRCLIB -> stringResource(R.string.lyrics_source_lrclib)
                }
                fun setOrder(newOrder: List<PublicLyricsSource>) {
                    scope.launch(Dispatchers.IO) {
                        Prefs.write(ctx, Settings.PublicLyricsOrder, formatPublicLyrics(newOrder))
                    }
                }
                fun setEnabled(lib: PublicLyricsSource, on: Boolean) {
                    scope.launch(Dispatchers.IO) {
                        val cur = parsePublicLyricsEnabled(Prefs.readNullableAsync(ctx, Settings.PublicLyricsEnabled))
                        val next = if (on) cur + lib else cur - lib
                        Prefs.write(ctx, Settings.PublicLyricsEnabled, formatPublicLyricsEnabled(next))
                    }
                }
                Column {
                    order.forEachIndexed { idx, lib ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Subtitles, null, Modifier.size(24.dp))
                            Spacer(Modifier.width(16.dp))
                            Text("${idx + 1}. ${libLabel(lib)}", Modifier.weight(1f))
                            IconButton(
                                onClick = {
                                    val l = order.toMutableList()
                                    val tmp = l[idx - 1]; l[idx - 1] = l[idx]; l[idx] = tmp
                                    setOrder(l)
                                },
                                enabled = idx > 0
                            ) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up)) }
                            IconButton(
                                onClick = {
                                    val l = order.toMutableList()
                                    val tmp = l[idx + 1]; l[idx + 1] = l[idx]; l[idx] = tmp
                                    setOrder(l)
                                },
                                enabled = idx < order.lastIndex
                            ) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down)) }
                            Switch(checked = lib in enabled, onCheckedChange = { on -> setEnabled(lib, on) })
                        }
                    }
                }
            }
            }
            item { SectionHeader(stringResource(R.string.section_queue)) }
            item { BoolSetting(stringResource(R.string.persistent_queue), stringResource(R.string.persistent_queue_sub), Settings.PersistentQueue, true, Icons.Filled.QueueMusic) }
            item { BoolSetting(stringResource(R.string.auto_load_more), stringResource(R.string.auto_load_more_sub), Settings.AutoLoadMore, true, Icons.Filled.PlaylistAdd) }
            item { BoolSetting(stringResource(R.string.auto_skip_next), null, Settings.AutoSkipNextOnError, false, Icons.Filled.SkipNext) }
            item { BoolSetting(stringResource(R.string.stop_on_task_clear), null, Settings.StopMusicOnTaskClear, false, Icons.Filled.Stop, onChanged = { MusicService.instance?.refreshStopOnTaskClear() }) }
            item { Spacer(Modifier.height(24.dp)) }
        }
        "storage" -> {
            var downloadPath by remember { mutableStateOf("") }
            var showPathDialog by remember { mutableStateOf(false) }
            var reloadSize by remember { mutableIntStateOf(0) }
            var showClearConfirm by remember { mutableStateOf(false) }
            var backupBusy by remember { mutableStateOf(false) }
            var backupMsg by remember { mutableStateOf<String?>(null) }
            var showImportConfirm by remember { mutableStateOf(false) }
            var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
            var importContent by remember { mutableStateOf(BackupManager.ImportContent.entries.toSet()) }
            var repairBusy by remember { mutableStateOf(false) }
            var repairMsg by remember { mutableStateOf<String?>(null) }
            var showRepairConfirm by remember { mutableStateOf(false) }
            val backupExportOk = stringResource(R.string.backup_export_ok)
            val backupImportOk = stringResource(R.string.backup_import_ok)
            val backupFailedFmt = stringResource(R.string.backup_failed_fmt)
            val repairOkFmt = stringResource(R.string.rebuild_library_ok_fmt)
            val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
                if (uri != null) {
                    backupBusy = true
                    scope.launch(Dispatchers.IO) {
                        val result = runCatching { BackupManager.exportTo(ctx, uri) }
                        withContext(Dispatchers.Main) {
                            backupBusy = false
                            backupMsg = result.fold(
                                onSuccess = { backupExportOk },
                                onFailure = { String.format(backupFailedFmt, it.message ?: it.javaClass.simpleName) }
                            )
                        }
                    }
                }
            }
            val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    importContent = BackupManager.ImportContent.entries.toSet()
                    pendingImportUri = uri
                    showImportConfirm = true
                }
            }
            val dlSize by produceState(0L, reloadSize) { value = try { vm.downloadedSizeBytes() } catch (e: Exception) { 0L } }
            val cacheUsed by produceState(0L, reloadSize) { value = try { vm.cacheSizeBytes() } catch (e: Exception) { 0L } }
            val imageCacheUsed by produceState(0L, reloadSize) {
                value = try {
                    val dir = File(ctx.cacheDir, "image_cache")
                    if (dir.exists()) dir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L
                } catch (e: Exception) { 0L }
            }
            val useCustom by Prefs.flow(ctx, Settings.UseCustomDownloadPath, false).collectAsState(initial = false)
            val customPath by Prefs.flow(ctx, Settings.CustomDownloadPath, "/storage/emulated/0/Music/").collectAsState(initial = "/storage/emulated/0/Music/")
            val maxSong by Prefs.flow(ctx, Settings.MaxSongCacheSize, 1024).collectAsState(initial = 1024)
            val maxImg by Prefs.flow(ctx, Settings.MaxImageCacheSize, 512).collectAsState(initial = 512)
            val customWritable by produceState(false, customPath) {
                value = try {
                    val f = File(customPath)
                    f.mkdirs(); f.canWrite()
                } catch (e: Exception) { false }
            }
            SettingsScaffoldPage(stringResource(R.string.storage_title), onBack, embedded = embedded) {
                item { SectionHeader(stringResource(R.string.section_downloaded)) }
                item { Text(stringResource(R.string.bytes_used_fmt, fmtBytesHelp(dlSize)), Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                item { BoolSetting(stringResource(R.string.custom_download_path_title), stringResource(R.string.custom_download_path_subtitle), Settings.UseCustomDownloadPath, false, Icons.Filled.List) }
                if (useCustom && !customWritable) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                try {
                                    ctx.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                                } catch (e: Exception) { }
                            }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Warning, null, Modifier.size(24.dp))
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.storage_permission_required), color = MaterialTheme.colorScheme.error)
                                Text(stringResource(R.string.storage_permission_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { downloadPath = customPath; showPathDialog = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.List, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.custom_download_path))
                            Text(customPath, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item {
                    val pattern by Prefs.flow(ctx, Settings.DownloadFileNamePattern, "\$artists - \$song.\$format").collectAsState(initial = "\$artists - \$song.\$format")
                    var showPatternDialog by remember { mutableStateOf(false) }
                    var patternDraft by remember(pattern) { mutableStateOf(pattern) }
                    Row(
                        Modifier.fillMaxWidth().clickable { patternDraft = pattern; showPatternDialog = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.List, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.download_filename_pattern))
                            Text(pattern, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (showPatternDialog) {
                        AlertDialog(
                            onDismissRequest = { showPatternDialog = false },
                            title = { Text(stringResource(R.string.download_filename_pattern)) },
                            text = {
                                Column {
                                    OutlinedTextField(value = patternDraft, onValueChange = { patternDraft = it }, label = { Text(stringResource(R.string.download_filename_pattern)) }, singleLine = true)
                                    Spacer(Modifier.height(8.dp))
                                    Text(stringResource(R.string.download_filename_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.DownloadFileNamePattern, patternDraft) }
                                    showPatternDialog = false
                                }) { Text(stringResource(R.string.save)) }
                            },
                            dismissButton = { TextButton(onClick = { showPatternDialog = false }) { Text(stringResource(R.string.cancel)) } }
                        )
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
                        Icon(Icons.Filled.Info, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.fallback_download_path))
                            Text(
                                stringResource(R.string.fallback_download_path_text, ctx.packageName),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { showClearConfirm = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(stringResource(R.string.clear_all_downloads), style = MaterialTheme.typography.bodyLarge)
                    }
                }
                item { SectionHeader(stringResource(R.string.section_song_cache)) }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Slider(
                            value = maxSong.toFloat(),
                            onValueChange = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.MaxSongCacheSize, it.toInt()) } },
                            onValueChangeFinished = { MusicService.instance?.applySongCacheSizeMb(maxSong) },
                            valueRange = 128f..4096f
                        )
                        Text(stringResource(R.string.cache_used_fmt, fmtBytesHelp(cacheUsed), maxSong / 1024))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.max_cache_size), style = MaterialTheme.typography.bodyLarge)
                        Text("${maxSong / 1024} GB", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item { SectionHeader(stringResource(R.string.section_image_cache)) }
                item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Slider(
                            value = maxImg.toFloat(),
                            onValueChange = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.MaxImageCacheSize, it.toInt()) } },
                            valueRange = 64f..2048f
                        )
                        Text(stringResource(R.string.image_cache_used_fmt, fmtBytesHelp(imageCacheUsed), maxImg))
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.max_cache_size), style = MaterialTheme.typography.bodyLarge)
                        Text("${maxImg} MB", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item { SectionHeader(stringResource(R.string.section_backup)) }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !backupBusy) {
                            exportLauncher.launch("mymusic-backup-${LocalDate.now()}.zip")
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Backup, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.backup_export))
                            Text(stringResource(R.string.backup_export_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !backupBusy) {
                            importLauncher.launch(arrayOf("application/zip"))
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Restore, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.backup_import))
                            Text(stringResource(R.string.backup_import_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (backupBusy) {
                    item {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.backup_working))
                        }
                    }
                }
                backupMsg?.let { msg ->
                    item {
                        Text(msg, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item { SectionHeader(stringResource(R.string.section_library_maintenance)) }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !repairBusy) { showRepairConfirm = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Build, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.rebuild_library_title))
                            Text(stringResource(R.string.rebuild_library_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (repairBusy) {
                    item {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.rebuild_library_working))
                        }
                    }
                }
                repairMsg?.let { msg ->
                    item {
                        Text(msg, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
            if (showPathDialog) {
                AlertDialog(
                    onDismissRequest = { showPathDialog = false },
                    title = { Text(stringResource(R.string.custom_download_path)) },
                    text = { OutlinedTextField(value = downloadPath, onValueChange = { downloadPath = it }, label = { Text("路径") }, singleLine = true) },
                    confirmButton = {
                        TextButton(onClick = {
                            scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.CustomDownloadPath, downloadPath) }
                            showPathDialog = false
                        }) { Text("保存") }
                    },
                    dismissButton = { TextButton(onClick = { showPathDialog = false }) { Text(stringResource(R.string.cancel)) } }
                )
            }
            if (showClearConfirm) {
                AlertDialog(
                    onDismissRequest = { showClearConfirm = false },
                    title = { Text(stringResource(R.string.clear_downloads_confirm)) },
                    text = { Text(stringResource(R.string.clear_downloads_body)) },
                    confirmButton = {
                        TextButton(onClick = {
                            showClearConfirm = false
                            scope.launch(Dispatchers.IO) { vm.clearDownloads() }
                            reloadSize++
                        }) { Text(stringResource(R.string.clear)) }
                    },
                    dismissButton = { TextButton(onClick = { showClearConfirm = false }) { Text(stringResource(R.string.cancel)) } }
                )
            }
            if (showImportConfirm) {
                AlertDialog(
                    onDismissRequest = { showImportConfirm = false },
                    title = { Text(stringResource(R.string.backup_import)) },
                    text = {
                        Column(
                            Modifier.heightIn(max = if (LocalWindowAdaptive.current.lowHeight) 240.dp else 360.dp).verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                stringResource(R.string.backup_import_select_note),
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            BackupManager.ImportContent.entries.forEach { item ->
                                val label = stringResource(
                                    when (item) {
                                        BackupManager.ImportContent.SETTINGS -> R.string.backup_content_settings
                                        BackupManager.ImportContent.PLAYLISTS -> R.string.backup_content_playlists
                                        BackupManager.ImportContent.SONGS -> R.string.backup_content_songs
                                        BackupManager.ImportContent.ARTISTS -> R.string.backup_content_artists
                                        BackupManager.ImportContent.ALBUMS -> R.string.backup_content_albums
                                        BackupManager.ImportContent.FAVORITES -> R.string.backup_content_favorites
                                        BackupManager.ImportContent.PLAY_HISTORY -> R.string.backup_content_play_history
                                        BackupManager.ImportContent.SEARCH_HISTORY -> R.string.backup_content_search_history
                                        BackupManager.ImportContent.DOWNLOADS -> R.string.backup_content_downloads
                                    }
                                )
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        importContent = if (item in importContent) importContent - item else importContent + item
                                    }.padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = item in importContent,
                                        onCheckedChange = { checked ->
                                            importContent = if (checked) importContent + item else importContent - item
                                        }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(label, style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(enabled = importContent.isNotEmpty(), onClick = {
                            showImportConfirm = false
                            val uri = pendingImportUri
                            pendingImportUri = null
                            val chosen = importContent
                            if (uri != null) {
                                backupBusy = true
                                scope.launch(Dispatchers.IO) {
                                    val result = runCatching {
                                        BackupManager.importFrom(ctx, uri, chosen)
                                        // Importing songs/playlists/etc. can leave
                                        // identity/relation rows inconsistent;
                                        // rebuild them in the same IO pass.
                                        if (chosen.any { it != BackupManager.ImportContent.SETTINGS }) {
                                            vm.rebuildLibraryDatabase()
                                        }
                                        Unit
                                    }
                                    withContext(Dispatchers.Main) {
                                        backupBusy = false
                                        backupMsg = result.fold(
                                            onSuccess = {
                                                vm.refreshSourceConfig()
                                                EqualizerManager.load(ctx)
                                                reloadSize++
                                                backupImportOk
                                            },
                                            onFailure = { String.format(backupFailedFmt, it.message ?: it.javaClass.simpleName) }
                                        )
                                    }
                                }
                            }
                        }) { Text(stringResource(R.string.backup_import)) }
                    },
                    dismissButton = { TextButton(onClick = { showImportConfirm = false }) { Text(stringResource(R.string.cancel)) } }
                )
            }
            if (showRepairConfirm) {
                AlertDialog(
                    onDismissRequest = { if (!repairBusy) showRepairConfirm = false },
                    title = { Text(stringResource(R.string.rebuild_library_confirm_title)) },
                    text = { Text(stringResource(R.string.rebuild_library_confirm_body)) },
                    confirmButton = {
                        TextButton(enabled = !repairBusy, onClick = {
                            showRepairConfirm = false
                            repairBusy = true
                            repairMsg = null
                            scope.launch(Dispatchers.IO) {
                                val result = runCatching { vm.rebuildLibraryDatabase() }
                                withContext(Dispatchers.Main) {
                                    repairBusy = false
                                    repairMsg = result.fold(
                                        onSuccess = { String.format(repairOkFmt, it.songs, it.artists, it.albums) },
                                        onFailure = { String.format(backupFailedFmt, it.message ?: it.javaClass.simpleName) }
                                    )
                                }
                            }
                        }) { Text(stringResource(R.string.rebuild_library_action)) }
                    },
                    dismissButton = { TextButton(enabled = !repairBusy, onClick = { showRepairConfirm = false }) { Text(stringResource(R.string.cancel)) } }
                )
            }
        }
        "privacy" -> {
            var confirmClearListen by remember { mutableStateOf(false) }
            var confirmClearSearch by remember { mutableStateOf(false) }
            SettingsScaffoldPage(stringResource(R.string.privacy_page), onBack, embedded = embedded) {
                item { SectionHeader(stringResource(R.string.section_listen_history)) }
                item { BoolSetting(stringResource(R.string.pause_listen_history), null, Settings.PauseListenHistory, false, Icons.Filled.History) }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { confirmClearListen = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.History, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(stringResource(R.string.clear_listen_history))
                    }
                }
                item { SectionHeader(stringResource(R.string.section_search_history)) }
                item { BoolSetting(stringResource(R.string.pause_search_history), null, Settings.PauseSearchHistory, false, Icons.Filled.SearchOff) }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { confirmClearSearch = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.List, null, Modifier.size(24.dp))
                        Spacer(Modifier.width(16.dp))
                        Text(stringResource(R.string.clear_search_history))
                    }
                }
                item { SectionHeader(stringResource(R.string.section_misc)) }
                item { BoolSetting(stringResource(R.string.disable_screenshot), stringResource(R.string.disable_screenshot_sub), Settings.DisableScreenshot, false, Icons.Filled.Screenshot) }
                item { Spacer(Modifier.height(24.dp)) }
            }
            if (confirmClearListen) {
                AlertDialog(
                    onDismissRequest = { confirmClearListen = false },
                    title = { Text(stringResource(R.string.clear_listen_confirm)) },
                    text = { Text(stringResource(R.string.clear_listen_body)) },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmClearListen = false
                            scope.launch(Dispatchers.IO) { vm.clearListenHistory() }
                        }) { Text(stringResource(R.string.clear)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmClearListen = false }) { Text(stringResource(R.string.cancel)) } }
                )
            }
            if (confirmClearSearch) {
                AlertDialog(
                    onDismissRequest = { confirmClearSearch = false },
                    title = { Text(stringResource(R.string.clear_search_confirm)) },
                    text = { Text(stringResource(R.string.clear_search_body)) },
                    confirmButton = {
                        TextButton(onClick = {
                            confirmClearSearch = false
                            scope.launch(Dispatchers.IO) { vm.clearSearchHistory() }
                        }) { Text(stringResource(R.string.clear)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmClearSearch = false }) { Text(stringResource(R.string.cancel)) } }
                )
            }
        }
        "sources" -> {
            val all = ALL_SOURCES.toSet()
            val searchRaw by Prefs.flow(ctx, Settings.SourceSearchEnabled, formatSources(all)).collectAsState(initial = formatSources(all))
            val rankingsRaw by Prefs.flow(ctx, Settings.SourceRankingsEnabled, formatSources(DEFAULT_RANKINGS_ENABLED_SOURCES)).collectAsState(initial = formatSources(DEFAULT_RANKINGS_ENABLED_SOURCES))
            val categoriesRaw by Prefs.flow(ctx, Settings.SourceCategoriesEnabled, formatSources(DEFAULT_CATEGORIES_ENABLED_SOURCES)).collectAsState(initial = formatSources(DEFAULT_CATEGORIES_ENABLED_SOURCES))
            val candOrderRaw by Prefs.flow(ctx, Settings.SourceCandidateOrder, formatSources(DEFAULT_CANDIDATE_ORDER)).collectAsState(initial = formatSources(DEFAULT_CANDIDATE_ORDER))
            val listenRaw by Prefs.flow(ctx, Settings.SourceListenQualities, "").collectAsState(initial = "")
            val downloadRaw by Prefs.flow(ctx, Settings.SourceDownloadQualities, "").collectAsState(initial = "")
            val listenGlobal by Prefs.flow(ctx, Settings.AudioQuality, "HIGH").collectAsState(initial = "HIGH")
            val downloadGlobal by Prefs.flow(ctx, Settings.DownloadAudioQuality, "HIGH").collectAsState(initial = "HIGH")
            val masterEnabled by Prefs.flow(ctx, Settings.SourcesMasterEnabled, true).collectAsState(initial = true)
            val globalRaw by Prefs.flow(ctx, Settings.SourceGlobalEnabled, formatSources(all)).collectAsState(initial = formatSources(all))
            val lyricsRaw by Prefs.flow(ctx, Settings.SourceLyricsEnabled, formatSources(LYRICS_CAPABLE_SOURCES)).collectAsState(initial = formatSources(LYRICS_CAPABLE_SOURCES))
            val recommendationsRaw by Prefs.flow(ctx, Settings.SourceRecommendationsEnabled, formatSources(RECOMMENDATION_CAPABLE_SOURCES)).collectAsState(initial = formatSources(RECOMMENDATION_CAPABLE_SOURCES))
            val explicitHiddenRaw by Prefs.flow(ctx, Settings.SourceHideExplicitEnabled, formatSources(emptySet())).collectAsState(initial = formatSources(emptySet()))
            val qualityRetryRaw by Prefs.flow(ctx, Settings.SourceQualityRetryEnabled, formatSources(all)).collectAsState(initial = formatSources(all))
            val accountName by Prefs.flow(ctx, Settings.AccountName, "").collectAsState(initial = "")
            val accountEmail by Prefs.flow(ctx, Settings.AccountEmail, "").collectAsState(initial = "")
            val visitor by Prefs.flow(ctx, Settings.VisitorData, "").collectAsState(initial = "")
            val searchEnabled = parseSourceSet(searchRaw, all)
            val rankingsEnabled = parseSourceSet(rankingsRaw, DEFAULT_RANKINGS_ENABLED_SOURCES)
            val categoriesEnabled = parseSourceSet(categoriesRaw, DEFAULT_CATEGORIES_ENABLED_SOURCES)
            val candOrder = parseSourceOrder(candOrderRaw)
            // Master switch off => no effective sources anywhere (non-destructive: per-source config untouched).
            val globalEnabled = if (masterEnabled) parseSourceSet(globalRaw, all) else emptySet()
            val lyricsEnabled = parseSourceSet(lyricsRaw, LYRICS_CAPABLE_SOURCES)
            val recommendationsEnabled = parseSourceSet(recommendationsRaw, RECOMMENDATION_CAPABLE_SOURCES)
            val explicitHiddenEnabled = parseSourceSet(explicitHiddenRaw, emptySet())
            val qualityRetryEnabled = parseSourceSet(qualityRetryRaw, all) intersect globalEnabled
            val listenStored = parseQualityMap(listenRaw)
            val downloadStored = parseQualityMap(downloadRaw)
            val settingsSourceTag = currentSourceTag()
            fun srcLabel(s: Source): String = sourceLabelFor(s, settingsSourceTag)
            fun qualityLabel(s: Source, v: String) =
                SOURCE_QUALITY_OPTIONS[s]?.firstOrNull { it.first.equals(v, ignoreCase = true) }?.second ?: v
            fun setSearch(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceSearchEnabled, formatSources(newSet))
                    vm.refreshSourceConfig()
                }
            }
            fun setRankings(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceRankingsEnabled, formatSources(newSet))
                    // Refresh cached rankings so toggling takes effect on return.
                    saveHomeCache(ctx, rankings = emptyList())
                    vm.refreshSourceConfig()
                }
            }
            fun setCategories(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceCategoriesEnabled, formatSources(newSet))
                    vm.refreshSourceConfig()
                }
            }
            fun setOrder(newOrder: List<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceCandidateOrder, formatSources(newOrder))
                    vm.refreshSourceConfig()
                }
            }
            fun setLyrics(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceLyricsEnabled, formatSources(newSet))
                    vm.refreshSourceConfig()
                }
            }
            fun setRecommendations(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceRecommendationsEnabled, formatSources(newSet))
                    // Refresh cached home recommendations from the previous source set.
                    saveHomeCache(ctx, recommended = emptyList())
                    vm.refreshSourceConfig()
                }
            }
            fun setHideExplicit(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceHideExplicitEnabled, formatSources(newSet))
                    vm.refreshSourceConfig()
                }
            }
            fun setQualityRetry(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceQualityRetryEnabled, formatSources(newSet))
                    vm.refreshSourceConfig()
                }
            }
            fun setGlobal(newSet: Set<Source>) {
                scope.launch(Dispatchers.IO) {
                    // Sources leaving the enabled set lose their cached home
                    // data (rankings/recommended of other sources are kept);
                    // the playback path unloads their clients and stream
                    // cache via refreshSourceConfig below.
                    val removed = globalEnabled - newSet
                    Prefs.write(ctx, Settings.SourceGlobalEnabled, formatSources(newSet))
                    if (removed.isNotEmpty()) {
                        val cache = loadHomeCache(ctx)
                        saveHomeCache(
                            ctx,
                            rankings = cache?.rankings?.filter { it.source !in removed } ?: emptyList(),
                            recommended = cache?.recommended?.filter { it.source !in removed } ?: emptyList()
                        )
                    }
                    vm.refreshSourceConfig()
                }
            }
            fun setMaster(on: Boolean) {
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourcesMasterEnabled, on)
                    // Clear cached home data while off/transition so stale network results don't linger.
                    saveHomeCache(ctx, rankings = emptyList(), recommended = emptyList())
                    vm.refreshSourceConfig()
                }
            }
            fun setListenQuality(src: Source, value: String) {
                val m = listenStored.toMutableMap()
                if (value.isBlank()) m.remove(src) else m[src] = value
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceListenQualities, formatQualityMap(m))
                    vm.refreshSourceConfig()
                }
            }
            fun setDownloadQuality(src: Source, value: String) {
                val m = downloadStored.toMutableMap()
                if (value.isBlank()) m.remove(src) else m[src] = value
                scope.launch(Dispatchers.IO) {
                    Prefs.write(ctx, Settings.SourceDownloadQualities, formatQualityMap(m))
                    vm.refreshSourceConfig()
                }
            }
            SettingsScaffoldPage(stringResource(R.string.sources), onBack, embedded = embedded) {
                item {
                    Text(
                        "按音源单独设置：未单独指定音质时使用“播放”页的默认听歌/下载音质。候选顺序即搜索列表与播放回退的先后顺序。",
                        Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item {
                    SourceSwitchRow(
                        stringResource(R.string.sources_master_switch),
                        masterEnabled,
                        subtitle = stringResource(R.string.sources_master_switch_sub)
                    ) { on -> setMaster(on) }
                }
                // Master off: every source is unloaded (no client, no cache,
                // no settings beyond the master switch) — hide the default
                // source choices, per-source headers and detail rows below.
                // (While hidden, globalEnabled is empty, so a stray per-source
                // toggle would wipe the stored enabled set — hence no rows at all.)
                if (masterEnabled) {
                    item {
                        val enabledSources = candOrder.filter { it in searchEnabled && it in globalEnabled }
                        ChoiceSetting(
                            stringResource(R.string.default_search_source), null, Settings.SearchSource, "KUWO",
                            enabledSources.map { it.name }.ifEmpty { listOf("KUWO") },
                            Icons.Filled.Search,
                            labelMapper = { v -> sourceLabelOfFor(v, settingsSourceTag) ?: v }
                        )
                    }
                    item {
                        val recEnabledSources = candOrder.filter {
                            Capability.RECOMMENDED in vm.sourceCapabilities(it) && it in recommendationsEnabled && it in globalEnabled
                        }
                        ChoiceSetting(
                            stringResource(R.string.default_recommended_source), null, Settings.RecommendedSource, "KUWO",
                            recEnabledSources.map { it.name }.ifEmpty { listOf("KUWO") },
                            Icons.Filled.Search,
                            labelMapper = { v -> sourceLabelOfFor(v, settingsSourceTag) ?: v }
                        )
                    }
                    item {
                        val rankEnabledSources = candOrder.filter {
                            Capability.RANKINGS in vm.sourceCapabilities(it) && it in rankingsEnabled && it in globalEnabled
                        }
                        ChoiceSetting(
                            stringResource(R.string.default_ranking_source), null, Settings.RankingSource, "KUWO",
                            rankEnabledSources.map { it.name }.ifEmpty { listOf("KUWO") },
                            Icons.Filled.Search,
                            labelMapper = { v -> sourceLabelOfFor(v, settingsSourceTag) ?: v }
                        )
                    }
                    item {
                        val catEnabledSources = candOrder.filter {
                            Capability.CATEGORIES in vm.sourceCapabilities(it) && it in categoriesEnabled && it in globalEnabled
                        }
                        ChoiceSetting(
                            stringResource(R.string.default_category_source), null, Settings.CategorySource, "KUWO",
                            catEnabledSources.map { it.name }.ifEmpty { listOf("KUWO") },
                            Icons.Filled.Search,
                            labelMapper = { v -> sourceLabelOfFor(v, settingsSourceTag) ?: v }
                        )
                    }
                }
                if (masterEnabled) candOrder.forEachIndexed { idx, src ->
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${idx + 1}. ${srcLabel(src)}",
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            IconButton(
                                onClick = {
                                    val l = candOrder.toMutableList()
                                    val tmp = l[idx - 1]; l[idx - 1] = l[idx]; l[idx] = tmp
                                    setOrder(l)
                                },
                                enabled = idx > 0
                            ) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.move_up)) }
                            IconButton(
                                onClick = {
                                    val l = candOrder.toMutableList()
                                    val tmp = l[idx + 1]; l[idx + 1] = l[idx]; l[idx] = tmp
                                    setOrder(l)
                                },
                                enabled = idx < candOrder.lastIndex
                            ) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.move_down)) }
                            val masterSwitchStr = stringResource(R.string.master_switch)
                            Switch(
                                modifier = Modifier.semantics { contentDescription = masterSwitchStr },
                                checked = src in globalEnabled,
                                onCheckedChange = { on -> setGlobal(if (on) globalEnabled + src else globalEnabled - src) }
                            )
                        }
                    }
                    // Disabled/unloaded source: only the header row above
                    // (index + label + reorder + master switch) stays; all
                    // detail rows (search/rankings/categories/recommendations/
                    // explicit/lyrics/quality-retry/qualities/account/session)
                    // are hidden — the plugin keeps only its ID/name.
                    if (src in globalEnabled) {
                        item {
                            SourceSwitchRow(stringResource(R.string.enable_search), src in searchEnabled) { on ->
                                setSearch(if (on) searchEnabled + src else searchEnabled - src)
                            }
                        }
                        if (Capability.RANKINGS in vm.sourceCapabilities(src)) {
                            item {
                                SourceSwitchRow(stringResource(R.string.enable_charts), src in rankingsEnabled) { on ->
                                    setRankings(if (on) rankingsEnabled + src else rankingsEnabled - src)
                                }
                            }
                        }
                        if (Capability.CATEGORIES in vm.sourceCapabilities(src)) {
                            item {
                                SourceSwitchRow(stringResource(R.string.enable_categories), src in categoriesEnabled) { on ->
                                    setCategories(if (on) categoriesEnabled + src else categoriesEnabled - src)
                                }
                            }
                        }
                        if (Capability.RECOMMENDED in vm.sourceCapabilities(src)) {
                            item {
                                SourceSwitchRow(stringResource(R.string.enable_recommendations), src in recommendationsEnabled) { on ->
                                    setRecommendations(if (on) recommendationsEnabled + src else recommendationsEnabled - src)
                                }
                            }
                        }
                        if (Capability.EXPLICIT in vm.sourceCapabilities(src)) {
                            item {
                                SourceSwitchRow(stringResource(R.string.hide_explicit), src in explicitHiddenEnabled) { on ->
                                    setHideExplicit(if (on) explicitHiddenEnabled + src else explicitHiddenEnabled - src)
                                }
                            }
                        }
                        if (Capability.LYRICS in vm.sourceCapabilities(src)) {
                            item {
                                SourceSwitchRow(stringResource(R.string.enable_lyrics), src in lyricsEnabled) { on ->
                                    setLyrics(if (on) lyricsEnabled + src else lyricsEnabled - src)
                                }
                            }
                        }
                        item {
                            SourceSwitchRow(stringResource(R.string.enable_quality_retry), src in qualityRetryEnabled) { on ->
                                setQualityRetry(if (on) qualityRetryEnabled + src else qualityRetryEnabled - src)
                            }
                        }
                        if (src == Source.KUGOU) {
                            item {
                                BoolSetting(
                                    stringResource(R.string.kugou_use_7a),
                                    stringResource(R.string.kugou_use_7a_sub),
                                    Settings.KugouUse7aApi, false, null,
                                    // BoolSetting writes asynchronously; re-write sequentially so the refresh reads the new value.
                                    onChanged = { v -> scope.launch(Dispatchers.IO) {
                                        Prefs.write(ctx, Settings.KugouUse7aApi, v)
                                        vm.refreshSourceConfig()
                                    } }
                                )
                            }
                            item {
                                BoolSetting(
                                    stringResource(R.string.ignore_when_logged_out),
                                    stringResource(R.string.ignore_when_logged_out_sub),
                                    Settings.KugouIgnoreWhenLoggedOut, false, null,
                                    // BoolSetting writes asynchronously; re-write sequentially so the refresh reads the new value.
                                    onChanged = { v -> scope.launch(Dispatchers.IO) {
                                        Prefs.write(ctx, Settings.KugouIgnoreWhenLoggedOut, v)
                                        vm.refreshSourceConfig()
                                    } }
                                )
                            }
                        }
                        if (src == Source.QQ) {
                            item {
                                BoolSetting(
                                    stringResource(R.string.qq_use_7a),
                                    stringResource(R.string.qq_use_7a_sub),
                                    Settings.QqUse7aApi, false, null,
                                    // BoolSetting writes asynchronously; re-write sequentially so the refresh reads the new value.
                                    onChanged = { v -> scope.launch(Dispatchers.IO) {
                                        Prefs.write(ctx, Settings.QqUse7aApi, v)
                                        vm.refreshSourceConfig()
                                    } }
                                )
                            }
                            item {
                                BoolSetting(
                                    stringResource(R.string.ignore_when_logged_out),
                                    stringResource(R.string.ignore_when_logged_out_sub),
                                    Settings.QqIgnoreWhenLoggedOut, false, null,
                                    // BoolSetting writes asynchronously; re-write sequentially so the refresh reads the new value.
                                    onChanged = { v -> scope.launch(Dispatchers.IO) {
                                        Prefs.write(ctx, Settings.QqIgnoreWhenLoggedOut, v)
                                        vm.refreshSourceConfig()
                                    } }
                                )
                            }
                        }
                        if (src == Source.KUWO) {
                            item {
                                BoolSetting(
                                    stringResource(R.string.kuwo_use_bodian),
                                    stringResource(R.string.kuwo_use_bodian_sub),
                                    Settings.KuwoUseBodian, true, null,
                                    // BoolSetting writes asynchronously; re-write sequentially so the refresh reads the new value.
                                    onChanged = { v -> scope.launch(Dispatchers.IO) {
                                        Prefs.write(ctx, Settings.KuwoUseBodian, v)
                                        vm.refreshSourceConfig()
                                    } }
                                )
                            }
                        }
                        item {
                            val defaultFmt = stringResource(R.string.default_quality_fmt)
                            val opts = listOf("" to defaultFmt.format(localizedQualityLabel(qualityLabel(src, defaultQualityFor(src, listenGlobal))))) +
                                (SOURCE_QUALITY_OPTIONS[src] ?: emptyList())
                            QualityChoiceRow(stringResource(R.string.listening_quality), opts, listenStored[src] ?: "") { v -> setListenQuality(src, v) }
                        }
                        item {
                            val defaultFmt = stringResource(R.string.default_quality_fmt)
                            val opts = listOf("" to defaultFmt.format(localizedQualityLabel(qualityLabel(src, defaultQualityFor(src, downloadGlobal))))) +
                                (SOURCE_QUALITY_OPTIONS[src] ?: emptyList())
                            QualityChoiceRow(stringResource(R.string.download_quality), opts, downloadStored[src] ?: "") { v -> setDownloadQuality(src, v) }
                        }
                        if (src == Source.YOUTUBE) {
                            item {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text("账号: ${accountName.ifBlank { "未登录" }}", style = MaterialTheme.typography.bodyMedium)
                                    if (accountEmail.isNotBlank()) {
                                        Text(accountEmail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text(
                                        "visitorData: ${if (visitor.isNotBlank()) "已获取" else "未获取"}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    TextButton(onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            Prefs.write(ctx, Settings.VisitorData, "")
                                            StreamResolver.clearVisitorData()
                                        }
                                    }) { Text("清除 visitorData") }
                                }
                            }
                        }
                        // Null-safe: an unloaded source has no client/session
                        // (globalEnabled is prefs-derived and may briefly lead
                        // the loaded set while a reload is in flight).
                        vm.songSourceOrNull(src)?.session?.takeIf { it.showInSettings }?.let { session ->
                            item { SessionSetting(session) }
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
        else -> {
            val followSystemLabel = stringResource(R.string.follow_system)
            val themeDarkStr = stringResource(R.string.theme_dark)
            val themeLightStr = stringResource(R.string.theme_light)
            val gridSmallStr = stringResource(R.string.grid_small)
            val gridMediumStr = stringResource(R.string.grid_medium)
            val gridLargeStr = stringResource(R.string.grid_large)
            val alignStartStr = stringResource(R.string.text_align_start)
            val alignCenterStr = stringResource(R.string.text_align_center)
            val alignEndStr = stringResource(R.string.text_align_end)
            val orientationPortraitStr = stringResource(R.string.orientation_portrait)
            val orientationLandscapeStr = stringResource(R.string.orientation_landscape)
            val coverSideLeftStr = stringResource(R.string.cover_side_left)
            val coverSideRightStr = stringResource(R.string.cover_side_right)
            val homeControlsLeftStr = stringResource(R.string.home_controls_left)
            val homeControlsTopStr = stringResource(R.string.home_controls_top)
            val tabHomeStr = stringResource(R.string.tab_home)
            val tabSongsStr = stringResource(R.string.songs)
            val tabNowPlayingStr = stringResource(R.string.now_playing)
            val tabProfileStr = stringResource(R.string.tab_profile)
            SettingsScaffoldPage(stringResource(R.string.appearance_page), onBack, embedded = embedded) {
            item { SectionHeader(stringResource(R.string.section_theme)) }
            item { BoolSetting(stringResource(R.string.enable_dynamic_theme), null, Settings.DynamicTheme, true, Icons.Filled.Palette) }
            item {
                ChoiceSetting(stringResource(R.string.dark_theme_title), null, Settings.DarkMode, "AUTO", listOf("AUTO", "ON", "OFF"), Icons.Filled.DarkMode,
                    labelMapper = { v -> when (v) { "ON" -> themeDarkStr; "OFF" -> themeLightStr; else -> followSystemLabel } })
            }
            item { BoolSetting(stringResource(R.string.pure_black), null, Settings.PureBlack, false, Icons.Filled.DarkMode) }
            item { BoolSetting(stringResource(R.string.show_profile_quote), null, Settings.ShowProfileQuote, true, Icons.Filled.Subtitles) }
            item { SectionHeader(stringResource(R.string.section_player)) }
            item {
                ChoiceSetting(stringResource(R.string.player_text_alignment), null, Settings.PlayerTextAlignment, "CENTER", listOf("START", "CENTER", "END"), Icons.Filled.FormatAlignCenter,
                    labelMapper = { v -> when (v) { "START" -> alignStartStr; "END" -> alignEndStr; else -> alignCenterStr } })
            }
            item { SectionHeader(stringResource(R.string.section_orientation)) }
            item {
                ChoiceSetting(stringResource(R.string.screen_orientation), null, Settings.ScreenOrientation, "SYSTEM", listOf("SYSTEM", "PORTRAIT", "LANDSCAPE"), Icons.Filled.ScreenRotation,
                    labelMapper = { v -> when (v) { "PORTRAIT" -> orientationPortraitStr; "LANDSCAPE" -> orientationLandscapeStr; else -> followSystemLabel } })
            }
            item {
                ChoiceSetting(stringResource(R.string.landscape_cover_side), null, Settings.LandscapeCoverSide, "LEFT", listOf("LEFT", "RIGHT"), Icons.Filled.SwapHoriz,
                    labelMapper = { v -> if (v == "RIGHT") coverSideRightStr else coverSideLeftStr })
            }
            item {
                ChoiceSetting(stringResource(R.string.landscape_nav_side), null, Settings.LandscapeNavSide, "LEFT", listOf("LEFT", "RIGHT"), Icons.Filled.SwapHoriz,
                    labelMapper = { v -> if (v == "RIGHT") coverSideRightStr else coverSideLeftStr })
            }
            item {
                ChoiceSetting(stringResource(R.string.home_landscape_sidebar), null, Settings.HomeLandscapeSidebar, "TOP", listOf("TOP", "LEFT"), Icons.Filled.SwapHoriz,
                    labelMapper = { v -> if (v == "LEFT") homeControlsLeftStr else homeControlsTopStr })
            }
            item {
                val edgeInset by Prefs.flow(ctx, Settings.EdgeInsetPx, 0).collectAsState(initial = 0)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(stringResource(R.string.edge_inset_title), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.edge_inset_sub), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = edgeInset.toFloat(),
                        onValueChange = { scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.EdgeInsetPx, it.toInt()) } },
                        valueRange = 0f..60f,
                        steps = 59
                    )
                    Text("$edgeInset px", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item { SectionHeader(stringResource(R.string.songs_tab_order)) }
            item { SongsTabOrderSetting() }
            item { SectionHeader(stringResource(R.string.section_misc)) }
            item {
                ChoiceSetting(stringResource(R.string.default_open_tab), null, Settings.DefaultOpenTab, "Home",
                    listOf("Home", "Songs", "Playlists", "Profile"), Icons.Filled.Home,
                    labelMapper = { v -> when (v) { "Home" -> tabHomeStr; "Songs" -> tabSongsStr; "Playlists" -> tabNowPlayingStr; "Profile" -> tabProfileStr; else -> v } })
            }
            item {
                ChoiceSetting(stringResource(R.string.grid_cell_size), null, Settings.GridCellSize, "MEDIUM", listOf("SMALL", "MEDIUM", "LARGE"), Icons.Filled.GridView,
                    labelMapper = { v -> when (v) { "SMALL" -> gridSmallStr; "LARGE" -> gridLargeStr; else -> gridMediumStr } })
            }
            item {
                ChoiceSetting(stringResource(R.string.language), null, Settings.Language, "",
                    listOf("", "ZH", "TW", "EN"), Icons.Filled.Language,
                    labelMapper = { v -> when (v) { "EN" -> "English"; "ZH" -> "简体中文"; "TW" -> "繁體中文"; else -> followSystemLabel } })
            }
            item { SectionHeader(stringResource(R.string.app_icon_title)) }
            item {
                val appIcon by Prefs.flow(ctx, Settings.AppIcon, "DEFAULT").collectAsState(initial = "DEFAULT")
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val opts = listOf(
                        "DEFAULT" to R.drawable.icon_preview_default,
                        "TEAL" to R.drawable.icon_preview_teal,
                        "WHITE" to R.drawable.icon_preview_white,
                        "PURPLE" to R.drawable.icon_preview_purple,
                        "BLUE" to R.drawable.icon_preview_blue,
                        "CREAM" to R.drawable.icon_preview_cream
                    )
                    opts.forEach { (key, resId) ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable {
                            scope.launch(Dispatchers.IO) { Prefs.write(ctx, Settings.AppIcon, key) }
                            applyAppIconAlias(ctx, key)
                        }) {
                            Image(painterResource(resId), null, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)))
                            Text(
                                stringResource(when (key) {
                                    "TEAL" -> R.string.icon_teal
                                    "WHITE" -> R.string.icon_white
                                    "PURPLE" -> R.string.icon_purple
                                    "BLUE" -> R.string.icon_blue
                                    "CREAM" -> R.string.icon_cream
                                    else -> R.string.icon_default
                                }),
                                style = MaterialTheme.typography.bodySmall
                            )
                            RadioButton(selected = appIcon == key, onClick = null)
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/** Per-source login/session row + dialog (web login, Kugou QR, manual cookie paste, clear). */
@Composable
internal fun SessionSetting(session: SourceSession) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cookie by remember(session) { SessionBridge.observe(session, ctx) }.collectAsState(initial = "")
    val label = sourceLabel(session.source)
    var open by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var mode by remember { mutableIntStateOf(0) } // 0 = web, 1 = QR, 2 = manual
    var qrTick by remember { mutableIntStateOf(0) }
    var qrKey by remember { mutableStateOf<String?>(null) }
    var qrImage by remember { mutableStateOf<Bitmap?>(null) }
    var qrStatus by remember { mutableIntStateOf(-1) }
    val webView = remember { arrayOfNulls<WebView>(1) }
    val qrProvider = remember(session) {
        // Null-safe: an unloaded (disabled) source has no client to log in with.
        StreamResolver.sourceOrNull(session.source)?.let { client ->
            StreamResolver.descriptorOf(session.source).qrLogin(client)
        }
    }

    Row(
        Modifier.fillMaxWidth().clickable { draft = cookie; mode = 0; open = true }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Person, null, Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.cookie_login_title))
            Text(
                stringResource(
                    if (cookie.isBlank()) R.string.cookie_unset
                    else R.string.cookie_set
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    if (open) {
        DisposableEffect(open) {
            onDispose {
                webView[0]?.destroy()
                webView[0] = null
            }
        }
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(stringResource(R.string.cookie_login_title)) },
            text = {
                // Short landscape (~<500dp tall): cap + scroll the dialog
                // body, and shrink the QR/WebView so the 360dp WebView no
                // longer pushes the whole dialog off a landscape phone.
                val loginLowH = LocalWindowAdaptive.current.lowHeight
                Column(Modifier.heightIn(max = if (loginLowH) 280.dp else 520.dp).verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { mode = 0 }) {
                            Text(
                                stringResource(R.string.cookie_web_login),
                                fontWeight = if (mode == 0) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                        if (qrProvider != null) {
                            TextButton(onClick = { mode = 1; qrTick++ }) {
                                Text(
                                    stringResource(R.string.qr_login),
                                    fontWeight = if (mode == 1) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                        TextButton(onClick = { mode = 2 }) {
                            Text(
                                stringResource(R.string.cookie_manual),
                                fontWeight = if (mode == 2) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                    when (mode) {
                        2 -> {
                            Text(
                                stringResource(R.string.cookie_manual_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = draft,
                                onValueChange = { draft = it },
                                label = { Text("Cookie") },
                                minLines = 3
                            )
                        }
                        1 -> {
                            if (qrProvider != null) {
                                LaunchedEffect(qrTick) {
                                    qrStatus = -1
                                    qrKey = null
                                    qrImage = null
                                    val created = try { qrProvider?.qrLoginCreate() } catch (e: Exception) { null }
                                    qrKey = created?.key
                                    qrImage = decodeQrImage(created?.image)
                                    if (qrKey == null) {
                                        qrStatus = -2
                                        return@LaunchedEffect
                                    }
                                    while (true) {
                                        delay(2000)
                                        val key = qrKey ?: break
                                        val st = try { qrProvider?.qrLoginCheck(key) } catch (e: Exception) { null }
                                            ?: continue
                                        qrStatus = st.status
                                        if (st.status == 4) {
                                            val qrCookie = qrProvider?.qrLoginCookie(st)
                                            if (qrCookie != null) SessionBridge.update(session, ctx, qrCookie)
                                            break
                                        }
                                        if (st.status == 0) break
                                    }
                                }
                                    Column(
                                    Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    val bmp = qrImage
                                    if (bmp != null) {
                                        Image(bmp.asImageBitmap(), null, Modifier.size(if (loginLowH) 140.dp else 220.dp))
                                    } else {
                                        CircularProgressIndicator()
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        stringResource(
                                            when (qrStatus) {
                                                0 -> R.string.qr_expired
                                                2 -> R.string.qr_scanned
                                                4 -> R.string.qr_success
                                                -2 -> R.string.qr_failed
                                                else -> R.string.qr_waiting
                                            }
                                        ),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    TextButton(onClick = { qrTick++ }) {
                                        Text(stringResource(R.string.qr_refresh))
                                    }
                                }
                            }
                        }
                        else -> {
                            Text(
                                stringResource(R.string.cookie_login_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            AndroidView(
                                factory = { c ->
                                    WebView(c).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        settings.allowFileAccess = false
                                        settings.useWideViewPort = true
                                        settings.loadWithOverviewMode = true
                                        settings.builtInZoomControls = true
                                        settings.displayZoomControls = false
                                        settings.userAgentString =
                                            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
                                        webViewClient = WebViewClient()
                                        CookieManager.getInstance().setAcceptCookie(true)
                                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                                        webView[0] = this
                                        loadUrl(session.loginUrl)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(if (loginLowH) 160.dp else 360.dp)
                            )
                        }
                    }
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) { SessionBridge.update(session, ctx, null) }
                        open = false
                    }) { Text(stringResource(R.string.clear)) }
                }
            },
            confirmButton = {
                if (mode == 1) {
                    TextButton(onClick = { open = false }) {
                        Text(stringResource(R.string.ok_btn))
                    }
                } else {
                    TextButton(onClick = {
                        scope.launch(Dispatchers.IO) {
                            if (mode == 2) SessionBridge.update(session, ctx, draft)
                            else SessionBridge.capture(session, ctx)
                        }
                        open = false
                    }) { Text(stringResource(R.string.save)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
