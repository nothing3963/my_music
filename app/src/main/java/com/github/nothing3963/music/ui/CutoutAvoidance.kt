package com.github.nothing3963.music.ui

import android.os.Build
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Manual whole-UI edge inset in physical px (Settings.EdgeInsetPx).
 *
 * The user tunes one number per device instead of the app trying to
 * guess cutout geometry per element: the app root adds this padding
 * on all four sides, so every page/bar/player shifts together.
 * 0 = no inset (default; small punch-holes need none — tested
 * 2026-12-25). The per-element rectangle helpers below are kept for a
 * future waterdrop device where a top hole exceeds the status strip.
 */

/** Cutout (punch-hole / waterdrop) geometry avoidance.
 *
 * The old scheme shrank the whole window with
 * `WindowInsets.safeDrawing` on every side, on every shell, in both
 * orientations — including sides and bars the cutout never touches.
 * In landscape the cutout sits in the middle of a short edge, so a
 * top bar or a bottom mini-bar (whose vertical span never reaches it)
 * was still pushed sideways, and full-bleed backgrounds (detail-page
 * heroes, the player art pane) were inset as if they were text.
 *
 * Layered scheme (revised after on-device test, 2026-12-25):
 * - Backgrounds and scrolling content draw edge-to-edge; the pages'
 *   own horizontal padding keeps text clear in practice.
 * - Landscape side-edge punch-holes get NO avoidance anywhere
 *   (detail top bar, mini player, navigation rail, player panes,
 *   search pill): the test device is a small-hole phone and the
 *   hole under art/beside controls looks fine — the earlier
 *   per-element rectangle push was over-avoidance.
 * - Portrait top cutouts are covered by the status-bar-height top
 *   strip the hosts already add (status height ≥ hole height on
 *   the tested device); bottom bars keep only the gesture-bar inset.
 * - System bars (status/navigation) are honoured by the bars that
 *   live under them; no whole-window safeDrawing shrink remains
 *   except the navigation rail's Top+Bottom.
 *
 * [paddingToAvoidCutouts] / [rememberDisplayCutoutRects] are kept
 * for a future waterdrop device where a top hole exceeds the status
 * strip — wire them back per element then; currently unused.
 */

/** Cutout rectangles in dp, window coordinates. Empty pre-API-28 / no cutout. */
@Composable
fun rememberDisplayCutoutRects(): List<Rect> {
    val view = LocalView.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    return remember(view, config.orientation, config.screenWidthDp, config.screenHeightDp, config.screenHeightDp, density) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            emptyList()
        } else {
            val cutout = view.rootWindowInsets?.displayCutout
            cutout?.boundingRects?.map { r ->
                with(density) {
                    Rect(r.left.toDp().value, r.top.toDp().value, r.right.toDp().value, r.bottom.toDp().value)
                }
            } ?: emptyList()
        }
    }
}

/** Minimal per-side padding that pushes [target] clear of every overlapping cutout. */
data class CutoutPadding(val start: Dp = 0.dp, val top: Dp = 0.dp, val end: Dp = 0.dp, val bottom: Dp = 0.dp)

/**
 * Computes how far each edge of [target] (dp, window coordinates) must
 * move inward so [target] no longer intersects any cutout rectangle
 * (expanded by [marginDp]). A side only gets padding when a cutout
 * overlaps that edge's span — e.g. a bottom bar in landscape gets no
 * side padding from a mid-edge punch-hole, because their vertical
 * spans don't intersect.
 */
fun paddingToAvoidCutouts(target: Rect, cutouts: List<Rect>, marginDp: Float = 4f): CutoutPadding {
    var start = 0f
    var top = 0f
    var end = 0f
    var bottom = 0f
    for (c in cutouts) {
        // Inflated-overlap test: skip cutouts that don't reach the target at all.
        if (c.right <= target.left - marginDp || c.left >= target.right + marginDp ||
            c.bottom <= target.top - marginDp || c.top >= target.bottom + marginDp
        ) continue
        if (c.left <= target.left && c.right > target.left) {
            start = maxOf(start, c.right - target.left + marginDp)
        }
        if (c.right >= target.right && c.left < target.right) {
            end = maxOf(end, target.right - c.left + marginDp)
        }
        if (c.top <= target.top && c.bottom > target.top) {
            top = maxOf(top, c.bottom - target.top + marginDp)
        }
        if (c.bottom >= target.bottom && c.top < target.bottom) {
            bottom = maxOf(bottom, target.bottom - c.top + marginDp)
        }
    }
    return CutoutPadding(start.dp, top.dp, end.dp, bottom.dp)
}

/** Status-bar top inset in dp (floor for top bars; the cutout may extend below it in portrait). */
@Composable
fun statusBarTopDp(): Dp {
    val density = LocalDensity.current
    return with(density) { WindowInsets.statusBars.getTop(density).toDp() }
}

/** Navigation-bar bottom inset in dp (gesture bar height in edge-to-edge). */
@Composable
fun navigationBarBottomDp(): Dp {
    val density = LocalDensity.current
    return with(density) { WindowInsets.navigationBars.getBottom(density).toDp() }
}
