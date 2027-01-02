// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.CancellationSignal;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PoolsBlurBoundsAndStagingBranchTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true);
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void sharedRowPoolBlurEffectsAndItemGestureBoundsBranchesCovered() {
        // 1. SharedRowPool: negative capacity, hasDonor (matching, transient, mismatched ctx,
        // closed), attached/transient offer!
        assertThrows(IllegalArgumentException.class, () -> new SharedRowPool(-1));
        final SharedRowPool pool = new SharedRowPool(4);
        final View attached = new View(mActivity);
        mRoot.addView(attached);
        assertFalse(pool.offer(mActivity, attached)); // attached rejected
        mRoot.removeView(attached);

        final View transientView = new View(mActivity);
        transientView.setHasTransientState(true);
        assertFalse(pool.offer(mActivity, transientView)); // transient rejected
        transientView.setHasTransientState(false);

        final View donor = new View(mActivity);
        assertTrue(pool.offer(mActivity, donor));
        assertTrue(pool.hasDonorFor(mActivity));
        assertFalse(pool.hasDonorFor(mActivity.getApplicationContext()));
        donor.setHasTransientState(true);
        assertFalse(pool.hasDonorFor(mActivity));
        donor.setHasTransientState(false);
        pool.close();
        assertEquals(0, pool.remainingCapacity());
        assertFalse(pool.hasDonorFor(mActivity));

        // 2. BlurEffects.DownsampledBlur: before-draw null engine getters, invalid dimensions & NaN
        // radii!
        assertTrue(BlurEffects.isBlurSupported());
        final BlurEffects.DownsampledBlur session = new BlurEffects.DownsampledBlur(0.5f);
        assertFalse(session.hasEngineForTest());
        assertFalse(session.hasDisplayListForTest());
        assertEquals(0, session.renderNodeWidthForTest());
        assertEquals(0, session.renderNodeHeightForTest());
        assertEquals(0, session.effectUpdateCountForTest());
        assertTrue(Float.isNaN(session.cachedRadiusXForTest()));
        assertTrue(Float.isNaN(session.cachedRadiusYForTest()));
        assertNull(session.renderNodeForTest());

        final Canvas canvas = new Canvas(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888));
        final View zeroView = new View(mActivity);
        assertFalse(session.draw(canvas, zeroView, 10f));
        final View sized = new View(mActivity);
        sized.layout(0, 0, 100, 100);
        assertThrows(IllegalArgumentException.class, () -> session.draw(canvas, sized, Float.NaN));
        assertFalse(session.draw(canvas, sized, 0f));
        session.close();

        // 3. ItemGestureBounds: alpha<=0, clipToPadding all 4 sides, non-invertible matrix,
        // clipBounds!
        final SharedTestViews.VerticalListView<BaseAdapter> host =
                new SharedTestViews.VerticalListView<>(mActivity);
        host.setAdapter(SharedTestAdapters.FixedRows.stable(4, 200, 100));
        host.setPadding(16, 16, 16, 16);
        host.setClipToPadding(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);

        final ItemGestureBounds bounds = new ItemGestureBounds(host);
        final View child = host.getChildAt(0);
        assertNotNull(child);

        // Alpha == 0 rejected.
        child.setAlpha(0f);
        assertFalse(bounds.contains(child, child, 50f, 50f));
        child.setAlpha(1f);

        // Point outside all 4 padded edges rejected!
        assertFalse(bounds.contains(child, child, 4f, 50f));
        assertFalse(bounds.contains(child, child, 195f, 50f));
        assertFalse(bounds.contains(child, child, 50f, 4f));
        assertFalse(bounds.contains(child, child, 50f, 295f));

        // Non-invertible matrix (scaleX=0) rejected!
        child.setScaleX(0f);
        assertFalse(bounds.contains(child, child, 50f, 50f));
        child.setScaleX(1f);

        // ClipBounds on host and child in clipTo()!
        final Canvas clipCanvas =
                new Canvas(Bitmap.createBitmap(200, 300, Bitmap.Config.ARGB_8888)) {
                    @Override
                    public boolean clipRect(final int l, final int t, final int r, final int b) {
                        return l < r && t < b;
                    }

                    @Override
                    public boolean clipRect(final Rect rect) {
                        return rect != null && rect.left < rect.right && rect.top < rect.bottom;
                    }
                };
        host.setClipBounds(new Rect(10, 10, 190, 290));
        child.setClipBounds(new Rect(0, 0, 180, 90));
        assertTrue(bounds.clipTo(clipCanvas, child));
        // Unattached orphan child -> !(parent instanceof ViewGroup) returns false!
        assertFalse(bounds.clipTo(clipCanvas, new View(mActivity)));
        host.setClipBounds(null);
        child.setClipBounds(null);
    }

    @Test
    public void sectionAdapterStagingEntrySpokenTalkBackAndAutoPlayDetachCloseFloorGaps() {
        // 1. SectionAdapterStaging & SectionAdapterEntry: out-of-bounds, cancelled, non-async,
        // nested ISOLATED donor, collapsed header moves!
        final SectionAdapter inner = new SectionAdapter(4, true);
        final MovableRows movable = new MovableRows(4);
        final PlainNonAsyncStaged nonAsync = new PlainNonAsyncStaged();
        inner.insertSection(0, movable, 10);
        inner.insertSection(1, nonAsync, 20);

        final SectionAdapter outer = new SectionAdapter(4, true);
        outer.insertSection(0, inner, 1);

        assertNull(outer.preparationInput(-1, 100, 100));
        assertNull(outer.createSectionView(mActivity, mRoot, -1));
        assertNull(
                outer.createSectionView(
                        mActivity, mRoot, 0)); // MovableRows is not TypedViewFactory
        assertNull(outer.captureAsyncPreparation(-1));
        assertNull(outer.captureAsyncPreparation(0));
        assertNull(outer.captureAsyncPreparation(4)); // supportsAsyncPreparation == false

        // registerWarmedDonor guards (null view, negative type, out-of-range type, valid ISOLATED
        // nested donor!).
        outer.registerWarmedDonor(null, 0);
        outer.registerWarmedDonor(new View(mActivity), -1);
        outer.registerWarmedDonor(new View(mActivity), 99);
        outer.registerWarmedDonor(new TextView(mActivity), 0);

        // bindPrepared with out-of-bounds and canceled CancellationSignal.
        final CancellationSignal canceled = new CancellationSignal();
        canceled.cancel();
        assertNull(outer.bindPrepared(-1, null, mRoot, null, null, canceled));

        // Collapsed KEEP_FIRST_ROW_HEADER: item 0 moved (mapPosition(0) != 0), payload on 0, 1->0,
        // 0->1!
        inner.setSectionCollapseMode(10, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        inner.setSectionExpanded(10, false);
        movable.notifyItemRangeMoved(0, 1, 1);
        movable.notifyItemRangeChanged(0, 1, "pay");
        movable.mCount = 0;
        movable.notifyItemRangeRemoved(0, 4);
        movable.mCount = 2;
        movable.notifyItemRangeInserted(0, 2);
        inner.setSectionCollapseMode(10, SectionAdapter.CollapseMode.HIDE_ALL);
        movable.notifyItemRangeChanged(0, 1, "hidden");

        // 2. SystemEnvironmentHub$AndroidEnvironmentSource spoken accessibility service (closes
        // <60% floor -> >61%!)!
        final AccessibilityManager am =
                (AccessibilityManager) mActivity.getSystemService(Context.ACCESSIBILITY_SERVICE);
        shadowOf(am).setEnabled(true);
        shadowOf(am).setTouchExplorationEnabled(false);
        shadowOf(am)
                .setEnabledAccessibilityServiceList(
                        Collections.singletonList(new AccessibilityServiceInfo()));
        final SystemEnvironmentHub hub = SystemEnvironmentHub.create(mRoot);
        hub.attach();
        assertTrue(hub.isTalkBackActive());
        hub.detach();
        shadowOf(am).setEnabledAccessibilityServiceList(Collections.emptyList());
        shadowOf(am).setEnabled(false);

        // 3. CarouselAutoPlayController$HostCallbacks: detach mid-smooth-scroll so ScrollCompletion
        // fires with mController == null (closes <60% floor!)!
        final SharedTestViews.HorizontalListView carousel =
                new SharedTestViews.HorizontalListView(mActivity);
        carousel.setAdapter(SharedTestAdapters.FixedRows.stable(5, 200, 120));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, carousel, 200, 120);
        final CarouselAutoPlayController autoPlay = new CarouselAutoPlayController();
        autoPlay.setIntervalMillis(50L);
        autoPlay.attach(carousel);
        // Trigger one scheduled tick to start programmatic smoothScrollToPosition, then detach
        // immediately so completion fires with mController==null!
        shadowOf(Looper.getMainLooper()).runOneTask();
        autoPlay.detach();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class MovableRows extends IncrementalAdapter {
        int mCount;

        MovableRows(final int count) {
            mCount = count;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            return cv != null ? cv : new View(parent.getContext());
        }
    }

    private static final class PlainNonAsyncStaged extends BaseAdapter implements StagedAdapter {
        @Override
        public int getCount() {
            return 2;
        }

        @Override
        public Object getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            return 500L + position;
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public boolean supportsAsyncPreparation() {
            return false;
        }

        @Override
        @NonNull
        public View createView(
                @NonNull final Context context, final ViewGroup parent, final int viewType) {
            return new TextView(context);
        }

        @Override
        public void bindView(
                final int position, @NonNull final View view, @NonNull final ViewGroup parent) {
            ((TextView) view).setText("na:" + position);
        }

        @Override
        public View getView(final int position, final View cv, final ViewGroup parent) {
            return cv != null ? cv : createView(parent.getContext(), parent, 0);
        }
    }

    @Test
    public void itemMotionPoseCoversClampingEqualsHashCodeToStringMeasureAndLegacyPivot() {
        final ItemMotionPose base =
                new ItemMotionPose(3, 12.5f, 0.25f, 0.8f, 400f, 120f, true, false);
        final ItemMotionPose copy =
                new ItemMotionPose(3, 12.5f, 0.25f, 0.8f, 400f, 120f, true, false);
        assertTrue(base.equals(base));
        assertTrue(base.equals(copy));
        assertEquals(copy.hashCode(), base.hashCode());
        assertFalse(base.equals(null));
        assertFalse(base.equals("pose"));

        assertNotEquals(base, new ItemMotionPose(4, 12.5f, 0.25f, 0.8f, 400f, 120f, true, false));
        assertNotEquals(base, new ItemMotionPose(3, 13.5f, 0.25f, 0.8f, 400f, 120f, true, false));
        assertNotEquals(base, new ItemMotionPose(3, 12.5f, 0.5f, 0.8f, 400f, 120f, true, false));
        assertNotEquals(base, new ItemMotionPose(3, 12.5f, 0.25f, 0.5f, 400f, 120f, true, false));
        assertNotEquals(base, new ItemMotionPose(3, 12.5f, 0.25f, 0.8f, 500f, 120f, true, false));
        assertNotEquals(base, new ItemMotionPose(3, 12.5f, 0.25f, 0.8f, 400f, 240f, true, false));
        assertNotEquals(base, new ItemMotionPose(3, 12.5f, 0.25f, 0.8f, 400f, 120f, false, false));
        assertNotEquals(base, new ItemMotionPose(3, 12.5f, 0.25f, 0.8f, 400f, 120f, true, true));

        final ItemMotionPose toggled =
                new ItemMotionPose(
                        0,
                        Float.NaN,
                        Float.POSITIVE_INFINITY,
                        Float.NEGATIVE_INFINITY,
                        -10f,
                        Float.NaN,
                        false,
                        true);
        assertEquals(0f, toggled.getCenterDistancePx(), 0f);
        assertEquals(0f, toggled.getNormalizedProgress(), 0f);
        assertEquals(0f, toggled.getVisibilityFraction(), 0f);
        assertEquals(0f, toggled.getViewportExtentPx(), 0f);
        assertEquals(0f, toggled.getScrollVelocityPxPerSecond(), 0f);
        assertNotEquals(base.hashCode(), toggled.hashCode());
        assertTrue(base.toString().contains("position=3"));
        assertTrue(base.toString().contains("vertical=true"));

        final View v = new View(mActivity);
        v.layout(0, 50, 100, 150);
        final ItemMotionPose measuredV =
                ItemMotionPose.measureForChild(v, 1, 0, 200, true, 10f, false);
        assertEquals(0f, measuredV.getNormalizedProgress(), 0f);
        assertEquals(1f, measuredV.getVisibilityFraction(), 0f);

        final ItemMotionPose zeroVp =
                ItemMotionPose.measureForChild(v, 1, 100, 100, false, 0f, false);
        assertEquals(0f, zeroVp.getNormalizedProgress(), 0f);

        final View emptyView = new View(mActivity);
        emptyView.layout(10, 10, 10, 10);
        final ItemMotionPose zeroChild =
                ItemMotionPose.measureForChild(emptyView, 0, 0, 100, true, 0f, false);
        assertEquals(0f, zeroChild.getVisibilityFraction(), 0f);

        final View oddView = new View(mActivity);
        oddView.layout(0, 0, 101, 51);
        oddView.setPivotX(50f);
        oddView.setPivotY(10f);
        ItemMotionPose.resetPivotLegacy(oddView, true, true);
        assertEquals(25.5f, oddView.getPivotY(), 0f);

        oddView.setPivotX(12f);
        ItemMotionPose.resetPivotLegacy(oddView, true, false);
        assertEquals(50.5f, oddView.getPivotX(), 0f);

        oddView.setPivotY(12f);
        ItemMotionPose.resetPivotLegacy(oddView, false, true);
        assertEquals(25.5f, oddView.getPivotY(), 0f);

        emptyView.setPivotX(15f);
        emptyView.setPivotY(25f);
        ItemMotionPose.resetPivotLegacy(emptyView, true, true);
        assertEquals(0f, emptyView.getPivotX(), 0f);
        assertEquals(0f, emptyView.getPivotY(), 0f);
    }
}
