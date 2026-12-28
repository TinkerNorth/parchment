// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.playground;

import android.os.Bundle;
import androidx.annotation.Nullable;

public final class PlaygroundOptions {

    private static final String VIEW_KIND = "viewKind";
    private static final String ORIENTATION = "orientation";
    private static final String CELL_SPACING = "cellSpacing";
    private static final String SNAP_TO_POSITION = "snapToPosition";
    private static final String SNAP_POSITION = "snapPosition";
    private static final String SCROLL_WITHIN_CONTENT = "scrollWithinContent";
    private static final String REVERSE_LAYOUT = "reverseLayout";
    private static final String STACK_FROM_END = "stackFromEnd";
    private static final String USE_LOGICAL_DIRECTION = "useLogicalDirection";
    private static final String IS_CIRCULAR_SCROLL = "isCircularScroll";
    private static final String IS_VIEW_PAGER = "isViewPager";
    private static final String VIEW_PAGER_INTERVAL = "viewPagerInterval";
    private static final String SELECT_ON_SNAP = "selectOnSnap";
    private static final String SELECT_WHILE_SCROLLING = "selectWhileScrolling";
    private static final String HAS_DIVIDER = "hasDivider";
    private static final String VIEWS_PER_CELL = "viewsPerCell";
    private static final String ADAPTIVE_LANES = "adaptiveLanes";
    private static final String GRAVITY = "gravity";
    private static final String RATIO = "ratio";
    private static final String PATTERN = "pattern";

    private final ViewKind mViewKind;
    private final OrientationOption mOrientation;
    private final CellSpacingOption mCellSpacing;
    private final boolean mSnapToPosition;
    private final SnapPositionOption mSnapPosition;
    private final boolean mScrollWithinContent;
    private final boolean mReverseLayout;
    private final boolean mStackFromEnd;
    private final boolean mUseLogicalDirection;
    private final boolean mIsCircularScroll;
    private final boolean mIsViewPager;
    private final ViewPagerIntervalOption mViewPagerInterval;
    private final boolean mSelectOnSnap;
    private final boolean mSelectWhileScrolling;
    private final boolean mHasDivider;
    private final ViewsPerCellOption mViewsPerCell;
    private final boolean mAdaptiveLanes;
    private final GravityOption mGravity;
    private final RatioOption mRatio;
    private final PatternOption mPattern;

    private PlaygroundOptions(final Builder builder) {
        mViewKind = builder.mViewKind;
        mOrientation = builder.mOrientation;
        mCellSpacing = builder.mCellSpacing;
        mSnapToPosition = builder.mSnapToPosition;
        mSnapPosition = builder.mSnapPosition;
        mScrollWithinContent = builder.mScrollWithinContent;
        mReverseLayout = builder.mReverseLayout;
        mStackFromEnd = builder.mStackFromEnd;
        mUseLogicalDirection = builder.mUseLogicalDirection;
        mIsCircularScroll = builder.mIsCircularScroll;
        mIsViewPager = builder.mIsViewPager;
        mViewPagerInterval = builder.mViewPagerInterval;
        mSelectOnSnap = builder.mSelectOnSnap;
        mSelectWhileScrolling = builder.mSelectWhileScrolling;
        mHasDivider = builder.mHasDivider;
        mViewsPerCell = builder.mViewsPerCell;
        mAdaptiveLanes = builder.mAdaptiveLanes;
        mGravity = builder.mGravity;
        mRatio = builder.mRatio;
        mPattern = builder.mPattern;
    }

    public ViewKind getViewKind() {
        return mViewKind;
    }

    public OrientationOption getOrientation() {
        return mOrientation;
    }

    public CellSpacingOption getCellSpacing() {
        return mCellSpacing;
    }

    public boolean isSnapToPosition() {
        return mSnapToPosition;
    }

    public SnapPositionOption getSnapPosition() {
        return mSnapPosition;
    }

    public boolean scrollWithinContent() {
        return mScrollWithinContent;
    }

    public boolean reverseLayout() {
        return mReverseLayout;
    }

    public boolean stackFromEnd() {
        return mStackFromEnd;
    }

    public boolean useLogicalDirection() {
        return mUseLogicalDirection && mOrientation == OrientationOption.horizontal;
    }

    public boolean isCircularScroll() {
        return mIsCircularScroll;
    }

    public boolean isViewPager() {
        return mIsViewPager;
    }

    public ViewPagerIntervalOption getViewPagerInterval() {
        return mViewPagerInterval;
    }

