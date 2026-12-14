package com.github.nothing3963.music.vm

import android.app.Application
import android.content.res.Configuration
import android.os.Environment
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.github.nothing3963.music.App
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.network.InnertubeClient
import com.github.nothing3963.music.playback.SourceClients
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.service.DownloadService
import com.github.nothing3963.music.service.HistoryService
import com.github.nothing3963.music.service.ImportService
import com.github.nothing3963.music.service.LibraryCore
import com.github.nothing3963.music.service.LocalFilesService
import com.github.nothing3963.music.service.LocalTagReader
import com.github.nothing3963.music.service.LyricsService
import com.github.nothing3963.music.service.PlaylistService
import com.github.nothing3963.music.service.SongInfoRefresher
import com.github.nothing3963.music.service.SourceService
import com.github.nothing3963.music.service.StoragePaths
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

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
    internal val lyricsSvc = LyricsService(app, sources)

    /** Resource string in the persisted app language (the Application context alone follows the system locale). */
    internal suspend fun localizedString(@StringRes resId: Int, vararg args: Any): String {
        val ctx = getApplication<Application>()
        val stored = Prefs.readAsync(ctx, Settings.Language, "").uppercase()
        val locale = when (stored) {
            "EN" -> Locale.ENGLISH
            "ZH" -> Locale.SIMPLIFIED_CHINESE
            else -> if (ctx.resources.configuration.locales[0].language == "zh") {
                Locale.SIMPLIFIED_CHINESE
            } else {
                Locale.ENGLISH
            }
        }
        val cfg = Configuration(ctx.resources.configuration).apply { setLocale(locale) }
        return ctx.createConfigurationContext(cfg).getString(resId, *args)
    }

    init {
        viewModelScope.launch {
            val visitor = Prefs.readAsync(getApplication(), Settings.VisitorData, "")
            StreamResolver.sources.mapNotNull { it.session }.forEach { it.load(getApplication()) }
            val innertube = SourceClients.find<InnertubeClient>(StreamResolver.sources)
            innertube.visitorData = visitor.takeIf { it.isNotBlank() } ?: innertube.visitorData
            StreamResolver.ensureVisitorData()
            val fetched = innertube.visitorData
            if (!fetched.isNullOrBlank()) Prefs.write(getApplication(), Settings.VisitorData, fetched)
            StreamResolver.applyProxyFromPrefs(getApplication())
            refreshSourceConfig()
        }
    }

    fun applyProxyFromPrefs() {
        viewModelScope.launch(Dispatchers.IO) {
            StreamResolver.applyProxyFromPrefs(getApplication())
        }
    }

    sealed interface LocalDeleteResult {
        data object Deleted : LocalDeleteResult
        data class NeedsConsent(val sender: android.content.IntentSender) : LocalDeleteResult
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
