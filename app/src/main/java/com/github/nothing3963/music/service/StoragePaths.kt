package com.github.nothing3963.music.service

import android.content.Context
import android.os.Environment
import androidx.datastore.preferences.core.Preferences
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.utils.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import java.io.File

/** Download/cache directory resolution and blocking preference reads. */
class StoragePaths(private val context: Context) {

    fun downloadDir(): File {
        val useCustom = runBlockingPref(Settings.UseCustomDownloadPath, false)
        val custom = runBlockingPref(Settings.CustomDownloadPath, "")
        if (useCustom && custom.isNotBlank()) {
            val f = File(custom)
            try { f.mkdirs(); if (f.canWrite()) return f } catch (_: Exception) { }
        }
        val pub = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        try { pub.mkdirs(); if (pub.canWrite()) return pub } catch (_: Exception) { }
        val appExt = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir
        return appExt
    }

    fun cacheDir(): File = File(context.cacheDir, "media_cache")

    fun <T> runBlockingPref(key: Preferences.Key<T>, default: T): T =
        runBlocking(Dispatchers.IO) { Prefs.readAsync(context, key, default) }
}
