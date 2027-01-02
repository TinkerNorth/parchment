// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.res.Configuration;
import android.view.View;
import android.widget.FrameLayout;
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
public class ParentBoundCachePreserverTest {

    private static final int EXACT_300 =
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
    private static final int EXACT_200 =
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
    private static final int AT_MOST_300 =
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST);

    private ActivityController<Activity> mActivityController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivityController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mActivityController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mActivityController);
    }

    private static final class MutableRows extends SharedTestAdapters.FixedRows {
        int mTypeOffset;
        boolean mHasStableIds;

        MutableRows(final int count, final boolean stableIds) {
            super(count, 100, 100);
            mHasStableIds = stableIds;
            mStableIds = stableIds;
        }

        @Override
        public boolean hasStableIds() {
            return mHasStableIds;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(final int position) {
            return (position + mTypeOffset) % 2;
        }
    }

    private AbstractAdapterView<?, ?> mountShelf(
            final MutableRows rows, final FrameLayout wrapper) {
        final SharedTestViews.HorizontalListView shelf =
                new SharedTestViews.HorizontalListView(mActivity);
        shelf.setItemViewCacheSize(4);
        shelf.setAdapter(rows);
        wrapper.removeAllViews();
        wrapper.addView(shelf, new FrameLayout.LayoutParams(300, 200));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        // Scroll once to populate off-screen bound cache entries alongside viewport entries.
        ((AbstractAdapterView<?, ?>) shelf).scrollForInput(-140);
        ParchmentViewTestFixtures.layoutExactly(wrapper, 300, 200);
        return shelf;
    }

    @Test
    public void staticTraversalAndCanEnterGuardsCoverNullLeafNestedAndIneligibleStates() {
        // Null and non-ViewGroup leaf calls are safe no-ops.
        ParentBoundCachePreserver.enterParentBoundCache(null);
        ParentBoundCachePreserver.clearRetainedInParentBoundCache(null);
        ParentBoundCachePreserver.teardownParentBoundCache(null);
        assertEquals(
                LayoutManager.REATTACH_NONE,
                ParentBoundCachePreserver.prepareNestedCollectionsForReattach(null));
        final View leaf = new View(mActivity);
        ParentBoundCachePreserver.enterParentBoundCache(leaf);
        ParentBoundCachePreserver.clearRetainedInParentBoundCache(leaf);
        ParentBoundCachePreserver.teardownParentBoundCache(leaf);
        assertEquals(
                LayoutManager.REATTACH_NONE,
                ParentBoundCachePreserver.prepareNestedCollectionsForReattach(leaf));

        final FrameLayout wrapper = new FrameLayout(mActivity);
        final MutableRows rows = new MutableRows(12, true);
        final AbstractAdapterView<?, ?> shelf = mountShelf(rows, wrapper);

        // Multi-select enabled blocks entering parent bound cache.
        shelf.setMultiSelectEnabled(true);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        assertFalse(shelf.mBoundCachePreserver.isPreserved());
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                ParentBoundCachePreserver.prepareNestedCollectionsForReattach(wrapper));

        // Re-mount clean without multi-select; descendant requestLayout blocks entry.
        shelf.setMultiSelectEnabled(false);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        final View firstChild = shelf.getChildAt(0);
        firstChild.requestLayout();
        assertTrue(ParentBoundCachePreserver.hasDescendantLayoutRequested(shelf));
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        assertFalse(shelf.mBoundCachePreserver.isPreserved());

        // Passive host also cannot enter parent bound cache.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        shelf.mPassive = true;
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        assertFalse(shelf.mBoundCachePreserver.isPreserved());
        shelf.mPassive = false;

        // Clear retained before detach prevents preservation.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        ParentBoundCachePreserver.clearRetainedInParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        assertFalse(shelf.mBoundCachePreserver.isPreserved());
    }

    @Test
    public void preserveValidateReattachMeasureReuseAndTeardownWorkWithAndWithoutStableIds() {
        for (final boolean stableIds : new boolean[] {true, false}) {
            final FrameLayout wrapper = new FrameLayout(mActivity);
            final MutableRows rows = new MutableRows(12, stableIds);
            final AbstractAdapterView<?, ?> shelf = mountShelf(rows, wrapper);
            assertTrue(shelf.mAdapterViewInitializer.getAdapterViewManager().boundCount() > 0);

            ParentBoundCachePreserver.enterParentBoundCache(wrapper);
            mRoot.removeView(wrapper);
            assertTrue(shelf.mBoundCachePreserver.isPreserved());
            assertEquals(
                    LayoutManager.REATTACH_PRESERVED,
                    ParentBoundCachePreserver.prepareNestedCollectionsForReattach(wrapper));

            // Reattach inside an outer layout pass so enclosing host keeps
            // mPreservedReattachLayoutOnly!
            final SharedTestViews.VerticalListView<android.widget.BaseAdapter> outer =
                    new SharedTestViews.VerticalListView<>(mActivity);
            final android.widget.BaseAdapter outerAdapter =
                    new android.widget.BaseAdapter() {
                        @Override
                        public int getCount() {
                            return 4;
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
                                final int position,
                                final View convertView,
                                final android.view.ViewGroup parent) {
                            if (position == 0) {
                                final SharedTestViews.HorizontalListView inner =
                                        new SharedTestViews.HorizontalListView(mActivity);
                                inner.setItemViewCacheSize(4);
                                inner.setAdapter(new MutableRows(12, stableIds));
                                final FrameLayout wrap = new FrameLayout(mActivity);
                                wrap.setLayoutParams(
                                        new android.view.ViewGroup.LayoutParams(300, 200));
                                wrap.addView(inner, new FrameLayout.LayoutParams(300, 200));
                                return wrap;
                            }
                            final View spacer = new View(mActivity);
                            spacer.setLayoutParams(
                                    new android.view.ViewGroup.LayoutParams(300, 200));
                            return spacer;
                        }
                    };
            outer.setItemViewCacheSize(4);
            outer.setAdapter(outerAdapter);
            ParchmentViewTestFixtures.mountAndLayout(mRoot, outer, 300, 200);
            final FrameLayout row0Wrap = (FrameLayout) outer.getChildAt(0);
            final AbstractAdapterView<?, ?> innerShelf =
                    (AbstractAdapterView<?, ?>) row0Wrap.getChildAt(0);
            innerShelf.scrollForInput(-140);
            ParchmentViewTestFixtures.layoutExactly(outer, 300, 200);
            assertTrue(innerShelf.mAdapterViewInitializer.getAdapterViewManager().boundCount() > 0);
            // Scroll outer list down so row0 detaches into parent bound cache, then back up to
            // reattach!
            ((AbstractAdapterView<?, ?>) outer).scrollForInput(-260);
            assertTrue(innerShelf.mBoundCachePreserver.isPreserved());
            assertEquals(
                    LayoutManager.REATTACH_PRESERVED,
                    ParentBoundCachePreserver.prepareNestedCollectionsForReattach(row0Wrap));
            ((AbstractAdapterView<?, ?>) outer).scrollForInput(260);
            assertFalse(innerShelf.mBoundCachePreserver.isPreserved());

            // Also verify direct standalone finishPreservedReattach & teardownParentBoundCache.
            final LayoutManager<?> lm = shelf.sceneLayout();
            shelf.mBoundCachePreserver.finishPreservedReattach(lm);
            assertFalse(shelf.mBoundCachePreserver.isPreserved());
            assertFalse(
                    shelf.mBoundCachePreserver.shouldSkipOnMeasureForPreservedReattach(
                            AT_MOST_300, EXACT_200, 300, 200));
            assertEquals(0, shelf.mBoundCachePreserver.consumeOnLayoutReuseMode(false, 300, 200));
            ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
            shelf.scrollForInput(-140);
            ParchmentViewTestFixtures.layoutExactly(wrapper, 300, 200);
            ParentBoundCachePreserver.enterParentBoundCache(wrapper);
            mRoot.removeView(wrapper);
            assertTrue(shelf.mBoundCachePreserver.isPreserved());
            ParentBoundCachePreserver.teardownParentBoundCache(wrapper);
            assertFalse(shelf.mBoundCachePreserver.isPreserved());
        }
    }

    @Test
    public void validateSnapshotRejectsMutationsEnvironmentDriftAndShelfBindingMismatch() {
        final FrameLayout wrapper = new FrameLayout(mActivity);
        final MutableRows rows = new MutableRows(12, true);
        final AbstractAdapterView<?, ?> shelf = mountShelf(rows, wrapper);

        // 1. Data-set invalidation while detached invalidates snapshot.
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        assertTrue(shelf.mBoundCachePreserver.isPreserved());
        rows.notifyDataSetChanged();
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());

        // 2. Silent adapter count mutation invalidates snapshot on reattach.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        rows.mCount = 5;
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());
        rows.mCount = 12;

        // 3. Silent stable-id flag change invalidates snapshot.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        rows.mHasStableIds = false;
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());
        rows.mHasStableIds = true;

        // 4. Silent view-type drift invalidates snapshot.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        rows.mTypeOffset = 1;
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());
        rows.mTypeOffset = 0;

        // 5. Silent stable-id drift invalidates snapshot.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        rows.mFirstId = 99L;
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());
        rows.mFirstId = 0L;

        // 6. Configuration drift (fontScale / densityDpi / uiMode / layoutDirection) invalidates
        // snapshot.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        final Configuration config = mActivity.getResources().getConfiguration();
        final float origFontScale = config.fontScale;
        final int origDpi = config.densityDpi;
        final int origUiMode = config.uiMode;
        config.fontScale = origFontScale + 0.5f;
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());
        config.fontScale = origFontScale;

        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        config.densityDpi = origDpi + 40;
        assertFalse(
                shelf.mBoundCachePreserver.onAttachedToWindow(
                        shelf.sceneLayout(), shelf.mDetachedHost));
        config.densityDpi = origDpi;

        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        config.uiMode = origUiMode ^ Configuration.UI_MODE_NIGHT_YES;
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());
        config.uiMode = origUiMode;

        // 7. LayoutDirection change invalidates snapshot.
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        shelf.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                shelf.mBoundCachePreserver.prepareForParentReattach());
        shelf.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
    }

    @Test
    public void preAttachReuseModeAttachAnimationAndDetachedAdapterSwapCovered() {
        final FrameLayout wrapper = new FrameLayout(mActivity);
        final MutableRows rows = new MutableRows(12, true);
        final AbstractAdapterView<?, ?> shelf = mountShelf(rows, wrapper);
        final LayoutManager<?> lm = shelf.sceneLayout();
        final AdapterViewManager avm = shelf.mAdapterViewInitializer.getAdapterViewManager();

        // Record clean pre-attach snapshot and mark attach animation (deferredLayoutDepth=0 vs 1).
        shelf.mBoundCachePreserver.recordCleanPreAttachSnapshot(300, 200, lm, avm);
        shelf.mBoundCachePreserver.markAttachAnimationIfClean(avm, lm, 1);
        assertEquals(0, shelf.mBoundCachePreserver.consumeOnLayoutReuseMode(false, 300, 200));

        shelf.mBoundCachePreserver.recordCleanPreAttachSnapshot(300, 200, lm, avm);
        shelf.mBoundCachePreserver.markAttachAnimationIfClean(avm, lm, 0);
        assertEquals(1, shelf.mBoundCachePreserver.consumeOnLayoutReuseMode(false, 300, 200));

        // Changed=true, padding mismatch, size mismatch, or config drift prevents reuse mode 1.
        shelf.mBoundCachePreserver.recordCleanPreAttachSnapshot(300, 200, lm, avm);
        shelf.mBoundCachePreserver.markAttachAnimationIfClean(avm, lm, 0);
        assertEquals(0, shelf.mBoundCachePreserver.consumeOnLayoutReuseMode(true, 300, 200));

        shelf.mBoundCachePreserver.recordCleanPreAttachSnapshot(300, 200, lm, avm);
        shelf.mBoundCachePreserver.markAttachAnimationIfClean(avm, lm, 0);
        shelf.setPadding(4, 0, 0, 0);
        assertEquals(0, shelf.mBoundCachePreserver.consumeOnLayoutReuseMode(false, 300, 200));
        shelf.setPadding(0, 0, 0, 0);

        shelf.mBoundCachePreserver.recordCleanPreAttachSnapshot(300, 200, lm, avm);
        shelf.mBoundCachePreserver.markAttachAnimationIfClean(avm, lm, 0);
        final Configuration config = mActivity.getResources().getConfiguration();
        final float origScale = config.fontScale;
        config.fontScale = origScale + 0.25f;
        assertEquals(0, shelf.mBoundCachePreserver.consumeOnLayoutReuseMode(false, 300, 200));
        config.fontScale = origScale;

        // Clear helpers and onAdapterSwap while detached & preserved (preserveRecycledViews false
        // vs true).
        shelf.mBoundCachePreserver.clearOnRequestLayout(true);
        shelf.mBoundCachePreserver.clearOnRequestLayout(false);
        shelf.mBoundCachePreserver.clearForDeferredRequest();
        shelf.mBoundCachePreserver.clearCleanPreAttach();

        ParchmentViewTestFixtures.layoutExactly(wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        assertTrue(shelf.mBoundCachePreserver.isPreserved());
        shelf.mBoundCachePreserver.onAdapterSwap(false, lm);
        assertFalse(shelf.mBoundCachePreserver.isPreserved());

        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        assertTrue(shelf.mBoundCachePreserver.isPreserved());
        shelf.mBoundCachePreserver.onAdapterSwap(true, lm);
        assertFalse(shelf.mBoundCachePreserver.isPreserved());
        assertTrue(lm.mDetached);

        // ShelfStateStore mismatch branch in validateSnapshot.
        final SharedTestViews.HorizontalListView typedShelf =
                new SharedTestViews.HorizontalListView(mActivity);
        typedShelf.setItemViewCacheSize(4);
        wrapper.removeAllViews();
        wrapper.addView(typedShelf, new FrameLayout.LayoutParams(300, 200));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, wrapper, 300, 200);
        final ShelfStateStore store = new ShelfStateStore();
        store.bind(1L, typedShelf, rows);
        ParchmentViewTestFixtures.layoutExactly(wrapper, 300, 200);
        ParentBoundCachePreserver.enterParentBoundCache(wrapper);
        mRoot.removeView(wrapper);
        final AbstractAdapterView<?, ?> typedBase = typedShelf;
        assertTrue(typedBase.mBoundCachePreserver.isPreserved());
        store.forget(1L);
        assertEquals(
                LayoutManager.REATTACH_REBUILD,
                typedBase.mBoundCachePreserver.prepareForParentReattach());
    }
}
