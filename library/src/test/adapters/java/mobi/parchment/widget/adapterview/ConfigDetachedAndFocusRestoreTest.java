// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.LocaleList;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Locale;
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
public class ConfigDetachedAndFocusRestoreTest {

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void
            configAndStateCoordinatorCoversAllVisualDriftDimensionsSaveRestoreAndParallaxNotify() {
        final ParallaxView stage = new ParallaxView(mActivity);
        final SharedTestViews.VerticalListView<BaseAdapter> bg =
                new SharedTestViews.VerticalListView<>(mActivity);
        bg.setAdapter(SharedTestAdapters.FixedRows.stable(6, 200, 300));
        final SharedTestViews.VerticalListView<BaseAdapter> fg =
                new SharedTestViews.VerticalListView<>(mActivity);
        fg.setAdapter(SharedTestAdapters.FixedRows.stable(12, 200, 100));
        stage.addView(bg);
        stage.addView(fg);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, stage, 200, 300);

        final AbstractAdapterView<?, ?> fgHost = fg;
        final AbstractAdapterView<?, ?> bgHost = bg;
        final CollectionConfigAndStateCoordinator fgCoord =
                new CollectionConfigAndStateCoordinator(fgHost, mActivity);
        final CollectionConfigAndStateCoordinator bgCoord =
                new CollectionConfigAndStateCoordinator(bgHost, mActivity);

        // Null and unchanged config are no-ops.
        fgCoord.onConfigurationChanged(null);
        final Configuration base = new Configuration(mActivity.getResources().getConfiguration());
        fgCoord.onConfigurationChanged(base);

        // Each visual dimension triggers rebuildForConfigurationChange (active + passive host
        // inside ParallaxStage!).
        final Configuration uiMode = new Configuration(base);
        uiMode.uiMode ^= Configuration.UI_MODE_NIGHT_YES;
        fgCoord.onConfigurationChanged(uiMode);
        bgCoord.onConfigurationChanged(uiMode);

        final Configuration font = new Configuration(uiMode);
        font.fontScale = uiMode.fontScale + 0.5f;
        fgCoord.onConfigurationChanged(font);

        final Configuration dpi = new Configuration(font);
        dpi.densityDpi = font.densityDpi + 80;
        fgCoord.onConfigurationChanged(dpi);

        final Configuration orient = new Configuration(dpi);
        orient.orientation =
                dpi.orientation == Configuration.ORIENTATION_LANDSCAPE
                        ? Configuration.ORIENTATION_PORTRAIT
                        : Configuration.ORIENTATION_LANDSCAPE;
        fgCoord.onConfigurationChanged(orient);

        final Configuration screenLayout = new Configuration(orient);
        screenLayout.screenLayout ^= Configuration.SCREENLAYOUT_LONG_YES;
        fgCoord.onConfigurationChanged(screenLayout);

        final Configuration locale = new Configuration(screenLayout);
        locale.setLocales(new LocaleList(Locale.FRANCE));
        fgCoord.onConfigurationChanged(locale);

        // Re-layout after configuration rebuilds, then save/restore state both without and with
        // CheckedItems!
        ParchmentViewTestFixtures.layoutExactly(stage, 200, 300);
        final Bundle customSuper = new Bundle();
        customSuper.putString("k", "v");
        final Parcelable plainSaved = fgCoord.onSaveInstanceState(customSuper);
        assertNotNull(plainSaved);
        assertEquals(customSuper, fgCoord.unwrapSuperState(plainSaved));
        fgCoord.finishRestoreInstanceState(plainSaved);

        fg.setMultiSelectEnabled(true);
        fgHost.mCheckedItems.set(0, true);
        final Parcelable checkedSaved = fgCoord.onSaveInstanceState(customSuper);
        assertTrue(checkedSaved instanceof CheckedItemsState);
        assertEquals(customSuper, fgCoord.unwrapSuperState(checkedSaved));
        fgCoord.finishRestoreInstanceState(checkedSaved);

