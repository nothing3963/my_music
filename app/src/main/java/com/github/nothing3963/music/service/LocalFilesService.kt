package com.github.nothing3963.music.service

import android.annotation.SuppressLint
import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.os.Build
import android.net.Uri
import android.provider.MediaStore
import com.github.nothing3963.music.R
import com.github.nothing3963.music.constants.Settings
import com.github.nothing3963.music.db.MusicDatabase
import com.github.nothing3963.music.db.artistKey
import com.github.nothing3963.music.db.entities.Artist
import com.github.nothing3963.music.db.entities.SearchHistory
import com.github.nothing3963.music.db.entities.SongArtistMap
import com.github.nothing3963.music.db.isMissingAlbum
import com.github.nothing3963.music.db.mergeSourceIds
import com.github.nothing3963.music.db.normalizeKeyPart
import com.github.nothing3963.music.db.parseSourceIds
import com.github.nothing3963.music.db.resolveExistingSong
import com.github.nothing3963.music.models.AlbumRef
import com.github.nothing3963.music.models.SongItem
import com.github.nothing3963.music.models.Source
import com.github.nothing3963.music.network.NetLog
import com.github.nothing3963.music.utils.Prefs
import com.github.nothing3963.music.vm.AppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Local MediaStore files: listing, tag refresh, matching unmerged files,
 * deletion (with the scoped-storage consent signal), and search history.
 * Sits on top of [LibraryCore] for row resolution and per-source rows.
 */
