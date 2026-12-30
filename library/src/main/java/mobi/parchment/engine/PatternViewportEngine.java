// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RestrictTo;
import java.util.List;
import java.util.Objects;

/**
 * Pure-JVM grid-pattern block/tile geometry, chapter/section indexing, pinned-header calculation,
 * and zero-allocation viewport windowing engine.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternViewportEngine {

    /** Sentinel returned by {@link #adjacentEdge(long, boolean)} when no adjacent edge exists. */
    public static final long NO_EDGE = Long.MIN_VALUE;

    private static final int[] EMPTY_STARTS = new int[0];

    /**
     * Interval index for hosts that supply their own tile measurements and cache viewport bounds.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public abstract static class Intervals extends PatternIntervalKernel {
        /**
         * Takes ownership of one measured tile array.
         *
         * @param breadth cross-axis pixels
         * @param spacing gap between tiles in pixels
         * @param ratio scroll-axis stretch ratio
         * @param tiles measured tiles in adapter order
         */
        protected Intervals(
                final int breadth,
                final int spacing,
                final float ratio,
                final MeasuredTile[] tiles) {
            super(breadth, spacing, ratio, tiles, true);
        }
    }

    /** Chapter lookup for hosts that provide their own group and section definitions. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public abstract static class Chapters extends PatternChapterKernel {
        /**
         * Indexes chapter restarts with a common template.
         *
         * @param template repeating grid definition
         * @param starts normalized chapter starts
         * @param itemCount adapter size
         */
        protected Chapters(final TemplateIndex template, final int[] starts, final int itemCount) {
            super(template, starts, itemCount);
        }

        /**
         * Indexes sections, omitting empty sections from the result.
         *
         * @param <S> host layout policy type
         * @param fallback default group template
         * @param counts item counts in adapter order
         * @param layouts layout for each section, or null entries for the fallback
         * @param policy host-specific template and band definitions
         */
        protected <S> Chapters(
                final TemplateIndex fallback,
                final int[] counts,
                final S[] layouts,
                final SectionPolicy<S> policy) {
            super(fallback, counts, layouts, policy);
        }
    }

    /** Immutable grid-unit placement and span of one tile inside a pattern group. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class TileSpec {
        private final int mTop;
        private final int mLeft;
        private final int mHeight;
        private final int mWidth;

        /**
         * Creates an immutable tile placement in grid units.
         *
         * @param top starting row index
         * @param left starting column index
         * @param height row span
         * @param width column span
         */
        public TileSpec(final int top, final int left, final int height, final int width) {
            mTop = top;
            mLeft = left;
            mHeight = height;
            mWidth = width;
        }

        /**
         * Returns the starting row index in grid units.
         *
         * @return starting row index
         */
        public int top() {
            return mTop;
        }

        /**
         * Returns the starting column index in grid units.
         *
         * @return starting column index
         */
        public int left() {
            return mLeft;
        }

        /**
         * Returns the row span in grid units.
         *
         * @return row span
         */
        public int height() {
            return mHeight;
        }

        /**
         * Returns the column span in grid units.
         *
         * @return column span
         */
        public int width() {
            return mWidth;
        }
    }

    /** Immutable repeating tile group specification for a single pattern block. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class GroupSpec {
        final PatternGroupKernel mKernel;

        private GroupSpec(final PatternGroupKernel kernel) {
            mKernel = kernel;
        }

        /**
         * Builds a validated pattern group specification from ordered tile placements.
         *
         * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
         * @param tiles non-empty list of tile placements containing at least one drawable tile
         * @return immutable {@link GroupSpec}
         */
        @NonNull
        public static GroupSpec of(final boolean vertical, @NonNull final List<TileSpec> tiles) {
            return of(vertical, tiles, null);
        }

        /**
         * Builds a group whose cached geometry fits the host's tile measurement limits.
         *
         * @param vertical whether the pattern scrolls vertically
         * @param tiles ordered tile placements with at least one drawable tile
         * @param limit immutable host limit, or null for the default Android measured size
         * @return immutable group specification
         */
        @NonNull
        public static GroupSpec of(
                final boolean vertical,
                @NonNull final List<TileSpec> tiles,
                @Nullable final TileExtentLimit limit) {
            Objects.requireNonNull(tiles, "tiles");
            final PatternGroupKernel kernel = new PatternGroupKernel(vertical, tiles, limit);
            if (kernel.itemCount() == 0) {
                throw new IllegalArgumentException("A pattern group must place at least one tile.");
            }
            return new GroupSpec(kernel);
        }

        /**
         * Returns the number of drawable tiles in this group.
         *
         * @return positive tile count
         */
        public int tileCount() {
            return mKernel.itemCount();
        }

        /**
         * Returns the width of this group in grid units.
         *
         * @return width in grid units
         */
        public int widthUnits() {
            return mKernel.widthUnits();
        }

        /**
         * Returns the height of this group in grid units.
         *
         * @return height in grid units
         */
        public int heightUnits() {
            return mKernel.heightUnits();
        }
    }

    /** Immutable repeating sequence of {@link GroupSpec} blocks along one scroll axis. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class Template {
        final PatternTemplateKernel mKernel;

        private Template(final PatternTemplateKernel kernel) {
            mKernel = kernel;
        }

        /**
         * Creates a repeating pattern template from one or more group specifications.
         *
         * @param vertical {@code true} for vertical scrolling, {@code false} for horizontal
         * @param groups non-empty list of group specifications
         * @return immutable {@link Template}
         */
        @NonNull
        public static Template of(final boolean vertical, @NonNull final List<GroupSpec> groups) {
            Objects.requireNonNull(groups, "groups");
            if (groups.isEmpty()) {
                throw new IllegalArgumentException("A pattern requires at least one tile group.");
            }
            final PatternGroupKernel[] kernels = new PatternGroupKernel[groups.size()];
            for (int i = 0; i < groups.size(); i++) {
                kernels[i] =
                        Objects.requireNonNull(groups.get(i), "group").mKernel.forAxis(vertical);
            }
            return new Template(new PatternTemplateKernel(vertical, kernels));
        }

        /**
         * Returns whether this template scrolls vertically.
         *
         * @return {@code true} for vertical scrolling, {@code false} for horizontal
         */
        public boolean isVertical() {
            return mKernel.mVertical;
        }

        /**
         * Returns the total tile capacity of one full repeat cycle across all groups.
         *
         * @return positive cycle capacity
         */
        public int capacity() {
            return mKernel.capacity();
        }

        /**
         * Returns the number of groups in this template.
         *
         * @return positive group count
         */
        public int groupCount() {
            return mKernel.groupCount();
        }
    }

    /** Immutable pure-JVM layout specification for one section inside a sectioned pattern. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class SectionSpec {
        private final int mLanes;
        @Nullable private final PatternGroupKernel[] mGroups;
        private final int mHeaderExtentPx;
        private final boolean mPinnedHeader;
        private final int mFooterExtentPx;
        private volatile PatternTemplateKernel mVerticalTemplate;
        private volatile PatternTemplateKernel mHorizontalTemplate;

        private SectionSpec(
                final int lanes,
                @Nullable final PatternGroupKernel[] groups,
                final int headerExtentPx,
                final boolean pinnedHeader,
                final int footerExtentPx) {
            mLanes = lanes;
            mGroups = groups;
            mHeaderExtentPx = headerExtentPx;
            mPinnedHeader = pinnedHeader;
            mFooterExtentPx = footerExtentPx;
        }

        /**
         * Creates an equal-lane grid section specification with optional header and footer bands.
         *
         * @param lanes positive lane count across breadth
         * @param headerExtentPx header band extent in pixels, or {@code 0} for no header
         * @param pinnedHeader {@code true} to pin the header while its section is visible
         * @param footerExtentPx footer band extent in pixels, or {@code 0} for no footer
         * @return immutable {@link SectionSpec}
         */
        @NonNull
        public static SectionSpec grid(
                final int lanes,
                final int headerExtentPx,
                final boolean pinnedHeader,
                final int footerExtentPx) {
            if (lanes < 1) {
                throw new IllegalArgumentException("A section grid needs a positive lane count");
            }
            if (headerExtentPx < 0 || footerExtentPx < 0) {
                throw new IllegalArgumentException("Header and footer extents must be nonnegative");
            }
            return new SectionSpec(
                    lanes,
                    null,
                    headerExtentPx,
                    headerExtentPx > 0 && pinnedHeader,
                    footerExtentPx);
        }

        /**
         * Creates a mosaic section specification repeating the supplied groups.
         *
         * @param groups non-empty list of group specifications
         * @param headerExtentPx header band extent in pixels, or {@code 0} for no header
         * @param pinnedHeader {@code true} to pin the header while its section is visible
         * @param footerExtentPx footer band extent in pixels, or {@code 0} for no footer
         * @return immutable {@link SectionSpec}
         */
        @NonNull
        public static SectionSpec mosaic(
                @NonNull final List<GroupSpec> groups,
                final int headerExtentPx,
                final boolean pinnedHeader,
                final int footerExtentPx) {
            Objects.requireNonNull(groups, "groups");
            if (groups.isEmpty()) {
                throw new IllegalArgumentException("A section mosaic needs at least one group");
            }
            if (headerExtentPx < 0 || footerExtentPx < 0) {
                throw new IllegalArgumentException("Header and footer extents must be nonnegative");
            }
            final PatternGroupKernel[] kernels = new PatternGroupKernel[groups.size()];
            for (int i = 0; i < groups.size(); i++) {
                kernels[i] = Objects.requireNonNull(groups.get(i), "group").mKernel;
            }
            return new SectionSpec(
                    0, kernels, headerExtentPx, headerExtentPx > 0 && pinnedHeader, footerExtentPx);
        }

        /**
         * Returns the header band extent in pixels, or {@code 0} when absent.
         *
         * @return header extent in pixels
         */
        public int headerExtentPx() {
            return mHeaderExtentPx;
        }

        /**
         * Returns whether this section pins its header.
         *
         * @return {@code true} when pinned
         */
        public boolean isPinnedHeader() {
            return mPinnedHeader;
        }

        /**
         * Returns the footer band extent in pixels, or {@code 0} when absent.
         *
         * @return footer extent in pixels
         */
        public int footerExtentPx() {
            return mFooterExtentPx;
        }

        PatternTemplateKernel template(final boolean vertical, final int count) {
            final PatternTemplateKernel previous =
                    vertical ? mVerticalTemplate : mHorizontalTemplate;
            final int occupied = Math.min(mLanes, count);
            if (previous != null && (mGroups != null || previous.firstGroupSize() >= occupied)) {
                return previous;
            }
            final PatternTemplateKernel resolved;
            if (mGroups == null) {
                resolved =
                        new PatternTemplateKernel(
                                vertical,
                                new PatternGroupKernel[] {
                                    PatternGroupKernel.equalLanes(vertical, mLanes, occupied)
                                });
            } else {
                final PatternGroupKernel[] oriented = new PatternGroupKernel[mGroups.length];
                for (int i = 0; i < mGroups.length; i++) {
                    oriented[i] = mGroups[i].forAxis(vertical);
                }
                resolved = new PatternTemplateKernel(vertical, oriented);
            }
            if (vertical) {
                mVerticalTemplate = resolved;
            } else {
                mHorizontalTemplate = resolved;
            }
            return resolved;
        }
    }

    private final PatternChapterKernel mChapters;
    private final PatternChapterKernel.Pixels mPixels;
    private final PatternVisibleBuffer mVisible = new PatternVisibleBuffer();
    private final boolean mVertical;
    private final int mBreadthPx;
    private final int mSpacingPx;
    private final float mRatio;
    private final long mTotalLength;
    private final int mLineCount;

    private PatternViewportEngine(
            final PatternChapterKernel chapters,
            final boolean vertical,
            final int breadthPx,
            final int spacingPx,
            final float ratio) {
        mChapters = chapters;
        mVertical = vertical;
        mBreadthPx = breadthPx;
        mSpacingPx = spacingPx;
        mRatio = ratio;
        mPixels = chapters.measureViewport(breadthPx, spacingPx, ratio);
        mTotalLength = Math.max(0L, mPixels.start(chapters.groupCount()) - spacingPx);
        final long rawLines = chapters.line(chapters.groupCount());
        mLineCount = rawLines >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) rawLines;
    }

    /**
     * Validates and copies chapter restart indices, omitting an implicit leading {@code 0}.
     *
     * @param starts strictly increasing nonnegative chapter start positions
     * @return normalized defensive copy of chapter starts
     */
    @NonNull
    public static int[] copyChapterStarts(@NonNull final int... starts) {
        return PatternChapterKernel.copyStarts(Objects.requireNonNull(starts, "starts"));
    }

    /**
     * Measures a chaptered grid-pattern viewport engine.
     *
     * @param template repeating pattern template
     * @param chapterStarts optional chapter restart positions, or {@code null}/empty
     * @param itemCount nonnegative adapter item count
     * @param breadthPx padded cross-axis viewport breadth in pixels
     * @param spacingPx inter-tile spacing in pixels
     * @param ratio scroll-axis-to-breadth tile aspect ratio
     * @return measured {@link PatternViewportEngine}
     */
    @NonNull
    public static PatternViewportEngine forChapters(
            @NonNull final Template template,
            @Nullable final int[] chapterStarts,
            final int itemCount,
            final int breadthPx,
            final int spacingPx,
            final float ratio) {
        Objects.requireNonNull(template, "template");
        if (itemCount < 0) {
            throw new IllegalArgumentException("Item count must be nonnegative.");
        }
        final int[] normalizedStarts =
                chapterStarts == null || chapterStarts.length == 0
                        ? EMPTY_STARTS
                        : PatternChapterKernel.copyStarts(chapterStarts);
        return new PatternViewportEngine(
                new PatternChapterKernel(template.mKernel, normalizedStarts, itemCount),
                template.isVertical(),
                breadthPx,
                spacingPx,
                ratio);
    }

    /**
     * Measures a sectioned grid-pattern viewport engine with per-section layouts.
     *
     * @param fallback fallback template used for sections with {@code null} specs
     * @param sectionCounts item count per section
     * @param sectionSpecs per-section layout specs matching {@code sectionCounts}
     * @param breadthPx padded cross-axis viewport breadth in pixels
     * @param spacingPx inter-tile spacing in pixels
     * @param ratio scroll-axis-to-breadth tile aspect ratio
     * @return measured {@link PatternViewportEngine}
     */
    @NonNull
    public static PatternViewportEngine forSections(
            @NonNull final Template fallback,
            @NonNull final int[] sectionCounts,
            @NonNull final SectionSpec[] sectionSpecs,
            final int breadthPx,
            final int spacingPx,
            final float ratio) {
        Objects.requireNonNull(fallback, "fallback");
        Objects.requireNonNull(sectionCounts, "sectionCounts");
        Objects.requireNonNull(sectionSpecs, "sectionSpecs");
        return new PatternViewportEngine(
                PatternTemplateKernel.sections(fallback.mKernel, sectionCounts, sectionSpecs),
                fallback.isVertical(),
                breadthPx,
                spacingPx,
                ratio);
    }

    /**
     * Returns whether this pattern scrolls vertically.
     *
     * @return {@code true} for vertical scrolling
     */
    public boolean isVertical() {
        return mVertical;
    }

    /**
     * Returns the measured cross-axis breadth in pixels.
     *
     * @return breadth in pixels
     */
    public int breadthPx() {
        return mBreadthPx;
    }

    /**
     * Returns the configured inter-tile spacing in pixels.
     *
     * @return spacing in pixels
     */
    public int spacingPx() {
        return mSpacingPx;
    }

    /**
     * Returns the configured scroll-axis aspect ratio multiplier.
     *
     * @return tile ratio
     */
    public float ratio() {
        return mRatio;
    }

    /**
     * Returns the total scroll-axis content extent in pixels excluding trailing spacing.
     *
     * @return nonnegative total content length in pixels
     */
    public long totalLength() {
        return mTotalLength;
    }

    /**
     * Returns the total number of grid lines along the scroll axis.
     *
     * @return nonnegative line count
     */
    public int lineCount() {
        return mLineCount;
    }

    /**
     * Returns the maximum cross-axis breadth in grid units.
     *
     * @return breadth in grid units
     */
    public int breadthUnits() {
        return mChapters.breadth();
    }

    /**
     * Returns the total indexed adapter item count.
     *
     * @return nonnegative item count
     */
    public int itemCount() {
        return mChapters.itemCount();
    }

    /**
     * Returns the total number of instantiated pattern groups.
     *
     * @return nonnegative group count
     */
    public int groupCount() {
        return mChapters.groupCount();
    }

    /**
     * Returns the group ordinal containing adapter {@code position}, or {@code -1} when empty.
     *
     * @param position adapter item position
     * @return group ordinal, or {@code -1}
     */
    public int groupForPosition(final int position) {
        return mChapters.groupForPosition(position);
    }

    /**
     * Returns the first adapter position placed in {@code group}.
     *
     * @param group group ordinal in {@code [0, groupCount()]}
     * @return first adapter position in {@code group}
     */
    public int firstPositionInGroup(final int group) {
        return mChapters.first(group);
    }

    /**
     * Returns the number of items placed in {@code group}.
     *
     * @param group group ordinal in {@code [0, groupCount())}
     * @return item count in {@code group}
     */
    public int itemCountInGroup(final int group) {
        return mChapters.count(group);
    }

    /**
     * Returns the starting grid line ordinal of {@code group}.
     *
     * @param group group ordinal in {@code [0, groupCount()]}
     * @return starting grid line ordinal
     */
    public long lineForGroup(final int group) {
        return mChapters.line(group);
    }

    /**
     * Returns the group ordinal covering content coordinate {@code pixel}.
     *
     * @param pixel scroll-axis content pixel
     * @return group ordinal, or {@code -1} when empty
     */
    public int groupForPixel(final long pixel) {
        return mPixels.groupForPixel(pixel);
    }

    /**
     * Returns the leading content pixel of {@code group}.
     *
     * @param group group ordinal in {@code [0, groupCount()]}
     * @return leading content pixel
     */
    public long groupStartPixel(final int group) {
        return mPixels.start(group);
    }

    /**
     * Computes the clamped scroll offset placing {@code position} at {@code edgeFromPadding}.
     *
     * @param position target adapter item position
     * @param edgeFromPadding desired offset from the viewport leading edge in pixels
     * @param viewportExtent scroll-axis viewport extent in pixels
     * @return clamped content scroll offset in pixels
     */
    public long scrollForTile(
            final int position, final int edgeFromPadding, final int viewportExtent) {
        return mPixels.scrollForTile(position, edgeFromPadding, viewportExtent);
    }

    /**
     * Returns the leading scroll-axis content coordinate of {@code position} in pixels.
     *
     * @param position adapter item position
     * @return leading pixel coordinate, or {@code 0} when empty
     */
    public long tileStart(final int position) {
        if (mChapters.itemCount() == 0) {
            return 0L;
        }
        final int bounded = Math.max(0, Math.min(position, mChapters.itemCount() - 1));
        final int group = mChapters.groupForPosition(bounded);
        return mPixels.start(group)
                + mPixels.geometry(group).tile(bounded - mChapters.first(group)).mStart;
    }

    /**
     * Returns the exclusive trailing scroll-axis content coordinate of {@code position} in pixels.
     *
     * @param position adapter item position
     * @return trailing pixel coordinate, or {@code 0} when empty
     */
    public long tileEnd(final int position) {
        if (mChapters.itemCount() == 0) {
            return 0L;
        }
        final int bounded = Math.max(0, Math.min(position, mChapters.itemCount() - 1));
        final int group = mChapters.groupForPosition(bounded);
        return mPixels.start(group)
                + mPixels.geometry(group).tile(bounded - mChapters.first(group)).mEnd;
    }

    /**
     * Returns the pixel width of {@code position}, or {@code 0} if out of bounds.
     *
     * @param position adapter item position
     * @return tile width in pixels
     */
    public int tileWidth(final int position) {
        final PatternIntervalKernel.MeasuredTile tile = tileOrNull(position);
        return tile == null ? 0 : tile.mWidth;
    }

    /**
     * Returns the pixel height of {@code position}, or {@code 0} if out of bounds.
     *
     * @param position adapter item position
     * @return tile height in pixels
     */
    public int tileHeight(final int position) {
        final PatternIntervalKernel.MeasuredTile tile = tileOrNull(position);
        return tile == null ? 0 : tile.mHeight;
    }

    /**
     * Returns the group-local cross-axis leading pixel of {@code position}, or {@code 0} if out of
     * bounds.
     *
     * @param position adapter item position
     * @return cross-axis pixel coordinate
     */
    public int tileCrossStart(final int position) {
        final PatternIntervalKernel.MeasuredTile tile = tileOrNull(position);
        return tile == null ? 0 : (mVertical ? tile.mLeft : tile.mTop);
    }

    /**
     * Finds the nearest tile edge in the given direction, or {@link #NO_EDGE}.
     *
     * @param edge reference scroll-axis content pixel
     * @param forward {@code true} to search forward, {@code false} to search backward
     * @return matching content pixel edge, or {@link #NO_EDGE}
     */
    public long adjacentEdge(final long edge, final boolean forward) {
        return PatternVisibleBuffer.findAdjacentEdge(mChapters, mPixels, edge, forward);
    }

    /**
     * Queries all tiles intersecting {@code [offset, offset + extent)} with zero steady-state heap
     * allocation.
     *
     * @param offset leading viewport scroll offset in content pixels
     * @param extent scroll-axis viewport extent in pixels
     * @return number of intersecting tiles
     */
    public int queryVisible(final long offset, final int extent) {
        return mVisible.query(mChapters, mPixels, mVertical, offset, extent);
    }

    /**
     * Returns the visible tile count populated by the most recent {@link #queryVisible(long, int)}.
     *
     * @return nonnegative visible tile count
     */
    public int visibleCount() {
        return mVisible.count();
    }

    /**
     * Returns the adapter position for visible slot {@code slot}.
     *
     * @param slot zero-based visible slot index
     * @return adapter item position
     */
    public int visiblePosition(final int slot) {
        return mVisible.position(slot);
    }

    /**
     * Returns the pixel width for visible slot {@code slot}.
     *
     * @param slot zero-based visible slot index
     * @return tile width in pixels
     */
    public int visibleWidth(final int slot) {
        return mVisible.width(slot);
    }

    /**
     * Returns the pixel height for visible slot {@code slot}.
     *
     * @param slot zero-based visible slot index
     * @return tile height in pixels
     */
    public int visibleHeight(final int slot) {
        return mVisible.height(slot);
    }

    /**
     * Returns the viewport-relative scroll-axis start edge for visible slot {@code slot}.
     *
     * @param slot zero-based visible slot index
     * @return scroll-axis pixel offset relative to {@code offset}
     */
    public int visibleMainEdge(final int slot) {
        return mVisible.mainEdge(slot);
    }

    /**
     * Returns the cross-axis start edge for visible slot {@code slot}.
     *
     * @param slot zero-based visible slot index
     * @return cross-axis pixel offset
     */
    public int visibleCrossEdge(final int slot) {
        return mVisible.crossEdge(slot);
    }

    /**
     * Returns the group-local left coordinate for visible slot {@code slot}.
     *
     * @param slot zero-based visible slot index
     * @return left coordinate in pixels
     */
    public int visibleLeft(final int slot) {
        return mVisible.left(slot);
    }

    /**
     * Returns the group-local top coordinate for visible slot {@code slot}.
     *
     * @param slot zero-based visible slot index
     * @return top coordinate in pixels
     */
    public int visibleTop(final int slot) {
        return mVisible.top(slot);
    }

    /**
     * Returns whether this sectioned pattern declares any chapter headings.
     *
     * @return {@code true} if at least one heading exists
     */
    public boolean hasChapterHeadings() {
        return mChapters.hasChapterHeadings();
    }

    /**
     * Finds the next or previous chapter heading position relative to {@code position}.
     *
     * @param position reference adapter position
     * @param forward {@code true} for next heading, {@code false} for previous
     * @return heading adapter position, or {@code -1} when none exists
     */
    public int adjacentHeading(final int position, final boolean forward) {
        return mChapters.adjacentHeading(position, forward);
    }

    /**
     * Returns whether {@code group} is a header or pinned header band.
     *
     * @param group group ordinal
     * @return {@code true} if header band
     */
    public boolean isHeaderGroup(final int group) {
        return mChapters.isHeader(group);
    }

    /**
     * Returns whether {@code group} is a pinned header band.
     *
     * @param group group ordinal
     * @return {@code true} if pinned header band
     */
    public boolean isPinnedHeaderGroup(final int group) {
        return mChapters.isPinnedHeader(group);
    }

    /**
     * Returns whether {@code group} is a footer band.
     *
     * @param group group ordinal
     * @return {@code true} if footer band
     */
    public boolean isFooterGroup(final int group) {
        return mChapters.isFooter(group);
    }

    /**
     * Returns whether any section uses a pinned header.
     *
     * @return {@code true} if pinned headers exist
     */
    public boolean hasPinnedHeaders() {
        return mChapters.hasPinnedHeaders();
    }

    /**
     * Returns the active pinned header owning content coordinate {@code leading}, or {@code null}.
     *
     * @param leading leading viewport pixel in content coordinates
     * @return pinned header descriptor, or {@code null}
     */
    @Nullable
    public PatternPinnedHeader pinnedHeaderAt(final long leading) {
        return mPixels.pinnedHeaderAt(leading);
    }

    /**
     * Returns the number of nonempty sections indexed in this snapshot.
     *
     * @return nonempty section count
     */
    public int sectionCount() {
        return mPixels.sectionCount();
    }

    /**
     * Returns the ordinal of the first nonempty section intersecting {@code [start, end)}, or
     * {@code -1}.
     *
     * @param start inclusive start pixel
     * @param end exclusive end pixel
     * @return first intersecting section ordinal, or {@code -1}
     */
    public int firstSectionIntersecting(final long start, final long end) {
        return mPixels.firstSectionIntersecting(start, end);
    }

    /**
     * Returns the content range descriptor for nonempty section {@code ordinal}.
     *
     * @param ordinal section ordinal in {@code [0, sectionCount())}
     * @return immutable {@link PatternSectionRange}
     */
    @NonNull
    public PatternSectionRange section(final int ordinal) {
        return mPixels.section(ordinal);
    }

    @Nullable
    private PatternIntervalKernel.MeasuredTile tileOrNull(final int position) {
        if (position < 0 || position >= mChapters.itemCount()) {
            return null;
        }
        final int group = mChapters.groupForPosition(position);
        return mPixels.geometry(group).tile(position - mChapters.first(group));
    }
}
