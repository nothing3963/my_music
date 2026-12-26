package com.github.nothing3963.music.constants

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/**
 * Preference keys. Stored values remain meaningful across app upgrades,
 * so key names and defaults should only change deliberately.
 */
object Settings {
    // appearance
    val DynamicTheme = booleanPreferencesKey("dynamicTheme")
    val DarkMode = stringPreferencesKey("darkMode") // enum name: AUTO/ON/OFF
    val PureBlack = booleanPreferencesKey("pureBlack")
    val PrivacyAgreed = booleanPreferencesKey("privacyAgreed")
    val PlayerTextAlignment = stringPreferencesKey("playerTextAlignment") // CENTER/START/END
    val ScreenOrientation = stringPreferencesKey("screenOrientation") // SYSTEM/PORTRAIT/LANDSCAPE
    val LandscapeCoverSide = stringPreferencesKey("landscapeCoverSide") // LEFT/RIGHT
    val LandscapeNavSide = stringPreferencesKey("landscapeNavSide") // LEFT/RIGHT: side of the wide-window navigation rail (default LEFT)
    val HomeLandscapeSidebar = stringPreferencesKey("homeLandscapeSidebar") // TOP/LEFT: home controls pinned top or in a left sidebar on landscape (default TOP)
    val EdgeInsetPx = intPreferencesKey("edgeInsetPx") // manual whole-UI edge avoidance in physical px (default 0; user-tuned per device)
    val DefaultOpenTab = stringPreferencesKey("defaultOpenTab")
    val GridCellSize = stringPreferencesKey("gridCellSize")
    val ShowProfileQuote = booleanPreferencesKey("showProfileQuote")
    val SongsTabOrder = stringPreferencesKey("songsTabOrder") // comma-separated SongsTab names

    // content / network
    // Legacy standalone LrcLib switch, folded into PublicLyricsEnabled at
    // startup (see AppViewModel.normalizePublicLyricsEnabled); no longer
    // read by any feature code.
    val EnableLrcLib = booleanPreferencesKey("enableLrcLib")
    // Public lyric libraries (LastWave / Karalyr / LrcLib / Lrcmux / AMLL),
    // tried after the own source / embedded lyrics and before the
    // candidate sources. Enabled (absent = per-library defaults) and
    // Order are comma-separated lists of PublicLyricsSource names.
    val PublicLyricsMasterEnabled = booleanPreferencesKey("publicLyricsMasterEnabled")
    val PublicLyricsEnabled = stringPreferencesKey("publicLyricsEnabled")
    val PublicLyricsEnabledNormalized = booleanPreferencesKey("publicLyricsEnabledNormalized")
    val PublicLyricsOrder = stringPreferencesKey("publicLyricsOrder")
    val PublicLyricsOrderRescored = booleanPreferencesKey("publicLyricsOrderRescored")
    val ProxyEnabled = booleanPreferencesKey("proxyEnabled")
    val ProxyUrl = stringPreferencesKey("proxyUrl")
    val ProxyType = stringPreferencesKey("proxyType")
    val AudioQuality = stringPreferencesKey("audioQuality")
    val DownloadAudioQuality = stringPreferencesKey("downloadAudioQuality") // global default download quality
    val DownloadFileNamePattern = stringPreferencesKey("downloadFileNamePattern") // $artists - $song.$format
    val SourceListenQualities = stringPreferencesKey("sourceListenQualities") // SOURCE=value;...
    val SourceDownloadQualities = stringPreferencesKey("sourceDownloadQualities")

    // playback
    val PersistentQueue = booleanPreferencesKey("persistentQueue")
    val SkipSilence = booleanPreferencesKey("skipSilence")
    val AudioNormalization = booleanPreferencesKey("audioNormalization")
    val LocalMinAudioSizeMb = stringPreferencesKey("localMinAudioSizeMb") // MB as string, default 1
    val LocalMinDurationSec = stringPreferencesKey("localMinDurationSec") // seconds as string, default 30
    val AutoLoadMore = booleanPreferencesKey("autoLoadMore")
    val AutoSkipNextOnError = booleanPreferencesKey("autoSkipNextOnError")
    val StopMusicOnTaskClear = booleanPreferencesKey("stopMusicOnTaskClear")
    val EqualizerEnabled = booleanPreferencesKey("equalizerEnabled")
    val EqualizerPreset = stringPreferencesKey("equalizerPreset") // FLAT/POP/ROCK/JAZZ/CLASSICAL/CUSTOM
    val EqualizerBands = stringPreferencesKey("equalizerBands") // comma-separated millibel gains

    // cache / history
    val MaxImageCacheSize = intPreferencesKey("maxImageCacheSize")
    val MaxSongCacheSize = intPreferencesKey("maxSongCacheSize")
    val PauseListenHistory = booleanPreferencesKey("pauseListenHistory")
    val PauseSearchHistory = booleanPreferencesKey("pauseSearchHistory")

