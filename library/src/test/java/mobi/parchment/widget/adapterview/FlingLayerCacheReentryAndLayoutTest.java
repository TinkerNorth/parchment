// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FRAME_60HZ_NANOS;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ROW_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_H;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.VIEWPORT_W;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.drawSingleChildOnRealRecordingCanvas;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.drawWithRealRecordingCanvas;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.host;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.resetChildDrawCounts;
import static mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.setWindowVisibility;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingAdapter;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.CountingRow;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeHardwareCanvas;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeLayerFactory;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.FakeLayerHandle;
import mobi.parchment.widget.adapterview.FlingLayerCacheTestSupport.ProbeListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "mdpi")
public final class FlingLayerCacheReentryAndLayoutTest {

    private final FlingLayerCacheTestSupport mHost = new FlingLayerCacheTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @After
    public void tearDown() {
        mHost.tearDown();
    }

    @Test
    public void rowInvalidationDuringLayoutFrame_isNotSwallowedAndNonMovementOnLayoutDiscards() {
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        final CountingRow targetRow = (CountingRow) list.getChildAt(list.getChildCount() - 1);
        final StateListDrawable statefulBg = new StateListDrawable();
        statefulBg.addState(
                new int[] {android.R.attr.state_selected}, new ColorDrawable(Color.BLUE));
        statefulBg.addState(new int[] {}, new ColorDrawable(Color.GRAY));
        targetRow.setBackground(statefulBg);
        mHost.mountLayout(list);

        mHost.startFastFling(list, -3000f);
        final int childCount = list.getChildCount();
        assertThat(childCount).isGreaterThanOrEqualTo(3);
        final CountingRow siblingRow = (CountingRow) list.getChildAt(childCount - 2);
        assertThat(siblingRow).isNotSameAs(targetRow);

        resetChildDrawCounts(list);
        drawWithRealRecordingCanvas(list);
        assertThat(targetRow.mDrawCount).isEqualTo(1);
        assertThat(siblingRow.mDrawCount).isEqualTo(1);

        // Trigger row-root setSelected(true) from inside OnScrollListener.onScrolled
        // (which executes while mInLayoutFrame == true): must invalidate targetRow without
        // disturbing siblingRow moved via ScrollDirectionManager.offsetView().
        final int[] listenerPhase = {0};
        list.addOnScrollListener(
                new OnScrollListener() {
                    @Override
                    public void onScrolled(
                            final AbstractAdapterView<?, ?> view, final int displacement) {
                        if (listenerPhase[0] == 0) {
                            listenerPhase[0] = 1;
                            targetRow.setSelected(true);
                        } else if (listenerPhase[0] == 1) {
                            listenerPhase[0] = 2;
                            targetRow.invalidate();
                        }
                    }

                    @Override
                    public void onScrollStateChanged(
                            final AbstractAdapterView<?, ?> view, final ScrollState scrollState) {}
                });

        long frameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
        assertThat(listenerPhase[0]).isEqualTo(1);
        drawWithRealRecordingCanvas(list);
        assertThat(targetRow.getParent()).isSameAs(list);
        assertThat(siblingRow.getParent()).isSameAs(list);
        assertThat(targetRow.mDrawCount).isEqualTo(2);
        assertThat(siblingRow.mDrawCount).isEqualTo(1);

        // Second frame: explicit row.invalidate() inside layoutFrameInternal also is NOT swallowed.
        frameNanos += FRAME_60HZ_NANOS;
        host(list)
                .mVsyncScheduler
                .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
        assertThat(listenerPhase[0]).isEqualTo(2);
        drawWithRealRecordingCanvas(list);
        assertThat(targetRow.mDrawCount).isEqualTo(3);
        assertThat(siblingRow.mDrawCount).isEqualTo(1);

        // Non-movement full onLayout() with unchanged outer bounds must discard all live layers.
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);
        list.requestLayout();
        mHost.mountLayout(list);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        drawWithRealRecordingCanvas(list);
        assertThat(siblingRow.mDrawCount).isEqualTo(2);
    }

    @Test
    public void windowVisibilityGoneAndDisabledState_stayInactiveAcrossCoastingFlingFrames() {
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        list.setAdapter(new CountingAdapter(40, VIEWPORT_W, ROW_H));
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(500);
        list.setFlingLayerCachingEnabled(true);

        // Window visibility GONE tears down immediately and stays inactive across coasting frames.
        mHost.activateAndCache(list);
        setWindowVisibility(list, View.GONE);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();

        long frameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        for (int frame = 0; frame < 2; frame++) {
            host(list)
                    .mVsyncScheduler
                    .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
            drawWithRealRecordingCanvas(list);
            assertThat(list.getCachedFlingLayerCount()).isZero();
            assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();
            frameNanos += FRAME_60HZ_NANOS;
        }
        setWindowVisibility(list, View.VISIBLE);

        // setEnabled(false) tears down immediately and stays inactive across coasting fling frames.
        mHost.activateAndCache(list);
        list.setEnabled(false);
        assertThat(list.getCachedFlingLayerCount()).isZero();
        assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();

        frameNanos = host(list).mFramePipeline.currentFrameTimeNanos() + FRAME_60HZ_NANOS;
        for (int frame = 0; frame < 2; frame++) {
            host(list)
                    .mVsyncScheduler
                    .dispatchFrameForTest(frameNanos, frameNanos, frameNanos + 8_000_000L);
            drawWithRealRecordingCanvas(list);
            assertThat(list.getCachedFlingLayerCount()).isZero();
            assertThat(host(list).mFramePipeline.mTelemetry.flingLayerCache().isActive()).isFalse();
            frameNanos += FRAME_60HZ_NANOS;
        }

        list.setEnabled(true);
        mHost.activateAndCache(list);
        assertThat(list.getCachedFlingLayerCount()).isGreaterThan(0);
    }

    @Test
    public void reentrantRecordInvalidationExceptionCleanupAndSameFrameDispatchDrawDeferral() {
        // 1. Re-entrant onDescendantInvalidated during real RenderNode recording safely defers
        // discardDisplayList until after endRecording() and returns false with 0 live layers.
        final FlingLayerCache realCache =
                new FlingLayerCache(mHost.mActivity, FlingLayerCache.defaultLayerFactory());
        realCache.updateMotionState(
                AdapterAnimator.State.flinging,
                2000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final SelfInvalidatingRow reentrantRow =
                new SelfInvalidatingRow(mHost.mActivity, realCache);
        ParchmentViewTestFixtures.layoutExactly(reentrantRow, 120, 80);
        realCache.onChildAttached(reentrantRow);

        assertThat(drawSingleChildOnRealRecordingCanvas(realCache, reentrantRow)).isFalse();
        assertThat(reentrantRow.mInvalidatedDuringDraw).isTrue();
        assertThat(realCache.getLiveLayerCount()).isZero();

        // 2. Exception during child.draw() cleans up live count on both fresh and re-recorded
        // slots without leaking RenderNode state.
        final ThrowingRow throwingRow = new ThrowingRow(mHost.mActivity);
        ParchmentViewTestFixtures.layoutExactly(throwingRow, 120, 80);
        realCache.onChildAttached(throwingRow);
        assertThat(drawSingleChildOnRealRecordingCanvas(realCache, throwingRow)).isTrue();
        assertThat(realCache.getLiveLayerCount()).isEqualTo(1);

        // Resize to force re-record while slot.mLive == true, then throw during record.
        ParchmentViewTestFixtures.layoutExactly(throwingRow, 140, 90);
        throwingRow.mShouldThrow = true;
        assertThatThrownBy(() -> drawSingleChildOnRealRecordingCanvas(realCache, throwingRow))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Simulated draw failure");
        assertThat(realCache.getLiveLayerCount()).isZero();

        throwingRow.mShouldThrow = false;
        assertThat(drawSingleChildOnRealRecordingCanvas(realCache, throwingRow)).isTrue();
        assertThat(realCache.getLiveLayerCount()).isEqualTo(1);
        realCache.deactivateAndDiscard(true);

        // 3. Unit-level same-frame dispatchDraw() discard deferral: invalidating a handle already
        // drawn in the current pass drops live count to 0 immediately while deferring
        // handle.discardDisplayList() until the posted post-frame flush runs.
        final FakeLayerFactory fakeFactory = new FakeLayerFactory();
        final RecordingHost recordingHost = new RecordingHost();
        final FlingLayerCache deferredCache =
                new FlingLayerCache(mHost.mActivity, fakeFactory, recordingHost);
        deferredCache.updateMotionState(
                AdapterAnimator.State.flinging,
                2000f,
                1f,
                ThermalGovernor.Tier.NOMINAL,
                false,
                false,
                false);
        final FakeHardwareCanvas hwCanvas = new FakeHardwareCanvas();
        final CountingRow row0 = mHost.makeMeasuredRow(120, 80);
        deferredCache.onChildAttached(row0);

        deferredCache.beginDispatchDraw();
        assertThat(deferredCache.drawChildCached(hwCanvas, row0, 0f, 0f, true)).isTrue();
        final FakeLayerHandle handle0 = fakeFactory.mCreated.get(0);
        assertThat(deferredCache.getLiveLayerCount()).isEqualTo(1);
        assertThat(handle0.mDiscardCount).isZero();

        assertThat(deferredCache.onDescendantInvalidated(row0)).isTrue();
        assertThat(deferredCache.getLiveLayerCount()).isZero();
        assertThat(handle0.mDiscardCount).isZero();
        assertThat(deferredCache.pendingDeferredDiscardCount()).isEqualTo(1);
        assertThat(recordingHost.mPostedActions).hasSize(1);
        deferredCache.endDispatchDraw();

        // Still deferred until post-frame flush runs.
        assertThat(handle0.mDiscardCount).isZero();
        recordingHost.mPostedActions.remove(0).run();
        assertThat(handle0.mDiscardCount).isEqualTo(1);
        assertThat(deferredCache.pendingDeferredDiscardCount()).isZero();

        // 4. End-to-end dispatchDraw() deferral on ProbeListView: sibling 1 invalidating
        // already-drawn sibling 0 during the same dispatchDraw() pass defers RenderNode discard
        // until main looper post-frame flush.
        final ProbeListView list = new ProbeListView(mHost.mActivity);
        final SiblingInvalidatingAdapter siblingAdapter =
                new SiblingInvalidatingAdapter(40, VIEWPORT_W, ROW_H);
        list.setAdapter(siblingAdapter);
        mHost.mount(list, VIEWPORT_W, VIEWPORT_H);
        list.setFlingLayerCachingEnabled(true);
        mHost.startFastFling(list, -3000f);

        // Arm sibling 1 (uncached via alpha=0.99f) to invalidate sibling 0 after sibling 0
        // records and draws cached earlier in the very same dispatchDraw() pass.
        final View child0 = list.getChildAt(0);
        final SiblingTriggerRow child1 = (SiblingTriggerRow) list.getChildAt(1);
        child1.setAlpha(0.99f);
        child1.mInvalidateTargetOnce = child0;
        final int totalVisible = list.getChildCount();
        assertThat(totalVisible).isGreaterThanOrEqualTo(3);

        drawWithRealRecordingCanvas(list);
        assertThat(child1.mTriggered).isTrue();
        assertThat(list.getCachedFlingLayerCount()).isEqualTo(totalVisible - 2);
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .pendingDeferredDiscardCount())
                .isEqualTo(1);

        shadowOf(Looper.getMainLooper()).idle();
        assertThat(
                        host(list)
                                .mFramePipeline
                                .mTelemetry
                                .flingLayerCache()
                                .pendingDeferredDiscardCount())
                .isZero();
    }

    private static final class SelfInvalidatingRow extends CountingRow {
        private final FlingLayerCache mCache;
        boolean mInvalidatedDuringDraw;

        SelfInvalidatingRow(final Context context, final FlingLayerCache cache) {
            super(context);
            mCache = cache;
        }

        @Override
        public void draw(final Canvas canvas) {
            super.draw(canvas);
            if (!mInvalidatedDuringDraw) {
                mInvalidatedDuringDraw = true;
                mCache.onDescendantInvalidated(this);
            }
        }
    }

    private static final class ThrowingRow extends CountingRow {
        boolean mShouldThrow;

        ThrowingRow(final Context context) {
            super(context);
        }

        @Override
        public void draw(final Canvas canvas) {
            if (mShouldThrow) {
                throw new IllegalStateException("Simulated draw failure");
            }
            super.draw(canvas);
        }
    }

    private static final class SiblingTriggerRow extends CountingRow {
        View mInvalidateTargetOnce;
        boolean mTriggered;

        SiblingTriggerRow(final Context context) {
            super(context);
        }

        @Override
        public void draw(final Canvas canvas) {
            super.draw(canvas);
            if (mInvalidateTargetOnce != null) {
                final View target = mInvalidateTargetOnce;
                mInvalidateTargetOnce = null;
                mTriggered = true;
                target.invalidate();
            }
        }
    }

    private static final class SiblingInvalidatingAdapter extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        SiblingInvalidatingAdapter(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
        }

        @Override
        public int getCount() {
            return mCount;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final SiblingTriggerRow row =
                    convertView instanceof SiblingTriggerRow
                            ? (SiblingTriggerRow) convertView
                            : new SiblingTriggerRow(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    private static final class RecordingHost implements FlingLayerCache.Host {
        final List<Runnable> mPostedActions = new ArrayList<>();

        @Override
        public void invalidateHost() {}

        @Override
        public void postDeferredDiscard(final Runnable action) {
            mPostedActions.add(action);
        }

        @Override
        public void removeDeferredDiscard(final Runnable action) {
            mPostedActions.remove(action);
        }
    }
}
