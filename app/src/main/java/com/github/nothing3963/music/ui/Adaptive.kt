package com.github.nothing3963.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Window-size adaptation for portrait phones, landscape phones and tablets.
 *
 * The app is a single activity with every device free to rotate, so layouts key
 * off the current window size instead of a device class:
 * - compact: width < 600dp (phone portrait) — the original single-column layout.
 * - wide: width 600–839dp (small tablet portrait, large phone landscape).
 * - expanded: width >= 840dp (tablet landscape, foldable unfolded).
 *
 * "Wide" (medium+) gets a navigation rail, multi-column grids/lists and
 * capped, centered content columns; "compact" keeps the phone layout intact.
 */
data class WindowAdaptive(
    val widthDp: Float,
    val heightDp: Float,
) {
    val isLandscape: Boolean get() = widthDp > heightDp

    /** Phone portrait or narrow — original single-column phone layout. */
    val compact: Boolean get() = widthDp < 600f

    /** Width >= 600dp: two-column lists / wider grids / rail navigation. */
    val wide: Boolean get() = widthDp >= 600f

    /** Width >= 840dp: tablet landscape class layouts. */
    val expanded: Boolean get() = widthDp >= 840f

    /** Short landscape windows (phone rotation) — vertical space is scarce. */
    val lowHeight: Boolean get() = heightDp < 500f

    /**
     * Song-list columns: one stretched row on compact, two side-by-side rows
     * on wide windows. The queue opts out in portrait (drag reorder is
     * vertical and the step math maps 1:1 to rows there) and splits into two
     * columns only in landscape.
     */
    val songListColumns: Int get() = if (wide) 2 else 1

    /** Max width a text/settings/list column should occupy on wide windows. */
    val contentMaxWidth: Dp get() = when {
        expanded -> 840.dp
        wide -> 720.dp
        else -> Dp.Unspecified
    }

    /**
     * Cover-grid columns. The user's SMALL/MEDIUM/LARGE density setting picks
     * the base phone count; wide windows multiply it so cards keep a sane
     * size instead of stretching across a tablet.
     */
    fun gridColumns(base: Int): Int = when {
        expanded -> (base * 2).coerceAtLeast(base + 2)
        wide -> base + 1
        else -> base
    }

    /** Local playlists grid (manual list/grid toggle), fixed 2 on phones. */
    val playlistGridColumns: Int get() = when {
        expanded -> 5
        wide -> 3
        else -> 2
    }

    /** Player layout: side-by-side panes on wide windows. */
    val twoPanePlayer: Boolean get() = wide

    /** Main navigation: rail on wide windows, bottom bar on compact. */
    val useRail: Boolean get() = wide
}

/** Current window adaptation, provided by [AdaptiveLayoutRoot] in MainScreen. */
val LocalWindowAdaptive = staticCompositionLocalOf<WindowAdaptive> {
    WindowAdaptive(360f, 640f)
}

/**
 * Measures the window once and installs [LocalWindowAdaptive]; content then
 * adapts via `LocalWindowAdaptive.current`. Surrounds the whole app shell so
 * every screen (tabs, routes, dialogs hosted inside) sees the same size class.
 */
@Composable
internal fun AdaptiveLayoutRoot(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val adaptive = WindowAdaptive(
            widthDp = maxWidth.value,
            heightDp = maxHeight.value,
        )
        CompositionLocalProvider(LocalWindowAdaptive provides adaptive) {
            content()
        }
    }
}

/**
 * Centers [content] in a column no wider than [maxWidth] (full width when
 * unspecified, i.e. compact windows). Keeps long text lines and settings
 * rows readable on tablets instead of stretching edge to edge. The caller
 * supplies a scrollable/fill-sized child; this wrapper only caps its width.
 */
@Composable
internal fun CenteredMaxWidth(
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (maxWidth == Dp.Unspecified) {
        Box(modifier.fillMaxSize()) { content() }
    } else {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = maxWidth)
                    .fillMaxHeight(),
            ) { content() }
        }
    }
}

/**
 * Two-column song/grid list used on wide windows. With a single column it
 * renders a plain [LazyColumn] like the original phone layout; with 2+
 * columns every row of [chunkSize] items becomes one [Row] whose cells share
 * the width equally (the last partial row is padded with spacers). Keys keep
 * per-item state stable across reorders; the caller only supplies the cell.
 */
@Composable
internal fun <T> AdaptiveItemsColumn(
    items: List<T>,
    columns: Int,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    key: ((T) -> Any)? = null,
    /** Optional first lazy item (e.g. tab bar + toolbar in landscape, where
     *  the pinned header would eat scarce vertical space; it scrolls away
     *  with the list instead). Null keeps the list headerless. */
    header: (@Composable () -> Unit)? = null,
    itemContent: @Composable (T) -> Unit,
) {
    val cols = columns.coerceAtLeast(1)
    LazyColumn(modifier = modifier, contentPadding = contentPadding) {
        if (header != null) {
            item(key = "__adaptive_header__") {
                // The header stacks several rows (tab pill + toolbar);
                // a plain Box would overlap them, so arrange them
                // vertically.
                Column(Modifier.fillMaxWidth()) { header() }
            }
        }
        if (cols == 1) {
            items(items, key = key) { item -> itemContent(item) }
        } else {
            items(items.chunked(cols), key = { chunk -> chunk.firstOrNull()?.let { key?.invoke(it) } ?: chunk.hashCode() }) { chunk ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    chunk.forEach { item ->
                        Box(Modifier.weight(1f)) { itemContent(item) }
                    }
                    repeat(cols - chunk.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
