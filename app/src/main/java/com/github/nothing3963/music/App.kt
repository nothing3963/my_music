package com.github.nothing3963.music

import android.app.Application
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.network.SourceLog
import com.github.nothing3963.music.playback.StreamResolver
import com.github.nothing3963.music.utils.Prefs
import okio.Path.Companion.toOkioPath
import timber.log.Timber
import java.io.File

class App : Application() {
    // Resolve on each access: backup import closes and reopens the Room instance.
    val database: MusicDatabase
        get() = MusicDatabase.get(this)

    override fun onCreate() {
        super.onCreate()
        Timber.plant(Timber.DebugTree())
        SourceLog.sink = { t, m -> if (t != null) Timber.w(t, m) else Timber.w(m) }
        // External app-private dir so the diagnostic log is pullable via adb.
        NetLog.file = File(getExternalFilesDir(null) ?: filesDir, "netlog.txt")
        StreamResolver.librarySongDao = database.songDao()
        StreamResolver.appContext = applicationContext
        // Route image fetches through the shared proxy-aware OkHttp client
        // (also honours the in-app proxy setting when it changes).
        try {
            SingletonImageLoader.setSafe { ctx ->
                // Image disk-cache cap from settings (applied at startup; Coil
                // disk caches cannot be resized at runtime).
                val maxImageMb = try {
                    Prefs.read(ctx, Settings.MaxImageCacheSize, 512)
                } catch (e: Exception) {
                    512
                }
                ImageLoader.Builder(ctx)
                    .diskCache {
                        DiskCache.Builder()
                            .directory(File(ctx.cacheDir, "image_cache").toOkioPath())
                            .maxSizeBytes(maxImageMb.coerceAtLeast(64).toLong() * 1024L * 1024L)
                            .build()
                    }
                    .components {
                        add(OkHttpNetworkFetcherFactory(callFactory = { StreamResolver.http }))
                    }
                    .build()
            }
        } catch (e: Throwable) {
            Timber.w(e, "coil loader setup failed")
        }
    }
}