    // account / innertube
    val VisitorData = stringPreferencesKey("visitorData")
    val InnerTubeCookie = stringPreferencesKey("innerTubeCookie")
    val AccountName = stringPreferencesKey("accountName")
    val AccountEmail = stringPreferencesKey("accountEmail")

    // player / lyrics
    val ShowLyrics = booleanPreferencesKey("showLyrics")
    val PlayCoverStyle = stringPreferencesKey("playCoverStyle") // CIRCLE / SQUARE
    val TranslateLyrics = booleanPreferencesKey("translateLyrics")
    // Legacy global lyrics settings (pre DB v12). Kept only so the stored
    // values can be migrated one-time onto each song row; no longer read
    // by the player screens.
    val LyricsSourceOverrides = stringPreferencesKey("lyricsSourceOverrides") // mediaId=SOURCE;... per-song lyrics provider picks
    val LyricsOffsetMs = intPreferencesKey("lyricsOffsetMs") // ms shift added to lyric timestamps vs audio (default 0)
    val LyricsSettingsMigrated = booleanPreferencesKey("lyricsSettingsMigrated") // one-time per-song migration done
    val LockQueue = booleanPreferencesKey("lockQueue")
    val DisableScreenshot = booleanPreferencesKey("disableScreenshot")
    val SearchSource = stringPreferencesKey("searchSource") // KUWO / YOUTUBE
    val RecommendedSource = stringPreferencesKey("recommendedSource") // home 推荐歌单 default source
    val RankingSource = stringPreferencesKey("rankingSource") // home 榜单 default source
    val CategorySource = stringPreferencesKey("categorySource") // home 分类 default source
    val Language = stringPreferencesKey("language") // ZH=简体 / TW=繁体 / EN / 空=跟随系统
    val BluetoothArtworkEnabled = booleanPreferencesKey("bluetoothArtworkEnabled")
    val BluetoothArtworkSize = stringPreferencesKey("bluetoothArtworkSize") // 160 / 200 / 256 / 512
    val BluetoothArtworkFormat = stringPreferencesKey("bluetoothArtworkFormat") // JPEG / PNG

    // sound-source configuration (comma-separated Source enum names)
    val SourceSearchEnabled = stringPreferencesKey("sourceSearchEnabled")
    val SourceRankingsEnabled = stringPreferencesKey("sourceRankingsEnabled")
    val SourceCategoriesEnabled = stringPreferencesKey("sourceCategoriesEnabled")
    val SourceRecommendationsEnabled = stringPreferencesKey("sourceRecommendationsEnabled")
    val SourceHideExplicitEnabled = stringPreferencesKey("sourceHideExplicitEnabled")
    val SourceCandidateOrder = stringPreferencesKey("sourceCandidateOrder")
    val SourceGlobalEnabled = stringPreferencesKey("sourceGlobalEnabled")
    // App-wide master switch for all network sources; off disables every source feature without erasing per-source config.
    val SourcesMasterEnabled = booleanPreferencesKey("sourcesMasterEnabled")
    val SourceLyricsEnabled = stringPreferencesKey("sourceLyricsEnabled")
    val SourceQualityRetryEnabled = stringPreferencesKey("sourceQualityRetryEnabled") // comma-separated Source names allowed to degrade quality and retry
    val AppIcon = stringPreferencesKey("appIcon") // DEFAULT / TEAL / WHITE / PURPLE / BLUE / CREAM
    val KugouCookie = stringPreferencesKey("kugouCookie") // token/userid/dfid/mid from Kugou login
    val KuwoCookie = stringPreferencesKey("kuwoCookie") // optional logged-in Kuwo cookie (hidden setting)
    val KuwoUseBodian = booleanPreferencesKey("kuwoUseBodian") // Kuwo play-url: allow the Bodian signed-audioUrl fallback (default on)
    val KugouUse7aApi = booleanPreferencesKey("kugouUse7aApi") // Kugou import via the third-party 7A API (default off)
    val QqUse7aApi = booleanPreferencesKey("qqUse7aApi") // QQ import via the third-party 7A API (default off)
    val KugouIgnoreWhenLoggedOut = booleanPreferencesKey("kugouIgnoreWhenLoggedOut") // Kugou: skip imports entirely while logged out (default off)
    val QqIgnoreWhenLoggedOut = booleanPreferencesKey("qqIgnoreWhenLoggedOut") // QQ: skip entirely while logged out (default off)

    // downloads
    val CustomDownloadPath = stringPreferencesKey("custom_download_path")
    val UseCustomDownloadPath = booleanPreferencesKey("use_custom_download_path")
}