class LocalFilesService(
    private val context: Context,
    private val db: MusicDatabase,
    private val library: LibraryCore,
    private val tagReader: LocalTagReader,
    private val localizedString: suspend (Int, Array<out Any>) -> String
) {

    /** Local audio files from MediaStore (requires audio permission), filtered by minimum file size. */
    suspend fun localSongs(): List<SongItem> = withContext(Dispatchers.IO) {
        val minMb = Prefs.readAsync(context, Settings.LocalMinAudioSizeMb, "1").toIntOrNull() ?: 1
        val minSec = Prefs.readAsync(context, Settings.LocalMinDurationSec, "30").toIntOrNull() ?: 30
        val unknownTitle = localizedString(R.string.unknown_song, emptyArray())
        val out = mutableListOf<SongItem>()
        try {
            val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val proj = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_ADDED
            )
            context.contentResolver.query(uri, proj, null, null, MediaStore.Audio.Media.TITLE + " ASC")?.use { c ->
                val idI = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleI = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistI = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumI = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdI = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durI = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeI = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateAddedI = c.getColumnIndex(MediaStore.Audio.Media.DATE_ADDED)
                while (c.moveToNext()) {
                    if (!passesLocalMinSize(c.getLong(sizeI), minMb)) continue
                    if (!passesLocalMinDuration(c.getLong(durI), minSec)) continue
                    val mid = c.getLong(idI)
                    val albumId = c.getLong(albumIdI)
                    val artist = c.getString(artistI) ?: ""
                    out.add(
                        SongItem(
                            id = mid.toString(),
                            title = c.getString(titleI) ?: unknownTitle,
                            duration = c.getLong(durI) / 1000,
                            artists = com.github.nothing3963.music.db.artistRefsFrom(artist),
                            album = AlbumRef(
                                albumId.toString(),
                                c.getString(albumI)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                            ),
                            thumbnailUrl = if (albumId > 0) "content://media/external/audio/albumart/$albumId" else null,
                            source = Source.LOCAL,
                            artistText = com.github.nothing3963.music.db.normalizeArtistText(artist).takeIf { it.isNotBlank() },
                            dateAdded = if (dateAddedI >= 0) c.getLong(dateAddedI) else 0L
                        )
                    )
                }
            }
        } catch (e: Exception) {
            NetLog.log("localSongs EXC ${e.javaClass.simpleName}: ${e.message}")
        }
        out
    }

    /** File path + size of a local MediaStore song, for the info dialog. */
    suspend fun localFileMeta(item: SongItem): Pair<String, Long>? = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, item.id)
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Audio.Media.DATA, MediaStore.Audio.Media.SIZE),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) to c.getLong(1) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Re-reads the local file's MP3TAG/MediaStore metadata and updates the library row. */
    suspend fun refreshLocalSong(item: SongItem): Boolean = withContext(Dispatchers.IO) {
        try {
            val localId = if (item.source == Source.LOCAL) item.id else {
                val row = library.resolveLibraryRow(item)
                row?.let { parseSourceIds(it.sourceIds)["LOCAL"] }
            } ?: return@withContext false
            val tag = tagReader.read(localId) ?: return@withContext false
            val row = library.resolveLibraryRow(item) ?: return@withContext false
            val key = resolveExistingSong(
                db.songDao(),
                tag.title?.takeIf { it.isNotBlank() } ?: row.title,
                tag.artist,
                tag.album,
                Source.LOCAL.name
            )?.id ?: row.id
            val thumb = try {
                val albumId = context.contentResolver.query(
                    Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, localId),
                    arrayOf(MediaStore.Audio.Media.ALBUM_ID), null, null, null
                )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
                if (albumId > 0) "content://media/external/audio/albumart/$albumId" else null
            } catch (e: Exception) { null }
            val updated = db.songDao().getById(key) ?: row
            db.songDao().insert(
                updated.copy(
                    title = tag.title?.takeIf { it.isNotBlank() } ?: updated.title,
                    albumName = tag.album?.takeIf { !isMissingAlbum(it) } ?: updated.albumName,
                    duration = if ((tag.duration) > 0) tag.duration else updated.duration,
                    thumbnailUrl = thumb ?: updated.thumbnailUrl,
                    modifyDate = System.currentTimeMillis()
                )
            )
            val artistName = tag.artist?.takeIf { it.isNotBlank() }
            if (!artistName.isNullOrBlank()) {
                val names = com.github.nothing3963.music.db.splitArtistNames(artistName)
                db.mapDao().deleteSongArtists(key)
                names.forEachIndexed { idx, name ->
                    val aid = artistKey(name)
                    if (db.artistDao().getById(aid) == null) {
                        db.artistDao().insert(
                            Artist(id = aid, name = name, sourceIds = mergeSourceIds(null, Source.LOCAL.name, null))
                        )
                    }
                    db.mapDao().insertSongArtists(listOf(SongArtistMap(key, aid, idx)))
                }
            }
            // Store the local file's own tag data for the local source tab.
            val fileSize = if (tag.size > 0) tag.size else try {
                File(tag.path ?: "").takeIf { it.isFile }?.length() ?: 0L
            } catch (e: Exception) { 0L }
            library.storeSourceInfo(
                key,
                SongItem(
                    id = localId,
                    title = tag.title ?: "",
                    artists = com.github.nothing3963.music.db.artistRefsFrom(artistName),
                    album = tag.album?.let { AlbumRef(null, it) },
                    duration = tag.duration,
                    thumbnailUrl = thumb,
                    source = Source.LOCAL,
                    artistText = com.github.nothing3963.music.db.normalizeArtistText(artistName),
                    trackNumber = tag.track,
                    releaseYear = tag.year
                ),
                filePath = tag.path,
                fileSize = fileSize
            )
            true
        } catch (e: Exception) {
            false
        }
    }

    /** Finds an unmerged local MediaStore file matching title (+artist/album), preferring an album match. */
    suspend fun findLocalMediaId(title: String, artist: String?, album: String?): String? = withContext(Dispatchers.IO) {
        try {
            if (title.isBlank()) return@withContext null
            val selection = StringBuilder("TITLE = ?")
            val args = mutableListOf(title)
            if (!artist.isNullOrBlank()) {
                selection.append(" AND ARTIST = ?")
                args.add(artist)
            }
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.ALBUM
                ),
                selection.toString(), args.toTypedArray(), null
            )?.use { c ->
                var firstId: String? = null
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    if (firstId == null) firstId = id
                    val a = c.getString(1)
                    if (!album.isNullOrBlank() && a != null &&
                        normalizeKeyPart(a) == normalizeKeyPart(album)
                    ) {
                        return@use id
                    }
                }
                firstId
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Deletes the local file backing [item] (system consent flow on scoped storage). */
    suspend fun deleteLocalFile(item: SongItem): AppViewModel.LocalDeleteResult = withContext(Dispatchers.IO) {
        val uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, item.id)
        try {
            val deleted = context.contentResolver.delete(uri, null, null)
            if (deleted > 0) AppViewModel.LocalDeleteResult.Deleted else AppViewModel.LocalDeleteResult.Failed
        } catch (e: Exception) {
            // RecoverableSecurityException (API 29) + RemoteAction (API 26)
            // only exist on newer devices; older ones surface a plain failure.
            val sender = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) recoverConsentSender(e) else null
            if (sender != null) AppViewModel.LocalDeleteResult.NeedsConsent(sender)
            else AppViewModel.LocalDeleteResult.Failed
        }
    }

    /** Guarantee-friendly route to the consent intent embedded by the
     *  platform. API 29+ only; `RemoteAction` is API 26+, so the `when`
     *  branch is unreachable below API 29. */
    @androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
    private fun recoverConsentSender(e: Exception): IntentSender? {
        val rse = e as? RecoverableSecurityException ?: return null
        return rse.userAction.actionIntent.intentSender
    }


    /** Record a search query without duplicates: existing rows for the query are
     *  removed first (so it moves to the front), and any legacy duplicate rows
     *  left by older versions are cleaned up. */
    suspend fun recordSearchHistory(q: String) = withContext(Dispatchers.IO) {
        try {
            val dao = db.miscDao()
            dao.deleteSearchHistory(q)
            dao.dedupeSearchHistory()
            dao.insertSearchHistory(SearchHistory(query = q))
        } catch (e: Exception) { }
    }

    suspend fun clearSearchHistory() = withContext(Dispatchers.IO) {
        try { db.miscDao().deleteAllSearchHistory() } catch (e: Exception) { }
    }
}
