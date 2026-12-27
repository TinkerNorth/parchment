// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.compose.lazy

import android.graphics.Rect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import mobi.parchment.widget.adapterview.FoldHingeBounds
import mobi.parchment.widget.adapterview.SnapAlignment
import kotlin.math.roundToInt

private const val HASH_MULTIPLIER = 31

/**
 * Immutable partition of multi-lane grid geometry around a vertical separating fold hinge in
 * book posture.
 *
 * When [isSplit] is `true`, lanes `0 until leftLaneCount` are placed strictly inside
 * `[0, leftPaneWidthPx]` and lanes `leftLaneCount until (leftLaneCount + rightLaneCount)` are
 * placed strictly inside `[rightPaneStartPx, rightPaneStartPx + rightPaneWidthPx]`, ensuring no
 * single-pane item straddles the fold hinge.
 *
 * @param leftLaneCount number of lanes assigned to the left pane (or all lanes when [isSplit] is `false`)
 * @param rightLaneCount number of lanes assigned to the right pane (`0` when [isSplit] is `false`)
 * @param leftPaneWidthPx available width in pixels of the left pane
 * @param rightPaneStartPx horizontal start coordinate in pixels of the right pane
 * @param rightPaneWidthPx available width in pixels of the right pane (`0` when [isSplit] is `false`)
 * @param isSplit `true` when the grid breadth is actively partitioned across a vertical hinge
 */
