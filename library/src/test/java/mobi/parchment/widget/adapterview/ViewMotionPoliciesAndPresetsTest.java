// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class ViewMotionPoliciesAndPresetsTest {

    private Context mContext;
    private int mOriginalAppFlags;

    @Before
    public void setUp() {
        mContext = ApplicationProvider.getApplicationContext();
        mOriginalAppFlags = mContext.getApplicationInfo().flags;
        mContext.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @After
    public void tearDown() {
        mContext.getApplicationInfo().flags = mOriginalAppFlags;
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    @Test
    public void inactivePolicyControlLeavesAllTransformsNeutral() {
        final ListView<BaseAdapter> listView = createListView(true, 20, 100, 400, 400);
        assertNull(listView.getItemMotionPolicy());
        assertTrue(listView.getChildCount() > 0);
        for (int index = 0; index < listView.getChildCount(); index++) {
            final View child = listView.getChildAt(index);
            assertNeutralTransform(child);
        }
    }

    @Test
    public void policyReceivesNormalizedProgressAndCleansUpOnRecycleClearAndDetach() {
        final ListView<BaseAdapter> listView = createListView(true, 30, 100, 400, 400);
        final RecordingPolicy policy = new RecordingPolicy();
        listView.setItemMotionPolicy(policy);
        assertEquals(policy, listView.getItemMotionPolicy());
        assertFalse(policy.mPosesByPosition.isEmpty());

        final ItemMotionPose firstPose = policy.mPosesByPosition.get(0);
        assertNotNull(firstPose);
        // Viewport [0, 400], center=200; item 0 [0, 100], center=50 => distance=-150,
        // progress=-0.75
        assertEquals(-150f, firstPose.getCenterDistancePx(), 0.5f);
        assertEquals(-0.75f, firstPose.getNormalizedProgress(), 0.01f);
        assertEquals(1f, firstPose.getVisibilityFraction(), 0.01f);
        assertFalse(firstPose.isReducedMotion());

        // Scroll far enough to recycle the initial children and verify reset(View) fired before
        // any recycled convertView was rebound.
        final FixedBoxAdapter adapter = (FixedBoxAdapter) listView.getAdapter();
        final View initialFirstChild = listView.getChildAt(0);
        assertTrue(initialFirstChild.getAlpha() < 1f);
        listView.scrollToPosition(20);
        layoutListView(listView, 400, 400);
        assertTrue(policy.mResetViews.contains(initialFirstChild));
        assertTrue(adapter.mRecycledCount > 0);
        assertTrue(adapter.mAllRecycledViewsWereNeutral);
        if (initialFirstChild.getParent() == null) {
            assertNeutralTransform(initialFirstChild);
        }

        // Clearing the policy resets all currently attached children.
        final List<View> attachedBeforeClear = snapshotChildren(listView);
        listView.setItemMotionPolicy(null);
        assertNull(listView.getItemMotionPolicy());
        for (int index = 0; index < attachedBeforeClear.size(); index++) {
            assertNeutralTransform(attachedBeforeClear.get(index));
        }

        // Re-install and detach from window -> resets all attached children cleanly.
        policy.mResetViews.clear();
        listView.setItemMotionPolicy(policy);
        final List<View> attachedBeforeDetach = snapshotChildren(listView);
        assertFalse(attachedBeforeDetach.isEmpty());
        listView.onDetachedFromWindow();
        for (int index = 0; index < attachedBeforeDetach.size(); index++) {
            final View child = attachedBeforeDetach.get(index);
            assertTrue(policy.mResetViews.contains(child));
            assertNeutralTransform(child);
        }
    }

    @Test
    public void reducedMotionLiveToggleResetsPresetTransforms() {
        final ListView<BaseAdapter> listView = createListView(false, 12, 120, 480, 240);
        final ItemMotionPolicy coverFlow = CardTransformPresets.coverFlow(30f, 0.8f, 0.5f, 2f);
        listView.setItemMotionPolicy(coverFlow);

        boolean anyTransformed = false;
        for (int index = 0; index < listView.getChildCount(); index++) {
            final View child = listView.getChildAt(index);
            if (Math.abs(child.getRotationY()) > 0.1f || child.getScaleX() < 0.99f) {
                anyTransformed = true;
                break;
            }
        }
        assertTrue(anyTransformed);

        // Flip system reduced motion on and refresh -> every child snaps to flat identity.
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 0f);
        listView.refreshItemMotion();
        for (int index = 0; index < listView.getChildCount(); index++) {
            assertNeutralTransform(listView.getChildAt(index));
        }

        // Restoring motion re-applies the cover-flow transforms.
        Settings.Global.putFloat(
                mContext.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        listView.refreshItemMotion();
        boolean restoredTransform = false;
        for (int index = 0; index < listView.getChildCount(); index++) {
            final View child = listView.getChildAt(index);
            if (Math.abs(child.getRotationY()) > 0.1f || child.getScaleX() < 0.99f) {
                restoredTransform = true;
                break;
            }
        }
        assertTrue(restoredTransform);
    }

    @Test
    public void imageCropParallaxClampsWithinOverscanAndRespectsReducedMotion() {
        final ImageCropParallax parallax = new ImageCropParallax(0.8f, 48f);
        final ItemMotionPose pose = new ItemMotionPose(0, 80f, 0.4f, 1f, 400f, 0f, true, false);
        assertEquals(-16f, parallax.computeTranslationPx(pose), 0.001f);

        // Tighter overscan (10 px) clamps translation strictly inside overscan bounds.
        assertEquals(-10f, parallax.computeTranslationPx(pose, 10f), 0.001f);

        final ImageView image = new ImageView(mContext);
        parallax.applyToImageView(image, pose, 10f);
        assertEquals(0f, image.getTranslationX(), 0.001f);
        assertEquals(-10f, image.getTranslationY(), 0.001f);

        // Reduced motion cuts cleanly to 0f.
        final ItemMotionPose reducedPose =
                new ItemMotionPose(0, 80f, 0.4f, 1f, 400f, 0f, true, true);
        parallax.applyToImageView(image, reducedPose, 10f);
        assertEquals(0f, image.getTranslationX(), 0.001f);
        assertEquals(0f, image.getTranslationY(), 0.001f);

        // Horizontal axis applies to translationX and clears translationY.
        final ItemMotionPose horizPose =
                new ItemMotionPose(1, -200f, -0.5f, 1f, 800f, 0f, false, false);
        parallax.applyToImageView(image, horizPose, 60f);
        assertEquals(40f, image.getTranslationX(), 0.001f);
        assertEquals(0f, image.getTranslationY(), 0.001f);

        ImageCropParallax.resetImageView(image);
        assertEquals(0f, image.getTranslationX(), 0.001f);
        assertEquals(0f, image.getTranslationY(), 0.001f);
    }

    @Test
    public void depthBackdropRendererComputesMultiLayerPhasesAndProjectsViaParallaxProjection() {
        final DepthBackdropLayer sky = new DepthBackdropLayer(0f, 200f, 0xFF102030, 0xFF152535);
        final DepthBackdropLayer ridge =
                new DepthBackdropLayer(0.25f, 200f, 0xFF204060, 0xFF284868);
        final DepthBackdropLayer shore = new DepthBackdropLayer(0.5f, 200f, 0xFF306090, 0xFF386898);
        final DepthBackdropRenderer renderer =
                new DepthBackdropRenderer(Arrays.asList(sky, ridge, shore));

        assertEquals(3, renderer.getLayerCount());
        // 40 px travel -> 0 / 10 / 20 px phases
        assertEquals(0f, renderer.computeLayerPhasePx(0, 40L, false), 0.001f);
        assertEquals(10f, renderer.computeLayerPhasePx(1, 40L, false), 0.001f);
        assertEquals(20f, renderer.computeLayerPhasePx(2, 40L, false), 0.001f);

        // Reversal & wrap stay strictly in [0, patternSpanPx)
        assertEquals(190f, renderer.computeLayerPhasePx(1, -40L, false), 0.001f);
        assertEquals(180f, renderer.computeLayerPhasePx(2, -40L, false), 0.001f);

        // Reduced motion freezes every layer cleanly at 0f
        assertEquals(0f, renderer.computeLayerPhasePx(1, 40L, true), 0.001f);
        assertEquals(0f, renderer.computeLayerPhasePx(2, 40L, true), 0.001f);

        // ParallaxProjection-backed projection scales proportionally and freezes on reduced motion
        final float projectedMid =
                renderer.computeProjectedOffsetPx(2, 500L, 1400L, 1000L, 400, false);
        assertTrue(projectedMid > 0f);
        assertEquals(
                0f, renderer.computeProjectedOffsetPx(2, 500L, 1400L, 1000L, 400, true), 0.001f);

        // Allocation-free draw renders cleanly into a real Bitmap Canvas without error
        final Bitmap bitmap = Bitmap.createBitmap(160, 240, Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        renderer.draw(canvas, 160, 240, 40L, true, false);
        renderer.draw(canvas, 160, 240, 40L, false, true);
        bitmap.recycle();
    }

    @Test
    public void cardTransformPresetsApplyBoundedTransformsAndFallbackSafely() {
        // Invalid (non-positive) arc radius falls back flat without NaN or throwing.
        final ItemMotionPolicy flatArc = CardTransformPresets.arcTable(0f, 15f);
        final View view = new View(mContext);
        final ItemMotionPose rightPose =
                new ItemMotionPose(2, 160f, 0.8f, 1f, 400f, 0f, false, false);
        flatArc.apply(view, rightPose);
        assertNeutralTransform(view);

        // Valid arc offsets perpendicularly and rotates tangentially; vertical negates rotation.
        final ItemMotionPolicy arc = CardTransformPresets.arcTable(600f, 20f);
        arc.apply(view, rightPose);
        assertTrue(view.getTranslationY() > 15f);
        assertEquals(16f, view.getRotation(), 0.01f);
        final ItemMotionPose verticalBottomPose =
                new ItemMotionPose(2, 160f, 0.8f, 1f, 400f, 0f, true, false);
        arc.apply(view, verticalBottomPose);
        assertTrue(view.getTranslationX() > 15f);
        assertEquals(0f, view.getTranslationY(), 0.001f);
        assertEquals(-16f, view.getRotation(), 0.01f);
        arc.reset(view);
        assertNeutralTransform(view);

        // CoverFlow centers progress=0 at scale=1, alpha=1, rotationY=0, frontmost translationZ,
        // tilts left/right neighbors oppositely in horizontal mode, and tilts around rotationX in
        // vertical mode with safe bounds-aware perspective camera distance.
        final ItemMotionPolicy coverFlow = CardTransformPresets.coverFlow(32f, 0.75f, 0.5f, 2f);
        final View centerView = new View(mContext);
        final View leftView = new View(mContext);
        final View rightView = new View(mContext);
        coverFlow.apply(centerView, new ItemMotionPose(1, 0f, 0f, 1f, 400f, 0f, false, false));
        coverFlow.apply(leftView, new ItemMotionPose(0, -150f, -0.75f, 1f, 400f, 0f, false, false));
        coverFlow.apply(rightView, new ItemMotionPose(2, 150f, 0.75f, 1f, 400f, 0f, false, false));
        assertEquals(1f, centerView.getScaleX(), 0.001f);
        assertEquals(1f, centerView.getAlpha(), 0.001f);
        assertEquals(0f, centerView.getRotationY(), 0.001f);
        assertTrue(centerView.getTranslationZ() > leftView.getTranslationZ());
        assertTrue(leftView.getRotationY() > 0f);
        assertTrue(rightView.getRotationY() < 0f);
        assertEquals(-leftView.getRotationY(), rightView.getRotationY(), 0.001f);

        final View verticalView = new View(mContext);
        verticalView.layout(0, 0, 1080, 1920);
        coverFlow.apply(
                verticalView, new ItemMotionPose(2, 150f, 0.75f, 1f, 400f, 0f, true, false));
        assertEquals(24f, verticalView.getRotationX(), 0.01f);
        assertEquals(0f, verticalView.getRotationY(), 0.001f);
        final float safeDensity = Math.max(1f, ItemMotionPose.displayDensity(verticalView));
        assertTrue(verticalView.getCameraDistance() >= (4f * 1920f * safeDensity) - 0.1f);
        coverFlow.reset(leftView);
        assertNeutralTransform(leftView);

        // StackedCards bounds depth, keeps adjacent cards crisp, mirrors in RTL, and fades cards
        // at/beyond visibleDepth to 0.
        final ItemMotionPolicy stacked = CardTransformPresets.stackedCards(3, 0.08f, 18f);
        final View front = new View(mContext);
        final View mid = new View(mContext);
        final View beyond = new View(mContext);
        stacked.apply(front, new ItemMotionPose(0, 0f, 0f, 1f, 400f, 0f, true, false));
        stacked.apply(mid, new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, true, false));
        stacked.apply(beyond, new ItemMotionPose(3, 200f, 1f, 1f, 400f, 0f, true, false));
        assertEquals(1f, front.getScaleX(), 0.001f);
        assertTrue(mid.getScaleX() < front.getScaleX());
        assertTrue(mid.getTranslationY() < 0f);
        assertEquals(0.75f, mid.getAlpha(), 0.001f);
        assertTrue(front.getTranslationZ() > mid.getTranslationZ());
        assertEquals(0f, beyond.getAlpha(), 0.001f);

        // Horizontal LTR pulls trailing (progress > 0) leftward; horizontal RTL mirrors so
        // trailing (progress < 0) pulls rightward.
        final View ltrCard = new View(mContext);
        ltrCard.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ltrCard.layout(0, 0, 100, 100);
        stacked.apply(ltrCard, new ItemMotionPose(1, 100f, 0.5f, 1f, 400f, 0f, false, false));
        assertTrue(ltrCard.getTranslationX() < 0f);
        assertEquals(0.75f, ltrCard.getAlpha(), 0.001f);

        final View rtlCard = new View(mContext);
        rtlCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlCard.layout(0, 0, 100, 100);
        assertEquals(View.LAYOUT_DIRECTION_RTL, rtlCard.getLayoutDirection());
        stacked.apply(rtlCard, new ItemMotionPose(1, -100f, -0.5f, 1f, 400f, 0f, false, false));
        assertEquals(-ltrCard.getTranslationX(), rtlCard.getTranslationX(), 0.001f);
        assertTrue(rtlCard.getTranslationX() > 0f);
        assertEquals(ltrCard.getScaleX(), rtlCard.getScaleX(), 0.001f);
        assertEquals(ltrCard.getAlpha(), rtlCard.getAlpha(), 0.001f);
        stacked.reset(mid);
        assertNeutralTransform(mid);
    }

    @Test
    public void transformedCardsHitTestThroughInvertedMatrixInChildTouchGestureListener() {
        final ListView<BaseAdapter> listView = createListView(false, 10, 120, 480, 320);
        // Apply a strong translation policy (like ArcTable shifted downward by 110 px) so the
        // child's original [0, 120]x[0, 120] box and its transformed screen rect are disjoint in Y!
        final FixedShiftPolicy shiftPolicy = new FixedShiftPolicy(0f, 140f);
        listView.setItemMotionPolicy(shiftPolicy);

        final RecordingItemClickListener clickListener = new RecordingItemClickListener();
        listView.setOnItemClickListener(clickListener);

        final View firstChild = listView.getChildAt(0);
        assertNotNull(firstChild);
        assertEquals(140f, firstChild.getTranslationY(), 0.01f);
        final float childCenterX = (firstChild.getLeft() + firstChild.getRight()) * 0.5f;
        final float staleY = firstChild.getTop() + 20f;
        final float transformedY = firstChild.getTop() + 140f + 40f;

        // Tapping at the stale untransformed Y (where the shifted card no longer sits) misses!
        dispatchTap(listView, childCenterX, staleY);
        assertEquals(-1, clickListener.mLastPosition);

        // Tapping at the transformed screen Y hits position 0 via CORE04's inverted matrix!
        dispatchTap(listView, childCenterX, transformedY);
        assertEquals(0, clickListener.mLastPosition);
    }

    private ListView<BaseAdapter> createListView(
            final boolean vertical,
            final int count,
            final int itemExtentPx,
            final int widthPx,
            final int heightPx) {
        final ListView<BaseAdapter> listView =
                vertical ? new VerticalListView(mContext) : new ListView<>(mContext);
        listView.setAdapter(new FixedBoxAdapter(mContext, count, itemExtentPx, vertical));
        layoutListView(listView, widthPx, heightPx);
        return listView;
    }

    private static void layoutListView(
            final ListView<BaseAdapter> listView, final int widthPx, final int heightPx) {
        listView.measure(
                View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY));
        listView.layout(0, 0, widthPx, heightPx);
    }

    private static void dispatchTap(final View target, final float x, final float y) {
        final long downTime = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0);
        final MotionEvent up =
                MotionEvent.obtain(downTime, downTime + 40L, MotionEvent.ACTION_UP, x, y, 0);
        try {
            target.dispatchTouchEvent(down);
            target.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private static List<View> snapshotChildren(final ViewGroup parent) {
        final List<View> views = new ArrayList<>(parent.getChildCount());
        for (int index = 0; index < parent.getChildCount(); index++) {
            views.add(parent.getChildAt(index));
        }
        return views;
    }

    private static void assertNeutralTransform(final View view) {
        assertEquals(0f, view.getTranslationX(), 0.001f);
        assertEquals(0f, view.getTranslationY(), 0.001f);
        assertEquals(0f, view.getTranslationZ(), 0.001f);
        assertEquals(1f, view.getScaleX(), 0.001f);
        assertEquals(1f, view.getScaleY(), 0.001f);
        assertEquals(0f, view.getRotation(), 0.001f);
        assertEquals(0f, view.getRotationX(), 0.001f);
        assertEquals(0f, view.getRotationY(), 0.001f);
        assertEquals(1f, view.getAlpha(), 0.001f);
        assertEquals(0f, view.getElevation(), 0.001f);
    }

    private static final class VerticalListView extends ListView<BaseAdapter> {
        VerticalListView(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            false,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }

    private static final class FixedBoxAdapter extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mItemExtentPx;
        private final boolean mVertical;
        int mRecycledCount;
        boolean mAllRecycledViewsWereNeutral = true;

        FixedBoxAdapter(
                final Context context,
                final int count,
                final int itemExtentPx,
                final boolean vertical) {
            mContext = context;
            mCount = count;
            mItemExtentPx = itemExtentPx;
            mVertical = vertical;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) {
                mRecycledCount++;
                if (convertView.getTranslationX() != 0f
                        || convertView.getTranslationY() != 0f
                        || convertView.getAlpha() != 1f
                        || convertView.getScaleX() != 1f
                        || convertView.getRotation() != 0f) {
                    mAllRecycledViewsWereNeutral = false;
                }
            }
            final FrameLayout container =
                    convertView instanceof FrameLayout
                            ? (FrameLayout) convertView
                            : new FrameLayout(mContext);
            if (container.getChildCount() == 0) {
                container.addView(new TextView(mContext));
            }
            ((TextView) container.getChildAt(0)).setText("Item " + position);
            final int width = mVertical ? ViewGroup.LayoutParams.MATCH_PARENT : mItemExtentPx;
            final int height = mVertical ? mItemExtentPx : 120;
            container.setLayoutParams(new ViewGroup.LayoutParams(width, height));
            return container;
        }
    }

    private static final class RecordingPolicy implements ItemMotionPolicy {
        final Map<Integer, ItemMotionPose> mPosesByPosition = new HashMap<>();
        final Set<View> mResetViews = new HashSet<>();

        @Override
        public void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
            mPosesByPosition.put(pose.getPosition(), pose);
            itemView.setAlpha(0.75f);
            itemView.setTranslationX(8f);
        }

        @Override
        public void reset(@NonNull final View itemView) {
            mResetViews.add(itemView);
            ItemMotionPolicy.resetTransformProperties(itemView);
        }
    }

    private static final class FixedShiftPolicy implements ItemMotionPolicy {
        private final float mShiftX;
        private final float mShiftY;

        FixedShiftPolicy(final float shiftX, final float shiftY) {
            mShiftX = shiftX;
            mShiftY = shiftY;
        }

        @Override
        public void apply(@NonNull final View itemView, @NonNull final ItemMotionPose pose) {
            if (pose.isReducedMotion()) {
                ItemMotionPolicy.resetTransformProperties(itemView);
                return;
            }
            itemView.setTranslationX(mShiftX);
            itemView.setTranslationY(mShiftY);
        }

        @Override
        public void reset(@NonNull final View itemView) {
            ItemMotionPolicy.resetTransformProperties(itemView);
        }
    }

    private static final class RecordingItemClickListener
            implements AdapterView.OnItemClickListener {
        int mLastPosition = -1;

        @Override
        public void onItemClick(
                final AdapterView<?> parent, final View view, final int position, final long id) {
            mLastPosition = position;
        }
    }
}