        fgCoord.clearRecycledViews();
    }

    @Test
    public void detachedChildHostCoversTemporaryDetachReattachCleanupAnimationAndFocusAnchor() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        list.setAdapter(SharedTestAdapters.FixedRows.stable(10, 200, 100).withFocusable(true));
        list.setMultiSelectEnabled(true);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final AbstractAdapterView<?, ?> host = list;
        final CollectionDetachedChildHost detachedHost = host.mDetachedHost;
        assertTrue(detachedHost.isEmpty());
        assertFalse(detachedHost.isFinishingDetachedViews());

        // Temporary detach of focused child -> reattach via addViewInAdapterView -> detach again ->
        // finishDetachedView!
        final View child0 = list.getChildAt(0);
        child0.requestFocus();
        detachedHost.detachViewForLayout(child0, RemovalReason.SCROLL_OFF);
        assertFalse(detachedHost.isEmpty());
        assertTrue(detachedHost.addViewInAdapterView(child0, 0, child0.getLayoutParams()));
        assertTrue(detachedHost.isEmpty());

        // Detach and finalize via runScheduleCleanup + runCleanup + finishDetachedView!
        child0.requestFocus();
        detachedHost.detachViewForLayout(child0, RemovalReason.SCROLL_OFF);
        detachedHost.runScheduleCleanup();
        detachedHost.runCleanup();
        assertTrue(detachedHost.isEmpty());

        // Transient state or legacy animation forces immediate removeViewInAdapterView!
        final View child1 = list.getChildAt(0);
        child1.setHasTransientState(true);
        detachedHost.detachViewForLayout(child1, RemovalReason.SCROLL_OFF);
        assertTrue(detachedHost.isEmpty());

        // Finish detached view when not in list is a safe no-op; also test removeViewInAdapterView
        // on temporarily detached child.
        detachedHost.finishDetachedView(new View(mActivity));
        final View child2 = list.getChildAt(0);
        if (child2 != null) {
            detachedHost.detachViewForLayout(child2, RemovalReason.UPDATE_REBUILD);
            detachedHost.removeViewInAdapterView(child2);
            assertTrue(detachedHost.isEmpty());
        }

        // Animated child on passive host clears animation cleanly.
        host.mPassive = true;
        final View extra = new View(mActivity);
        extra.setAnimation(new AlphaAnimation(1f, 0f));
        detachedHost.detachViewForLayout(extra, RemovalReason.SCROLL_OFF);
        assertNull(extra.getAnimation());
        host.mPassive = false;
    }

    @Test
    public void focusRestoreCoordinatorCoversUpdateRemapRemovedFallbackDescendantIdAndShelfFocus() {
        final SharedTestViews.VerticalListView<BaseAdapter> list =
                new SharedTestViews.VerticalListView<>(mActivity);
        final int buttonId = View.generateViewId();
        final BaseAdapter adapter =
                new BaseAdapter() {
                    @Override
                    public int getCount() {
                        return 12;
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
                    public View getView(final int position, final View cv, final ViewGroup parent) {
                        final FrameLayout box =
                                cv instanceof FrameLayout
                                        ? (FrameLayout) cv
                                        : new FrameLayout(parent.getContext());
                        box.setLayoutParams(new ViewGroup.LayoutParams(200, 100));
                        box.setFocusable(true);
                        if (box.getChildCount() == 0) {
                            final View inner = new View(parent.getContext());
                            inner.setId(buttonId);
                            inner.setFocusable(true);
                            box.addView(inner, new FrameLayout.LayoutParams(80, 40));
                        }
                        return box;
                    }
                };
        list.setAdapter(adapter);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);

        final AbstractAdapterView<?, ?> host = list;
        final LayoutManager<?> lm = host.sceneLayout();
        final FocusRestoreCoordinator<?> frc = lm.mFocus;

        // Focus inner descendant, capture focus restore state, remap on move, and restore to
        // descendant ID!
        final View row1 = list.getChildAt(1);
        final View inner1 = row1.findViewById(buttonId);
        inner1.requestFocus();
        final UpdateTarget target = UpdateTarget.forDrawnView(row1, lm);
        frc.captureFocusRestoreState(target);
        assertEquals(1, frc.getFocusPositionToRestore());
        assertEquals(buttonId, frc.focusedDescendantIdState());
        frc.remapFocusTarget(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return true;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return previous;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return UNCHANGED;
                    }
                },
                false);
        assertTrue(frc.applyDeferredFocusLookup());
        list.clearFocus();
        frc.restoreFocusAfterUpdate();
        assertTrue(row1.hasFocus());

        // Removed item focus fallback path!
        frc.captureFocusRestoreState(UpdateTarget.forDrawnView(row1, lm));
        frc.remapFocusTarget(
                new AdapterUpdate() {
                    @Override
                    public boolean changesStructure() {
                        return true;
                    }

                    @Override
                    public int mapPosition(final int previous) {
                        return LayoutManager.INVALID_POSITION;
                    }

                    @Override
                    public Object payloadAt(final int position) {
                        return UNCHANGED;
                    }

                    @Override
                    public int changedStart() {
                        return 1;
                    }
                },
                false);
        list.clearFocus();
        frc.restoreFocusAfterUpdate();
        assertTrue(list.hasFocus());

        // Shelf focus remember / commit / request (drawn & off-screen scroll-in) / remap / clear!
        frc.rememberShelfFocus(row1, inner1);
        assertTrue(frc.hasRememberedShelfFocus());
        assertEquals(buttonId, frc.shelfDescendantId());
        assertTrue(frc.requestShelfFocus(View.FOCUS_FORWARD, null, null));

        // Off-screen shelf focus position (pos 8) triggers adjacentFocusScrollDelta scroll-in!
        frc.setShelfFocus(new UpdateTarget(8, 508L), buttonId);
        frc.requestShelfFocus(View.FOCUS_FORWARD, null, null);
        frc.remapShelfFocus(null);
        frc.setRestoreShelfFocus(true);
        frc.commitShelfFocus();
        frc.clearShelfFocus();
        assertFalse(frc.hasRememberedShelfFocus());
        frc.clearUpdateFocus();
        assertEquals(LayoutManager.INVALID_POSITION, frc.getFocusPositionToRestore());
    }
}