    public boolean selectOnSnap() {
        return mSelectOnSnap;
    }

    public boolean selectWhileScrolling() {
        return mSelectWhileScrolling;
    }

    public boolean hasDivider() {
        return mHasDivider;
    }

    public ViewsPerCellOption getViewsPerCell() {
        return mViewsPerCell;
    }

    public boolean hasAdaptiveLanes() {
        return mAdaptiveLanes;
    }

    public GravityOption getGravity() {
        return mGravity;
    }

    public RatioOption getRatio() {
        return mRatio;
    }

    public PatternOption getPattern() {
        return mPattern;
    }

    public Bundle toBundle() {
        final Bundle bundle = new Bundle();
        bundle.putString(VIEW_KIND, mViewKind.name());
        bundle.putString(ORIENTATION, mOrientation.name());
        bundle.putString(CELL_SPACING, mCellSpacing.name());
        bundle.putBoolean(SNAP_TO_POSITION, mSnapToPosition);
        bundle.putString(SNAP_POSITION, mSnapPosition.name());
        bundle.putBoolean(SCROLL_WITHIN_CONTENT, mScrollWithinContent);
        bundle.putBoolean(REVERSE_LAYOUT, mReverseLayout);
        bundle.putBoolean(STACK_FROM_END, mStackFromEnd);
        bundle.putBoolean(USE_LOGICAL_DIRECTION, mUseLogicalDirection);
        bundle.putBoolean(IS_CIRCULAR_SCROLL, mIsCircularScroll);
        bundle.putBoolean(IS_VIEW_PAGER, mIsViewPager);
        bundle.putString(VIEW_PAGER_INTERVAL, mViewPagerInterval.name());
        bundle.putBoolean(SELECT_ON_SNAP, mSelectOnSnap);
        bundle.putBoolean(SELECT_WHILE_SCROLLING, mSelectWhileScrolling);
        bundle.putBoolean(HAS_DIVIDER, mHasDivider);
        bundle.putString(VIEWS_PER_CELL, mViewsPerCell.name());
        bundle.putBoolean(ADAPTIVE_LANES, mAdaptiveLanes);
        bundle.putString(GRAVITY, mGravity.name());
        bundle.putString(RATIO, mRatio.name());
        bundle.putString(PATTERN, mPattern.name());
        return bundle;
    }

    public static PlaygroundOptions fromBundle(@Nullable final Bundle bundle) {
        if (bundle == null) {
            return new Builder().build();
        }
        return new Builder()
                .viewKind(read(bundle, VIEW_KIND, ViewKind.class, ViewKind.listView))
                .orientation(
                        read(
                                bundle,
                                ORIENTATION,
                                OrientationOption.class,
                                OrientationOption.horizontal))
                .cellSpacing(
                        read(
                                bundle,
                                CELL_SPACING,
                                CellSpacingOption.class,
                                CellSpacingOption.large))
                .snapToPosition(bundle.getBoolean(SNAP_TO_POSITION))
                .snapPosition(
                        read(
                                bundle,
                                SNAP_POSITION,
                                SnapPositionOption.class,
                                SnapPositionOption.onScreen))
                .scrollWithinContent(bundle.getBoolean(SCROLL_WITHIN_CONTENT))
                .reverseLayout(bundle.getBoolean(REVERSE_LAYOUT))
                .stackFromEnd(bundle.getBoolean(STACK_FROM_END))
                .useLogicalDirection(bundle.getBoolean(USE_LOGICAL_DIRECTION))
                .isCircularScroll(bundle.getBoolean(IS_CIRCULAR_SCROLL))
                .isViewPager(bundle.getBoolean(IS_VIEW_PAGER))
                .viewPagerInterval(
                        read(
                                bundle,
                                VIEW_PAGER_INTERVAL,
                                ViewPagerIntervalOption.class,
                                ViewPagerIntervalOption.viewport))
                .selectOnSnap(bundle.getBoolean(SELECT_ON_SNAP))
                .selectWhileScrolling(bundle.getBoolean(SELECT_WHILE_SCROLLING))
                .hasDivider(bundle.getBoolean(HAS_DIVIDER))
                .viewsPerCell(
                        read(
                                bundle,
                                VIEWS_PER_CELL,
                                ViewsPerCellOption.class,
                                ViewsPerCellOption.two))
                .adaptiveLanes(bundle.getBoolean(ADAPTIVE_LANES))
                .gravity(read(bundle, GRAVITY, GravityOption.class, GravityOption.top))
                .ratio(read(bundle, RATIO, RatioOption.class, RatioOption.golden))
                .pattern(read(bundle, PATTERN, PatternOption.class, PatternOption.magazine))
                .build();
    }

