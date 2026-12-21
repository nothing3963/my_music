package com.github.nothing3963.music.models

/**
 * Built-in source kinds. The stored identifier of each kind is
 * [Source.storedId] (currently equal to the enum name); network plugins
 * own their identity via `SongSourceDescriptor.identity` and must keep
 * `sourceId ==` the registered enum's storedId (host asserts at startup).
 */
enum class Source {
    YOUTUBE, KUWO, LOCAL, KUGOU, QQ, NETEASE;

    /** Stable identifier persisted in prefs / DB (plugin-owned, see descriptor identity). */
    val storedId: String get() = name

    companion object {
        /** Resolves a stored identifier (case-insensitive) to a kind, or null when unknown. */
        fun fromStoredId(id: String?): Source? {
            val v = id?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
            return entries.firstOrNull { it.storedId == v }
        }
    }
}

data class ArtistRef(val id: String?, val name: String)

data class AlbumRef(val id: String?, val title: String?)

data class SongItem(
    val id: String,
    val title: String,
    val duration: Long = -1,
    val artists: List<ArtistRef> = emptyList(),
    val album: AlbumRef? = null,
    val thumbnailUrl: String? = null,
    val explicit: Boolean = false,
    val source: Source = Source.YOUTUBE,
    val artistText: String? = null,
    /** Library identity key (normalized title|artist|album) when loaded from DB. */
    val dbKey: String? = null,
    val trackNumber: Int = 0,
    val albumArtist: String? = null,
    val releaseYear: Int = 0,
    /** Date the (local) file was added, used by the local page's time sort. */
    val dateAdded: Long = 0
) {
/**
 * mediaId encoding used by the playback service.
 *
 * NOTE: the prefix table below is the legacy built-in fallback kept so
 * [SongItem] stays usable from pure helper/test code. The authoritative
 * prefix for a network source is owned by its plugin descriptor (see
 * `SongSourceDescriptor.mediaIdPrefix`); the host's playback path resolves
 * through the plugin registry and only falls back here for sources with
 * no descriptor (LOCAL and test fixtures).
 */
    fun mediaId(): String = when (source) {
        Source.YOUTUBE -> "YT:$id"
        Source.KUWO -> "KUWO:$id"
        Source.LOCAL -> "LOCAL:$id"
        Source.KUGOU -> "KG:$id"
        Source.QQ -> "QQ:$id"
        Source.NETEASE -> "NE:$id"
    }

    companion object {
        fun fromMediaId(mediaId: String): Pair<Source, String> = when {
            mediaId.startsWith("KUWO:") -> Source.KUWO to mediaId.substring(5)
            mediaId.startsWith("LOCAL:") -> Source.LOCAL to mediaId.substring(6)
            mediaId.startsWith("KG:") -> Source.KUGOU to mediaId.substring(3)
            mediaId.startsWith("QQ:") -> Source.QQ to mediaId.substring(3)
            mediaId.startsWith("NE:") -> Source.NETEASE to mediaId.substring(3)
            mediaId.startsWith("YT:") -> Source.YOUTUBE to mediaId.substring(3)
            else -> Source.YOUTUBE to mediaId
        }
    }
}

data class KuwoTagGroup(
    val id: String,
    val name: String,
    val tags: List<PlaylistInfo> = emptyList()
)

data class AlbumInfo(
    val id: String,
    val title: String,
    val artists: List<ArtistRef> = emptyList(),
    val year: Int? = null,
    val thumbnailUrl: String? = null,
    val description: String? = null,
    val songCount: Int = 0,
    val duration: Long = 0L
)

data class PlaylistInfo(
    val id: String,
    val title: String,
    val author: String? = null,
    val authorId: String? = null,
    val thumbnailUrl: String? = null,
    val songCount: Int = 0,
    val playCount: Long = 0L,
    val source: Source = Source.KUWO
)

data class ArtistInfo(
    val id: String,
    val name: String,
    val thumbnailUrl: String? = null,
    val bannerUrl: String? = null,
    val description: String? = null,
    val songCountText: String? = null,
    val songCount: Int? = null
)

data class BrowsePage(
    val header: AlbumInfo? = null,
    val songs: List<SongItem> = emptyList(),
    val playlists: List<PlaylistInfo> = emptyList(),
    val continuation: String? = null
)

data class PlaylistPage(
    val playlist: PlaylistInfo,
    val songs: List<SongItem> = emptyList(),
    val continuation: String? = null
)

data class ArtistPage(
    val artist: ArtistInfo,
    val songs: List<SongItem> = emptyList(),
    val albums: List<AlbumInfo> = emptyList(),
    val singles: List<AlbumInfo> = emptyList(),
    val continuation: String? = null
)

/** One artist-songs page, the cursor for the next one and the source's total song count (when known). */
data class ArtistSongsPage(
    val songs: List<SongItem> = emptyList(),
    val continuation: String? = null,
    val total: Int? = null
)

data class SearchResults(
    val songs: List<SongItem> = emptyList(),
    val albums: List<AlbumInfo> = emptyList(),
    val artists: List<ArtistInfo> = emptyList(),
    val playlists: List<PlaylistInfo> = emptyList(),
    val continuation: String? = null
)

data class StreamFormat(
    val itag: Int,
    val url: String,
    val mimeType: String,
    val codecs: String,
    val bitrate: Int,
    val contentLength: Long = -1,
    val loudnessDb: Double? = null
)

data class HomeFeed(
    val quickPicks: List<SongItem> = emptyList(),
    val recommendations: List<SongItem> = emptyList(),
    val charts: List<PlaylistInfo> = emptyList()
)
