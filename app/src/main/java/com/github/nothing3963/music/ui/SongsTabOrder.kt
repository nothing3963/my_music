package com.github.nothing3963.music.ui

/** Stable identities for the tabs on the Songs screen. Display order is user-configurable. */
enum class SongsTab {
    LIBRARY,
    PLAYLISTS,
    LIKED,
    DOWNLOADS,
    ARTISTS,
    ALBUMS
}

val DEFAULT_SONGS_TAB_ORDER: List<SongsTab> = listOf(
    SongsTab.PLAYLISTS,
    SongsTab.LIBRARY,
    SongsTab.ARTISTS,
    SongsTab.ALBUMS,
    SongsTab.LIKED,
    SongsTab.DOWNLOADS
)

val DEFAULT_SONGS_TAB_ORDER_VALUE: String = formatSongsTabOrder(DEFAULT_SONGS_TAB_ORDER)

fun parseSongsTabOrder(raw: String?): List<SongsTab> {
    val parsed = raw.orEmpty()
        .split(',')
        .map { it.trim().uppercase() }
        .mapNotNull { runCatching { SongsTab.valueOf(it) }.getOrNull() }
        .distinct()
    return parsed + DEFAULT_SONGS_TAB_ORDER.filterNot { it in parsed }
}

fun formatSongsTabOrder(order: List<SongsTab>): String = order.joinToString(",") { it.name }

fun moveSongsTab(order: List<SongsTab>, tab: SongsTab, delta: Int): List<SongsTab> {
    val index = order.indexOf(tab)
    val target = index + delta
    if (index < 0 || target !in order.indices) return order
    val result = order.toMutableList()
    result.removeAt(index)
    result.add(target, tab)
    return result
}