    private static <OPTION extends Enum<OPTION>> OPTION read(
            final Bundle bundle,
            final String key,
            final Class<OPTION> type,
            final OPTION fallback) {
        final String name = bundle.getString(key);
        if (name == null) {
            return fallback;
        }
        try {
            return Enum.valueOf(type, name);
        } catch (final IllegalArgumentException ignored) {
            return fallback;
        }
    }

    public static final class Builder {

        private ViewKind mViewKind = ViewKind.listView;
        private OrientationOption mOrientation = OrientationOption.horizontal;
        private CellSpacingOption mCellSpacing = CellSpacingOption.large;
        private boolean mSnapToPosition;
        private SnapPositionOption mSnapPosition = SnapPositionOption.onScreen;
        private boolean mScrollWithinContent;
        private boolean mReverseLayout;
        private boolean mStackFromEnd;
        private boolean mUseLogicalDirection;
        private boolean mIsCircularScroll;
        private boolean mIsViewPager;
        private ViewPagerIntervalOption mViewPagerInterval = ViewPagerIntervalOption.viewport;
        private boolean mSelectOnSnap;
        private boolean mSelectWhileScrolling;
        private boolean mHasDivider;
        private ViewsPerCellOption mViewsPerCell = ViewsPerCellOption.two;
        private boolean mAdaptiveLanes;
        private GravityOption mGravity = GravityOption.top;
        private RatioOption mRatio = RatioOption.golden;
        private PatternOption mPattern = PatternOption.magazine;

        public Builder viewKind(final ViewKind viewKind) {
            mViewKind = viewKind;
            return this;
        }

        public Builder adaptiveLanes(final boolean adaptiveLanes) {
            mAdaptiveLanes = adaptiveLanes;
            return this;
        }

        public Builder orientation(final OrientationOption orientation) {
            mOrientation = orientation;
            return this;
        }

        public Builder cellSpacing(final CellSpacingOption cellSpacing) {
            mCellSpacing = cellSpacing;
            return this;
        }

        public Builder snapToPosition(final boolean snapToPosition) {
            mSnapToPosition = snapToPosition;
            return this;
        }

        public Builder snapPosition(final SnapPositionOption snapPosition) {
            mSnapPosition = snapPosition;
            return this;
        }

        public Builder scrollWithinContent(final boolean scrollWithinContent) {
            mScrollWithinContent = scrollWithinContent;
            return this;
        }

        public Builder reverseLayout(final boolean reverseLayout) {
            mReverseLayout = reverseLayout;
            return this;
        }

        public Builder stackFromEnd(final boolean stackFromEnd) {
            mStackFromEnd = stackFromEnd;
            return this;
        }

        public Builder useLogicalDirection(final boolean useLogicalDirection) {
            mUseLogicalDirection = useLogicalDirection;
            return this;
        }

        public Builder isCircularScroll(final boolean isCircularScroll) {
            mIsCircularScroll = isCircularScroll;
            return this;
        }

        public Builder isViewPager(final boolean isViewPager) {
            mIsViewPager = isViewPager;
            return this;
        }

        public Builder viewPagerInterval(final ViewPagerIntervalOption viewPagerInterval) {
            mViewPagerInterval = viewPagerInterval;
            return this;
        }

        public Builder selectOnSnap(final boolean selectOnSnap) {
            mSelectOnSnap = selectOnSnap;
            return this;
        }

        public Builder selectWhileScrolling(final boolean selectWhileScrolling) {
            mSelectWhileScrolling = selectWhileScrolling;
            return this;
        }

        public Builder hasDivider(final boolean hasDivider) {
            mHasDivider = hasDivider;
            return this;
        }

        public Builder viewsPerCell(final ViewsPerCellOption viewsPerCell) {
            mViewsPerCell = viewsPerCell;
            return this;
        }

        public Builder gravity(final GravityOption gravity) {
            mGravity = gravity;
            return this;
        }

        public Builder ratio(final RatioOption ratio) {
            mRatio = ratio;
            return this;
        }

        public Builder pattern(final PatternOption pattern) {
            mPattern = pattern;
            return this;
        }

        public PlaygroundOptions build() {
            return new PlaygroundOptions(this);
        }
    }
}
