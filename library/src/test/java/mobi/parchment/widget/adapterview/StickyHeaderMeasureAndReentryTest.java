// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.HEADER_EXTENT;
import static mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.assertValidDrawingOrderBijection;
import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.Cards;
import mobi.parchment.widget.adapterview.StickyHeaderFastPathTestSupport.CountingHeaderView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class StickyHeaderMeasureAndReentryTest {
    private final StickyHeaderFastPathTestSupport mHost = new StickyHeaderFastPathTestSupport();

    @Test
    public void pinnedHeadingSlowPathRunsMeasureAndLayoutWhenRequestedOrHostResized() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        mHost.scroll(100);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();

        // Explicit requestLayout() on the pinned heading forces placeTileFast onto the layout slow
        // path once, then returns to the offset fast path on the following frame.
        header.resetCounters();
        header.requestLayout();
        mHost.scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
        mHost.scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();

        // requestLayout() right before takePinned reclaim forces measureView + layoutTile.
        header.resetCounters();
        header.requestLayout();
        mHost.scroll(-68); // S = 40, group 0 re-enters mCells
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isFalse();
        assertThat(mHost.at(0)).isSameAs(header);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();

        // Resizing host breadth while pinned re-measures and lays out the pinned heading
        // immediately so reclaim back into its home group stays on the offset fast path.
        mHost.scroll(60); // S = 100, back into mPinned
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();
        final int widerWidth = mHost.mWidth + 40;
        final int expectedBreadth =
                widerWidth - mHost.mView.getPaddingLeft() - mHost.mView.getPaddingRight();
        header.resetCounters();
        mHost.layout(widerWidth, mHost.mHeight);
        assertThat(header.getMeasuredWidth()).isEqualTo(expectedBreadth);
        assertThat(header.getWidth()).isEqualTo(expectedBreadth);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
        header.resetCounters();
        mHost.scroll(-60); // S = 40, reclaim into home group keeps already-resized measurement
        assertThat(header.getMeasuredWidth()).isEqualTo(expectedBreadth);
        assertThat(header.getWidth()).isEqualTo(expectedBreadth);
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();
    }

    @Test
    public void adapterViewManagerDefaultDimensionsSpecsCachingAndExactDimensionsWorkCorrectly() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout parent = new FrameLayout(activity);
        final int exact120 = View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY);
        final int exact48 = View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY);
        final int atMost120 = View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.AT_MOST);
        final int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);

        // Standard manager: null LayoutParams gets MATCH_PARENT for EXACTLY/AT_MOST,
        // WRAP_CONTENT for UNSPECIFIED.
        final AdapterViewManager standard = new AdapterViewManager();
        final SingleViewAdapter single = new SingleViewAdapter();
        standard.setAdapter(single);

        final SpecRecordingView nullExact = new SpecRecordingView(activity, 50, 20);
        single.mView = nullExact;
        standard.getView(parent, 0, exact120, exact48);
        nullExact.layout(0, 0, nullExact.getMeasuredWidth(), nullExact.getMeasuredHeight());
        assertThat(nullExact.getLayoutParams().width)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(nullExact.getLayoutParams().height)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(nullExact.mLastWidthSpec).isEqualTo(exact120);
        assertThat(nullExact.mLastHeightSpec).isEqualTo(exact48);
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isTrue();
        assertThat(standard.isMeasuredFor(nullExact, atMost120, exact48)).isFalse();

        // Calling measureView again with identical specs hits cache (0 extra measure calls).
        final int callsAfterBind = nullExact.mMeasureCalls;
        standard.measureView(nullExact, exact120, exact48);
        assertThat(nullExact.mMeasureCalls).isEqualTo(callsAfterBind);

        // External view.measure(...) drift invalidates isMeasuredFor and forces re-measure.
        nullExact.measure(
                View.MeasureSpec.makeMeasureSpec(33, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(19, View.MeasureSpec.EXACTLY));
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isFalse();
        standard.measureView(nullExact, exact120, exact48);
        assertThat(nullExact.getMeasuredWidth()).isEqualTo(120);
        assertThat(nullExact.getMeasuredHeight()).isEqualTo(48);
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isTrue();

        // requestLayout() and null LayoutParams both return false from isMeasuredFor.
        nullExact.requestLayout();
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isFalse();
        standard.measureView(nullExact, exact120, exact48);
        nullExact.layout(0, 0, nullExact.getMeasuredWidth(), nullExact.getMeasuredHeight());
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isTrue();
        nullExact.mForceNullLayoutParams = true;
        assertThat(standard.isMeasuredFor(nullExact, exact120, exact48)).isFalse();
        nullExact.mForceNullLayoutParams = false;

        // AT_MOST + UNSPECIFIED with null LayoutParams.
        final SpecRecordingView nullAtMostUnspec = new SpecRecordingView(activity, 50, 20);
        single.mView = nullAtMostUnspec;
        standard.setAdapter(single);
        standard.getView(parent, 0, atMost120, unspecified);
        assertThat(nullAtMostUnspec.getLayoutParams().width)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(nullAtMostUnspec.getLayoutParams().height)
                .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT);
        assertThat(nullAtMostUnspec.mLastWidthSpec).isEqualTo(atMost120);
        assertThat(nullAtMostUnspec.mLastHeightSpec).isEqualTo(unspecified);

        // Explicit MATCH_PARENT, WRAP_CONTENT, and fixed pixel LayoutParams under standard mode.
        final SpecRecordingView explicitWrap = new SpecRecordingView(activity, 50, 20);
        explicitWrap.setLayoutParams(
                new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        single.mView = explicitWrap;
        standard.setAdapter(single);
        standard.getView(parent, 0, exact120, exact48);
        assertThat(explicitWrap.mLastWidthSpec).isEqualTo(atMost120);
        assertThat(explicitWrap.mLastHeightSpec).isEqualTo(exact48);
        assertThat(explicitWrap.getMeasuredWidth()).isEqualTo(50);
        assertThat(explicitWrap.getMeasuredHeight()).isEqualTo(48);

        final SpecRecordingView explicitFixed = new SpecRecordingView(activity, 50, 20);
        explicitFixed.setLayoutParams(new ViewGroup.LayoutParams(60, 30));
        single.mView = explicitFixed;
        standard.setAdapter(single);
        standard.getView(parent, 0, exact120, exact48);
        assertThat(explicitFixed.getMeasuredWidth()).isEqualTo(60);
        assertThat(explicitFixed.getMeasuredHeight()).isEqualTo(30);

        // withExactItemDimensions() passes host specs straight through regardless of LayoutParams.
        final AdapterViewManager exactManager = AdapterViewManager.withExactItemDimensions();
        final SpecRecordingView exactOverride = new SpecRecordingView(activity, 50, 20);
        exactOverride.setLayoutParams(new ViewGroup.LayoutParams(60, 30));
        single.mView = exactOverride;
        exactManager.setAdapter(single);
        exactManager.getView(parent, 0, exact120, exact48);
        exactOverride.layout(
                0, 0, exactOverride.getMeasuredWidth(), exactOverride.getMeasuredHeight());
        assertThat(exactOverride.mLastWidthSpec).isEqualTo(exact120);
        assertThat(exactOverride.mLastHeightSpec).isEqualTo(exact48);
        assertThat(exactOverride.getMeasuredWidth()).isEqualTo(120);
        assertThat(exactOverride.getMeasuredHeight()).isEqualTo(48);
        assertThat(exactManager.isMeasuredFor(exactOverride, exact120, exact48)).isTrue();
    }

    @Test
    public void listViewTwoPassAtMostToExactlyKeepsRecycledAndFreshRowWidthsConsistent() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final ListView<BaseAdapter> list = new ListView<>(activity);
        final BaseAdapter adapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 20;
                    }

                    @Override
                    public Object getItem(final int position) {
                        return position;
                    }

                    @Override
                    public long getItemId(final int position) {
                        return position;
                    }

                    @Override
                    public View getView(
                            final int position, final View convertView, final ViewGroup parent) {
                        if (convertView != null) {
                            return convertView;
                        }
                        // Leave LayoutParams null so AdapterViewManager.defaultLayoutDimension
                        // assigns them during Pass 1 (AT_MOST) and Pass 2 (EXACTLY).
                        return new SpecRecordingView(parent.getContext(), 80, 50);
                    }
                };
        list.setAdapter(adapter);
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        root.addView(
                list,
                new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Pass 1: AT_MOST width (e.g., parent measuring WRAP_CONTENT width before final EXACTLY).
        list.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        // Pass 2: EXACTLY width 200 -> layout and scroll so recycled Pass-1 and fresh Pass-2
        // views coexist in the viewport.
        ParchmentViewTestFixtures.layoutExactly(list, 200, 200);
        final AbstractAdapterView<?, ?> host = list;
        host.scrollForInput(-150);

        assertThat(list.getChildCount()).isGreaterThanOrEqualTo(3);
        for (int index = 0; index < list.getChildCount(); index++) {
            final View child = list.getChildAt(index);
            assertThat(child.getLayoutParams().width)
                    .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
            assertThat(child.getMeasuredWidth()).isEqualTo(200);
            assertThat(child.getWidth()).isEqualTo(200);
        }
    }

    @Test
    public void externalHeaderMeasureDriftForcesRemeasureAndLayoutOnNextPlaceTileFast() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        final int expectedWidth = header.getWidth();
        mHost.scroll(100);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();

        // Externally measure header to mismatched dimensions without requesting layout.
        header.measure(
                View.MeasureSpec.makeMeasureSpec(52, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(20, View.MeasureSpec.EXACTLY));
        assertThat(header.isLayoutRequested()).isFalse();
        assertThat(header.getMeasuredWidth()).isEqualTo(52);

        header.resetCounters();
        mHost.scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
        assertThat(header.getMeasuredWidth()).isEqualTo(expectedWidth);
        assertThat(header.getMeasuredHeight()).isEqualTo(HEADER_EXTENT);

        // Next scroll frame stays back on the offset fast path.
        mHost.scroll(4);
        assertThat(header.mMeasureCalls).isOne();
        assertThat(header.mLayoutCalls).isOne();
    }

    @Test
    public void reentrantHierarchyRemoveDuringPositionPinnedChildrenUnpinIsSafe() {
        for (final boolean clearAdapter : new boolean[] {false, true}) {
            final Cards pinned = new Cards(5, 0, true);
            final Cards tail = new Cards(20, 100, false);
            mHost.open(
                    true,
                    new Cards[] {pinned, tail},
                    child ->
                            child == pinned
                                    ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                    : SectionLayout.rows());
            final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
            mHost.scroll(100);
            assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();

            // Transient state forces synchronous removeViewInAdapterView -> onChildViewRemoved
            // directly inside positionPinnedChildren() when header unpins.
            header.setHasTransientState(true);
            final boolean[] fired = {false};
            mHost.mView.setOnHierarchyChangeListener(
                    new ViewGroup.OnHierarchyChangeListener() {
                        @Override
                        public void onChildViewAdded(final View parent, final View child) {}

                        @Override
                        public void onChildViewRemoved(final View parent, final View child) {
                            if (child == header && !fired[0]) {
                                fired[0] = true;
                                if (clearAdapter) {
                                    mHost.mView.setAdapter(null);
                                } else {
                                    mHost.mSections.notifyDataSetChanged();
                                }
                            }
                        }
                    });

            // Scroll past section 0 occupiedEnd (232) so positionPinnedChildren detaches header.
            mHost.scroll(140);
            assertThat(fired[0]).isTrue();
            assertThat(header.getParent()).isNull();
            header.setHasTransientState(false);
            mHost.mView.setOnHierarchyChangeListener(null);

            if (clearAdapter) {
                assertThat(mHost.mView.getChildCount()).isZero();
                assertThat(mHost.mView.isChildrenDrawingOrderEnabledPublic()).isFalse();
            } else {
                mHost.layout(mHost.mWidth, mHost.mHeight);
                assertValidDrawingOrderBijection(
                        mHost.mView, mHost.mView.sceneLayout().getPinnedHeading());
            }
        }
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringTakePinnedOnMeasureLeavesNoOrphans() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        mHost.scroll(100);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();

        final boolean[] fired = {false};
        header.requestLayout();
        header.mOnMeasureHook =
                () -> {
                    if (!fired[0]) {
                        fired[0] = true;
                        mHost.mSections.notifyDataSetChanged();
                    }
                };

        // Reclaim header into group 0 -> placeTileFast slow path calls measureView -> onMeasure.
        mHost.scroll(-60);
        assertThat(fired[0]).isTrue();
        assertThat(mHost.mView.getChildCount()).isZero();
        assertThat(header.getParent()).isNull();

        header.mOnMeasureHook = null;
        mHost.layout(mHost.mWidth, mHost.mHeight);
        mHost.scroll(100);
        assertThat(mHost.at(0)).isNotNull();
        assertValidDrawingOrderBijection(mHost.mView, mHost.mView.sceneLayout().getPinnedHeading());
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringEnsurePinnedOnChildViewAddedIsSafe() {
        final Cards pinned = new Cards(500, 0, true);
        mHost.open(true, new Cards[] {pinned}, child -> SectionLayout.grid(2).withPinnedHeader(48));

        final boolean[] fired = {false};
        mHost.mView.setOnHierarchyChangeListener(
                new ViewGroup.OnHierarchyChangeListener() {
                    @Override
                    public void onChildViewAdded(final View parent, final View child) {
                        if (child instanceof CountingHeaderView && !fired[0]) {
                            fired[0] = true;
                            mHost.mSections.notifyDataSetChanged();
                        }
                    }

                    @Override
                    public void onChildViewRemoved(final View parent, final View child) {}
                });

        // Distant jump forces ensurePinned(0) to attach a fresh CountingHeaderView.
        mHost.mView.scrollToPosition(301);
        mHost.layout(mHost.mWidth, mHost.mHeight);
        assertThat(fired[0]).isTrue();
        assertThat(mHost.mView.getChildCount()).isZero();

        mHost.mView.setOnHierarchyChangeListener(null);
        mHost.mView.forceLayout();
        mHost.layout(mHost.mWidth, mHost.mHeight);
        assertThat(mHost.at(0)).isNotNull();
        assertValidDrawingOrderBijection(mHost.mView, mHost.at(0));
    }

    @Test
    public void reentrantNotifyDataSetChangedDuringPlaceTileFastSetSelectedAbortsCleanly() {
        final Cards pinned = new Cards(13, 0, true);
        final Cards tail = new Cards(20, 100, false);
        mHost.open(
                true,
                new Cards[] {pinned, tail},
                child ->
                        child == pinned
                                ? SectionLayout.grid(2).withPinnedHeader(HEADER_EXTENT)
                                : SectionLayout.rows());
        final CountingHeaderView header = (CountingHeaderView) mHost.at(0);
        mHost.scroll(100);
        assertThat(mHost.mView.sceneLayout().hasPinnedChildren()).isTrue();

        // Force view.isSelected() != isViewSelected(0) so placeTileFast invokes setSelected(false).
        header.setSelected(true);
        header.resetCounters();
        final boolean[] fired = {false};
        header.mOnSetSelectedHook =
                () -> {
                    if (!fired[0]) {
                        fired[0] = true;
                        mHost.mSections.notifyDataSetChanged();
                    }
                };

        mHost.scroll(4);
        assertThat(fired[0]).isTrue();
        assertThat(header.mMeasureCalls).isZero();
        assertThat(header.mLayoutCalls).isZero();

        header.mOnSetSelectedHook = null;
        mHost.layout(mHost.mWidth, mHost.mHeight);
        assertValidDrawingOrderBijection(mHost.mView, mHost.mView.sceneLayout().getPinnedHeading());
    }

    private static final class SpecRecordingView extends View {
        private final int mIntrinsicWidth;
        private final int mIntrinsicHeight;
        private int mLastWidthSpec;
        private int mLastHeightSpec;
        private int mMeasureCalls;
        private boolean mForceNullLayoutParams;

        SpecRecordingView(
                final Context context, final int intrinsicWidth, final int intrinsicHeight) {
            super(context);
            mIntrinsicWidth = intrinsicWidth;
            mIntrinsicHeight = intrinsicHeight;
        }

        @Override
        public ViewGroup.LayoutParams getLayoutParams() {
            return mForceNullLayoutParams ? null : super.getLayoutParams();
        }

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            mMeasureCalls++;
            mLastWidthSpec = widthMeasureSpec;
            mLastHeightSpec = heightMeasureSpec;
            setMeasuredDimension(
                    resolveDimension(widthMeasureSpec, mIntrinsicWidth),
                    resolveDimension(heightMeasureSpec, mIntrinsicHeight));
        }

        private static int resolveDimension(final int spec, final int intrinsic) {
            final int mode = MeasureSpec.getMode(spec);
            final int size = MeasureSpec.getSize(spec);
            if (mode == MeasureSpec.EXACTLY) return size;
            if (mode == MeasureSpec.AT_MOST) return Math.min(intrinsic, size);
            return intrinsic;
        }
    }

    private static final class SingleViewAdapter extends BaseAdapter {
        private View mView;

        @Override
        public int getCount() {
            return mView == null ? 0 : 1;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return mView;
        }
    }
}
