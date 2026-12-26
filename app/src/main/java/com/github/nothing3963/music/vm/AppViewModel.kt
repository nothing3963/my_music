package com.github.nothing3963.music.vm

import android.app.Application
import android.content.IntentSender
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.github.nothing3963.music.App
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.playback.SessionBridge
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.service.DownloadService
import com.github.nothing3963.music.service.HistoryService
import com.github.nothing3963.music.service.ImportService
import com.github.nothing3963.music.service.LibraryCore
import com.github.nothing3963.music.service.LibraryRepairService
import com.github.nothing3963.music.service.LocalFilesService
import com.github.nothing3963.music.service.LocalTagReader
import com.github.nothing3963.music.network.formatPublicLyricsEnabled
import com.github.nothing3963.music.network.formatPublicLyrics
import com.github.nothing3963.music.network.parsePublicLyricsEnabled
import com.github.nothing3963.music.network.parsePublicLyricsOrder
import com.github.nothing3963.music.network.PublicLyricsSource
import com.github.nothing3963.music.service.LyricsService
import com.github.nothing3963.music.service.parseLyricsSourceOverrides
import com.github.nothing3963.music.service.PlaylistService
import com.github.nothing3963.music.service.SongInfoRefresher
import com.github.nothing3963.music.service.SourceService
import com.github.nothing3963.music.service.StoragePaths
import com.github.nothing3963.music.utils.AppLocale
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AppViewModel(app: Application) : AndroidViewModel(app) {
    val db get() = (getApplication<App>()).database

    // Service layer (service/): business logic lives there; this ViewModel
    // only constructs the graph and re-exposes the same signatures as thin
    // forwards (see the AppViewModel.*.kt domain files).
    internal val tagReader = LocalTagReader(app)
    internal val library = LibraryCore(db, tagReader)
    internal val sources = SourceService(app, db, library) { resId, args -> localizedString(resId, *args) }
    internal val paths = StoragePaths(app)
    internal val playlists = PlaylistService(db, library, sources) { resId, args -> localizedString(resId, *args) }
    internal val downloads = DownloadService(app, db, library, paths)
    internal val imports = ImportService(sources, playlists) { resId, args -> localizedString(resId, *args) }
    internal val refresher = SongInfoRefresher(db, library, sources, tagReader)
    internal val localFiles = LocalFilesService(app, db, library, tagReader) { resId, args -> localizedString(resId, *args) }
    internal val history = HistoryService(db, library)
    internal val libraryRepair = LibraryRepairService(db)
    internal val lyricsSvc = LyricsService(app, sources)

    /** Resource string in the persisted app language (the Application context alone follows the system locale). */
    internal suspend fun localizedString(@StringRes resId: Int, vararg args: Any): String {
        val ctx = getApplication<Application>()
        val stored = Prefs.readAsync(ctx, Settings.Language, "").uppercase()
        val locale = AppLocale.from(stored, ctx.resources.configuration.locales[0])
        val cfg = Configuration(ctx.resources.configuration).apply { setLocale(locale) }
        return ctx.createConfigurationContext(cfg).getString(resId, *args)
    }

    init {
        viewModelScope.launch {
            val visitor = Prefs.readAsync(getApplication(), Settings.VisitorData, "")
            StreamResolver.sources.mapNotNull { it.session }.forEach { SessionBridge.load(it, getApplication()) }
            StreamResolver.applyVisitorData(visitor.takeIf { it.isNotBlank() })
            StreamResolver.ensureVisitorData()
            val fetched = StreamResolver.visitorData()
            if (!fetched.isNullOrBlank()) Prefs.write(getApplication(), Settings.VisitorData, fetched)
            StreamResolver.applyProxyFromPrefs(getApplication())
            refreshSourceConfig()
            migrateLegacyLyricsSettings()
            normalizePublicLyricsEnabled()
            rescorePublicLyricsOrder()
        }
    }

    /**
     * One-time repair for the public-lyrics enabled pref: an earlier build
     * read a stored "" as "never configured", so an all-off write looked
     * identical to the defaults. A blank stored value is rewritten to the
     * default set once; the marker then leaves a later genuine all-off ""
     * untouched (parsePublicLyricsEnabled reads "" as explicitly empty).
     *
     * Also folds the legacy standalone EnableLrcLib switch into this set:
     * the order pref gains LRCLIB in its default slot (when missing), and
     * while the pref is still absent (never configured) the boolean seeds
     * it. Once the set exists, the boolean is ignored.
     */
    private suspend fun normalizePublicLyricsEnabled() {
        val app = getApplication<Application>()
        if (Prefs.readAsync(app, Settings.PublicLyricsEnabledNormalized, false)) return
        var enabledSet = parsePublicLyricsEnabled(Prefs.readNullableAsync(app, Settings.PublicLyricsEnabled))
        // Legacy EnableLrcLib seeds only the never-configured (null) case;
        // a configured set (including an explicit all-off "") is respected.
        if (Prefs.readNullableAsync(app, Settings.PublicLyricsEnabled) == null) {
            val legacyOn = Prefs.readAsync(app, Settings.EnableLrcLib, true)
            enabledSet = if (legacyOn) enabledSet + PublicLyricsSource.LRCLIB else enabledSet - PublicLyricsSource.LRCLIB
        }
        if (enabledSet != parsePublicLyricsEnabled(Prefs.readNullableAsync(app, Settings.PublicLyricsEnabled)) ||
            Prefs.readNullableAsync(app, Settings.PublicLyricsEnabled).isNullOrBlank()
        ) {
            Prefs.write(app, Settings.PublicLyricsEnabled, formatPublicLyricsEnabled(enabledSet))
        }
        val order = parsePublicLyricsOrder(Prefs.readAsync(app, Settings.PublicLyricsOrder, formatPublicLyrics(PublicLyricsSource.DEFAULT_ORDER)))
        if (PublicLyricsSource.LRCLIB !in order) {
            Prefs.write(app, Settings.PublicLyricsOrder, formatPublicLyrics(order))
        }
        Prefs.write(app, Settings.PublicLyricsEnabledNormalized, true)
    }

    /**
     * One-time adoption of the re-scored public-lyrics default order
     * (LastWave -> Karalyr -> LrcLib -> Lrcmux -> AMLL; see
     * [PublicLyricsSource.DEFAULT_ORDER]). Only a stored order that
     * still equals the previous default exactly is rewritten: a
     * user-customized order is left untouched, and an absent pref
     * picks up the new default on its own. Guarded by its own marker
     * because the enabled-set normalization above already ran on
     * existing installs.
     */
    private suspend fun rescorePublicLyricsOrder() {
        val app = getApplication<Application>()
        if (Prefs.readAsync(app, Settings.PublicLyricsOrderRescored, false)) return
        val stored = Prefs.readNullableAsync(app, Settings.PublicLyricsOrder)
        val previousDefault = formatPublicLyrics(
            listOf(
                PublicLyricsSource.AMLL, PublicLyricsSource.KARALYR,
                PublicLyricsSource.LASTWAVE, PublicLyricsSource.LRCMUX, PublicLyricsSource.LRCLIB
            )
        )
        if (stored == previousDefault) {
            Prefs.write(
                app, Settings.PublicLyricsOrder,
                formatPublicLyrics(PublicLyricsSource.DEFAULT_ORDER)
            )
        }
        Prefs.write(app, Settings.PublicLyricsOrderRescored, true)
    }

    /**
     * One-time move of the old global lyrics Prefs into per-song columns:
     * the mediaId-keyed source overrides land on the matching song rows,
     * and the single global offset applies to every song that still has
     * the default 0. Runs once (guarded by LyricsSettingsMigrated) so a
     * later per-song reset is never overwritten by the legacy values.
     */
    private suspend fun migrateLegacyLyricsSettings() {
        val app = getApplication<Application>()
        if (Prefs.readAsync(app, Settings.LyricsSettingsMigrated, false)) return
        val raw = Prefs.readAsync(app, Settings.LyricsSourceOverrides, "")
        val legacyOffset = Prefs.readAsync(app, Settings.LyricsOffsetMs, 0)
        val dao = db.songDao()
        if (raw.isNotBlank()) {
            parseLyricsSourceOverrides(raw).forEach { (mediaId, provider) ->
                val (source, rawId) = com.github.nothing3963.music.models.SongItem.fromMediaId(mediaId)
                val probe = com.github.nothing3963.music.models.SongItem(id = rawId, title = "", source = source)
                val key = com.github.nothing3963.music.db.dbKeyOf(probe)
                // AUTO stored nothing per-song; any other value is a pick.
                if (!provider.equals("AUTO", ignoreCase = true)) {
                    dao.setLyricsSource(key, provider.trim().uppercase())
                }
            }
        }
        if (legacyOffset != 0) {
            dao.getAll().filter { it.lyricsOffsetMs == 0 }.forEach { song ->
                dao.setLyricsOffsetMs(song.id, legacyOffset)
            }
        }
        Prefs.write(app, Settings.LyricsSettingsMigrated, true)
    }

    fun applyProxyFromPrefs() {
        viewModelScope.launch(Dispatchers.IO) {
            StreamResolver.applyProxyFromPrefs(getApplication())
        }
    }

    sealed interface LocalDeleteResult {
        data object Deleted : LocalDeleteResult
        data class NeedsConsent(val sender: IntentSender) : LocalDeleteResult
        data object Failed : LocalDeleteResult
    }

    /** User choice when a download target filename already exists. */
    sealed interface DownloadConflictAction {
        data object Overwrite : DownloadConflictAction
        data object Cancel : DownloadConflictAction
        /** Save under [newFileName] (null = auto-unique suffix on the generated name). */
        data class Rename(val newFileName: String? = null) : DownloadConflictAction
    }

    enum class DownloadOutcome { DONE, CANCELLED, FAILED }
}