@Immutable
public class ParchmentHingePaneSplit(
    public val leftLaneCount: Int,
    public val rightLaneCount: Int,
    public val leftPaneWidthPx: Int,
    public val rightPaneStartPx: Int,
    public val rightPaneWidthPx: Int,
    public val isSplit: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentHingePaneSplit) return false
        val countsMatch = leftLaneCount == other.leftLaneCount && rightLaneCount == other.rightLaneCount
        val widthsMatch =
            leftPaneWidthPx == other.leftPaneWidthPx &&
                rightPaneStartPx == other.rightPaneStartPx &&
                rightPaneWidthPx == other.rightPaneWidthPx
        return countsMatch && widthsMatch && isSplit == other.isSplit
    }

    override fun hashCode(): Int {
        var result = leftLaneCount
        result = HASH_MULTIPLIER * result + rightLaneCount
        result = HASH_MULTIPLIER * result + leftPaneWidthPx
        result = HASH_MULTIPLIER * result + rightPaneStartPx
        result = HASH_MULTIPLIER * result + rightPaneWidthPx
        result = HASH_MULTIPLIER * result + isSplit.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentHingePaneSplit(leftLaneCount=$leftLaneCount, rightLaneCount=$rightLaneCount, " +
            "leftPaneWidthPx=$leftPaneWidthPx, rightPaneStartPx=$rightPaneStartPx, " +
            "rightPaneWidthPx=$rightPaneWidthPx, isSplit=$isSplit)"
}

/**
 * Dependency-free description of a foldable device hinge or fold crease in host-local pixels,
 * supplied to Parchment native layouts through [LocalParchmentHingeBounds].
 *
 * Callers bridge their own `WindowLayoutInfo` or platform folding feature bounds into
 * [ParchmentHingeBounds] without requiring `:parchment-compose-native` to depend on Jetpack
 * WindowManager.
 *
 * @param leftPx left edge of the hinge rectangle in host-local pixels
 * @param topPx top edge of the hinge rectangle in host-local pixels
 * @param rightPx right edge of the hinge rectangle in host-local pixels
 * @param bottomPx bottom edge of the hinge rectangle in host-local pixels
 * @param isVerticalHinge `true` for a vertical hinge (book posture), `false` for a horizontal
 *   hinge (tabletop posture)
 * @param isSeparating `true` when the hinge physically or logically separates the viewport into
 *   two distinct panes
 */
@Immutable
public class ParchmentHingeBounds(
    public val leftPx: Int,
    public val topPx: Int,
    public val rightPx: Int,
    public val bottomPx: Int,
    public val isVerticalHinge: Boolean,
    public val isSeparating: Boolean,
) {
    /** Nonnegative pixel width of the hinge rectangle (`rightPx - leftPx`). */
    public val widthPx: Int
        get() = (rightPx - leftPx).coerceAtLeast(0)

    /** Nonnegative pixel height of the hinge rectangle (`bottomPx - topPx`). */
    public val heightPx: Int
        get() = (bottomPx - topPx).coerceAtLeast(0)

    /**
     * `true` when both [widthPx] and [heightPx] are zero, indicating no active hinge or crease.
     *
     * Note that a zero-thickness folding crease (such as a vertical crease with `widthPx == 0`
     * and `heightPx > 0`, or a horizontal crease with `widthPx > 0` and `heightPx == 0`) is NOT
     * empty.
     */
    public val isEmpty: Boolean
        get() =
            when {
                rightPx < leftPx || bottomPx < topPx -> true
                leftPx == 0 && topPx == 0 && rightPx == 0 && bottomPx == 0 -> true
                isVerticalHinge -> bottomPx <= topPx
                else -> rightPx <= leftPx
            }

    /**
     * Converts this Compose-native value into the core `:library` [FoldHingeBounds] geometry
     * representation.
     *
     * @return [FoldHingeBounds.NONE] when [isEmpty] is `true`, otherwise a matching
     *   [FoldHingeBounds] instance
     */
    public fun toFoldHingeBounds(): FoldHingeBounds =
        if (isEmpty) {
            FoldHingeBounds.NONE
        } else {
            FoldHingeBounds(Rect(leftPx, topPx, rightPx, bottomPx), isVerticalHinge, isSeparating)
        }

    /**
     * Computes how [totalLanes] grid lanes partition across the left and right panes of a
     * separating vertical hinge within [hostWidthPx].
     *
     * When the hinge is absent, horizontal, non-separating, or [totalLanes] is less than `2`,
     * returns a non-split [ParchmentHingePaneSplit] with [ParchmentHingePaneSplit.isSplit] equal
     * to `false`.
     *
     * @param hostWidthPx total available grid breadth in pixels
     * @param totalLanes total lane count resolved for the grid
     * @param spacingPx nonnegative inter-lane spacing in pixels applied within each pane
     * @return immutable [ParchmentHingePaneSplit] describing lane counts and pane pixel bounds
     */
    public fun computeBookPaneSplit(
        hostWidthPx: Int,
        totalLanes: Int,
        spacingPx: Int,
    ): ParchmentHingePaneSplit {
        val safeWidth = hostWidthPx.coerceAtLeast(0)
        val safeLanes = totalLanes.coerceAtLeast(0)
        val clampedLeft = leftPx.coerceIn(0, safeWidth)
        val clampedRight = rightPx.coerceIn(clampedLeft, safeWidth)
        val leftWidth = clampedLeft
        val rightWidth = safeWidth - clampedRight
        val canSplit =
            isVerticalHinge &&
                isSeparating &&
                !isEmpty &&
                safeLanes >= 2 &&
                leftWidth > 0 &&
                rightWidth > 0
        return if (!canSplit) {
            ParchmentHingePaneSplit(
                leftLaneCount = safeLanes,
                rightLaneCount = 0,
                leftPaneWidthPx = safeWidth,
                rightPaneStartPx = safeWidth,
                rightPaneWidthPx = 0,
                isSplit = false,
            )
        } else {
            val safeSpacing = spacingPx.coerceAtLeast(0).toDouble()
            val leftWeight = leftWidth.toDouble() + safeSpacing
            val rightWeight = rightWidth.toDouble() + safeSpacing
            val rawLeft = ((safeLanes.toDouble() * leftWeight) / (leftWeight + rightWeight)).roundToInt()
            val leftLanes = rawLeft.coerceIn(1, safeLanes - 1)
            ParchmentHingePaneSplit(
                leftLaneCount = leftLanes,
                rightLaneCount = safeLanes - leftLanes,
                leftPaneWidthPx = leftWidth,
                rightPaneStartPx = clampedRight,
                rightPaneWidthPx = rightWidth,
                isSplit = true,
            )
        }
    }

    /**
     * Resolves the recommended [SnapAlignment] for a viewport of size [hostWidthPx] by
     * [hostHeightPx] under this hinge posture, delegating to
     * [FoldHingeBounds.snapAlignmentForHinge].
     *
     * @param hostWidthPx host viewport width in pixels
     * @param hostHeightPx host viewport height in pixels
     * @return hinge-aware [SnapAlignment] (centered in the active pane when split, or default
     *   center alignment when flat)
     */
    public fun preferredSnapAlignment(
        hostWidthPx: Int,
        hostHeightPx: Int,
    ): SnapAlignment = FoldHingeBounds.snapAlignmentForHinge(toFoldHingeBounds(), hostWidthPx, hostHeightPx)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParchmentHingeBounds) return false
        val rectMatch =
            leftPx == other.leftPx &&
                topPx == other.topPx &&
                rightPx == other.rightPx &&
                bottomPx == other.bottomPx
        return rectMatch && isVerticalHinge == other.isVerticalHinge && isSeparating == other.isSeparating
    }

    override fun hashCode(): Int {
        var result = leftPx
        result = HASH_MULTIPLIER * result + topPx
        result = HASH_MULTIPLIER * result + rightPx
        result = HASH_MULTIPLIER * result + bottomPx
        result = HASH_MULTIPLIER * result + isVerticalHinge.hashCode()
        result = HASH_MULTIPLIER * result + isSeparating.hashCode()
        return result
    }

    override fun toString(): String =
        "ParchmentHingeBounds(leftPx=$leftPx, topPx=$topPx, rightPx=$rightPx, bottomPx=$bottomPx, " +
            "isVerticalHinge=$isVerticalHinge, isSeparating=$isSeparating)"

    public companion object {
        /** Sentinel representing a flat display with no active fold or hinge. */
        public val None: ParchmentHingeBounds =
            ParchmentHingeBounds(
                leftPx = 0,
                topPx = 0,
                rightPx = 0,
                bottomPx = 0,
                isVerticalHinge = false,
                isSeparating = false,
            )
    }
}

/**
 * CompositionLocal supplying foldable hinge or crease bounds in host-local pixels to
 * [LazyParchmentGrid] and [ParchmentParallaxStage].
 *
 * Defaults to [ParchmentHingeBounds.None], imposing zero layout overhead on flat displays.
 */
public val LocalParchmentHingeBounds: ProvidableCompositionLocal<ParchmentHingeBounds> =
    compositionLocalOf { ParchmentHingeBounds.None }
