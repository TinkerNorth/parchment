// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ApplicationProvider;
import java.util.Arrays;
import java.util.Collections;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SceneGeometryCacheTest {
    private static final int VIEWPORT = 200;
    private static final int STEADY_FRAMES = 100;

    private final Context mContext = ApplicationProvider.getApplicationContext();

    @Test
    public void handoffPredictionReadsOnlyKnownGeometryAndReleasesTheGuard() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        preparePassive(plane, new PlainRows(400));
        final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
        final ParallaxProjection projection = new ParallaxProjection();
        final ParallaxOptions isolated =
                new ParallaxOptions.Builder()
                        .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                        .build();
        assertThat(
                        projection.resolve(
                                geometry, 0, -199, SnapPosition.center, geometry, isolated, false))
                .isTrue();
        assertThat(projection.handoffDistancePx(1)).isEqualTo(Double.POSITIVE_INFINITY);
        assertThat(geometry.extent(1)).isEqualTo(400L);
        assertThat(projection.handoffDistancePx(1)).isEqualTo(101.0);
    }

    @Test
    public void fixedExtentIndexIsPreparedOnceAcrossOneHundredSteadyFrames() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final CountingFixedRows rows = new CountingFixedRows(100);
        preparePassive(plane, rows);
        rows.mExtentReads = 0;

        final SceneGeometry<?> first = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(first.indexed()).isTrue();
        assertThat(first.distance(0, 500, false)).isEqualTo(50000L);
        assertThat(rows.mExtentReads).isEqualTo(2);
        plane.placeScene(0, 0, false, false, 100);

        for (int frame = 1; frame < STEADY_FRAMES; frame++) {
            final int before = rows.mExtentReads;
            final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
            assertThat(geometry.indexed()).isTrue();
            assertThat(geometry.distance(frame, frame + 500, false)).isEqualTo(50000L);
            assertThat(geometry.extent(frame + 500)).isEqualTo(100L);
            assertThat(rows.mExtentReads - before).isEqualTo(1);
            plane.placeScene(frame, -15, false, false, 100);
        }
        assertThat(rows.mExtentReads).isEqualTo(STEADY_FRAMES + 1);
    }

    @Test
    public void prefixItemExtentIndexIsPreparedOnceWithoutRescanningAcrossOneHundredFrames() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final CountingPrefixRows rows = new CountingPrefixRows();
        preparePassive(plane, rows);
        rows.mGenerationReads = 0;
        rows.mPrefixReads = 0;

        final SceneGeometry<?> first = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(first.indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(2);
        assertThat(rows.mPrefixReads).isEqualTo(2);
        plane.placeScene(0, 0, false, false, 100);

        for (int frame = 1; frame < STEADY_FRAMES; frame++) {
            final int genBefore = rows.mGenerationReads;
            final int prefixBefore = rows.mPrefixReads;
            final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
            assertThat(geometry.indexed()).isTrue();
            assertThat(rows.mGenerationReads - genBefore).isEqualTo(1);
            assertThat(rows.mPrefixReads - prefixBefore).isZero();
            assertThat(geometry.distance(frame, frame + 200, false))
                    .isEqualTo(rows.expectedPrefix(frame + 200) - rows.expectedPrefix(frame));
            plane.placeScene(frame, -10, false, false, 100);
        }
        assertThat(rows.mGenerationReads).isEqualTo(STEADY_FRAMES + 1);
    }

    @Test
    public void scalarItemExtentIndexIsPreparedOnceAcrossOneHundredSteadyFrames() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final CountingScalarRows rows = new CountingScalarRows();
        preparePassive(plane, rows);
        rows.mGenerationReads = 0;
        rows.mItemExtentReads = 0;

        final SceneGeometry<?> first = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(first.indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(2);
        final long expectedDistance = rows.expectedDistance(0, 50);
        assertThat(first.distance(0, 50, false)).isEqualTo(expectedDistance);
        assertThat(rows.mItemExtentReads).isEqualTo(50);

        for (int frame = 1; frame < STEADY_FRAMES; frame++) {
            final int genBefore = rows.mGenerationReads;
            final int extentBefore = rows.mItemExtentReads;
            final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
            assertThat(geometry.indexed()).isTrue();
            assertThat(geometry.distance(0, 50, false)).isEqualTo(expectedDistance);
            assertThat(rows.mGenerationReads - genBefore).isEqualTo(1);
            assertThat(rows.mItemExtentReads - extentBefore).isZero();
        }
        assertThat(rows.mGenerationReads).isEqualTo(STEADY_FRAMES + 1);
    }

    @Test
    public void gridPatternViewMaintainsIndexedDistancesAcrossOneHundredSteadyFrames() {
        final GridPatternView<BaseAdapter> pattern = new GridPatternView<>(mContext);
        pattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1)));
        final AbstractAdapterView<BaseAdapter, ?> plane = pattern;
        preparePassive(plane, new PlainRows(100));

        for (int frame = 0; frame < STEADY_FRAMES; frame++) {
            final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
            assertThat(geometry.indexed()).isTrue();
            assertThat(geometry.distance(frame, frame + 100, false)).isEqualTo(10000L);
            plane.placeScene(frame, -10, false, false, 100);
        }
        assertThat(plane.getChildCount()).isPositive();
    }

    @Test
    public void preparePixelIndexIsCalledOncePerInvalidationCycleAcrossAllTriggers() {
        final FrameLayout host = new FrameLayout(mContext);
        final AdapterViewManager manager = new AdapterViewManager();
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        false, false, false, 0, SnapPosition.center, true, 0, false, false, true);
        final CountingLayoutManager layout = new CountingLayoutManager(host, manager, attributes);
        final LayoutManager<?> managerBase = layout;
        final PlainRows rows = new PlainRows(100);
        managerBase.replaceAdapter(rows);
        managerBase.mPassive.setPassive(true);
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        host.measure(spec, spec);
        host.layout(0, 0, VIEWPORT, VIEWPORT);
        managerBase.measure(host, spec, spec);

        for (int frame = 0; frame < STEADY_FRAMES; frame++) {
            final SceneGeometry<?> geometry = managerBase.mPassive.sceneGeometry();
            assertThat(geometry.indexed()).isTrue();
            assertThat(geometry.distance(0, 20, false)).isEqualTo(2000L);
        }
        assertThat(layout.mPrepareCalls).isEqualTo(1);

        managerBase.measure(host, spec, spec);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(2);

        final int wider = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
        host.measure(wider, spec);
        host.layout(0, 0, 240, VIEWPORT);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(3);

        host.setPadding(0, 12, 0, 8);
        host.measure(wider, spec);
        host.layout(0, 0, 240, VIEWPORT);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(4);

        layout.mSpacing = 10;
        final SceneGeometry<?> respaced = managerBase.mPassive.sceneGeometry();
        assertThat(respaced.indexed()).isTrue();
        assertThat(respaced.distance(0, 20, false)).isEqualTo(2200L);
        assertThat(layout.mPrepareCalls).isEqualTo(5);

        managerBase.mSnap.setCellSnapAlignment(new SnapAlignment(0.5, 0.5, 0));
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(6);

        rows.notifyDataSetChanged();
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(7);

        layout.mHintGeneration++;
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(8);

        layout.mIndexCurrent = false;
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(9);

        managerBase.invalidatePixelIndex();
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(10);

        host.requestLayout();
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(11);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(12);
        host.layout(0, 0, 240, VIEWPORT);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(13);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(13);

        final SceneGeometry<?> observing = managerBase.mPassive.sceneGeometry();
        final long generationBefore = observing.generation();
        observing.observe(3, 75);
        assertThat(observing.generation()).isNotEqualTo(generationBefore);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isFalse();
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isFalse();
        assertThat(layout.mPrepareCalls).isEqualTo(13);

        layout.mHintGeneration++;
        layout.mItemSize = 75;
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(14);
    }

    @Test
    public void unindexedResultRemainsCachedUntilAnInvalidationTriggerRuns() {
        final FrameLayout host = new FrameLayout(mContext);
        final AdapterViewManager manager = new AdapterViewManager();
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        false, false, false, 0, SnapPosition.center, true, 0, false, false, true);
        final CountingLayoutManager layout = new CountingLayoutManager(host, manager, attributes);
        final LayoutManager<?> managerBase = layout;
        layout.mCanIndex = false;
        managerBase.replaceAdapter(new PlainRows(100));
        managerBase.mPassive.setPassive(true);
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        host.measure(spec, spec);
        host.layout(0, 0, VIEWPORT, VIEWPORT);
        managerBase.measure(host, spec, spec);

        for (int frame = 0; frame < STEADY_FRAMES; frame++) {
            assertThat(managerBase.mPassive.sceneGeometry().indexed()).isFalse();
        }
        assertThat(layout.mPrepareCalls).isEqualTo(1);

        layout.mCanIndex = true;
        layout.mHintGeneration++;
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(2);
    }

    @Test
    public void listViewRevalidatesOnMeasurePaddingAdapterUpdatesAndChildLayoutRequest() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final CountingPrefixRows rows = new CountingPrefixRows();
        preparePassive(plane, rows);
        rows.mGenerationReads = 0;
        rows.mPrefixReads = 0;

        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(2);
        assertThat(rows.mPrefixReads).isEqualTo(2);

        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        plane.forceLayout();
        plane.measure(spec, spec);
        plane.layout(0, 0, VIEWPORT, VIEWPORT);
        rows.mGenerationReads = 0;
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(2);

        plane.setPadding(0, 16, 0, 16);
        plane.measure(spec, spec);
        plane.layout(0, 0, VIEWPORT, VIEWPORT);
        rows.mGenerationReads = 0;
        rows.mPrefixReads = 0;
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(3);
        assertThat(rows.mPrefixReads).isEqualTo(2);

        rows.mGenerationReads = 0;
        rows.mPrefixReads = 0;
        rows.notifyItemRangeChanged(5, 1, null);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(2);
        assertThat(rows.mPrefixReads).isEqualTo(2);

        rows.mGenerationReads = 0;
        rows.mPrefixReads = 0;
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(1);
        assertThat(rows.mPrefixReads).isZero();

        rows.mGenerationReads = 0;
        rows.mPrefixReads = 0;
        rows.notifyDataSetChanged();
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(rows.mGenerationReads).isEqualTo(2);
        assertThat(rows.mPrefixReads).isEqualTo(2);

        final CountingPrefixRows replacement = new CountingPrefixRows();
        plane.setAdapter(replacement);
        plane.measure(spec, spec);
        plane.layout(0, 0, VIEWPORT, VIEWPORT);
        replacement.mGenerationReads = 0;
        replacement.mPrefixReads = 0;
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(replacement.mGenerationReads).isEqualTo(2);
        assertThat(replacement.mPrefixReads).isEqualTo(2);

        final AbstractAdapterView<BaseAdapter, ?> active = new ListView<>(mContext);
        final CountingPrefixRows activeRows = new CountingPrefixRows();
        active.setAdapter(activeRows);
        active.measure(spec, spec);
        active.layout(0, 0, VIEWPORT, VIEWPORT);
        assertThat(active.getChildCount()).isPositive();
        assertThat(active.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();

        activeRows.mGenerationReads = 0;
        assertThat(active.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(activeRows.mGenerationReads).isEqualTo(1);

        active.getChildAt(0).requestLayout();
        assertThat(active.sceneLayout().mPassive.sceneGeometry().indexed()).isFalse();

        active.measure(spec, spec);
        active.layout(0, 0, VIEWPORT, VIEWPORT);
        assertThat(active.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
    }

    @Test
    public void disagreedFixedAndVariableHintsStayDisabledUntilHintGenerationChanges() {
        final AbstractAdapterView<BaseAdapter, ?> fixedPlane = new ListView<>(mContext);
        final CountingFixedRows fixedRows = new CountingFixedRows(100);
        fixedRows.mHint = 150;
        preparePassive(fixedPlane, fixedRows);
        final SceneGeometry<?> fixedGeometry = fixedPlane.sceneLayout().mPassive.sceneGeometry();
        assertThat(fixedGeometry.extent(20)).isEqualTo(150L);
        final long fixedGeneration = fixedGeometry.generation();
        fixedPlane.placeScene(20, 0, true, false, 100);
        assertThat(fixedPlane.getChildCount()).isZero();
        assertThat(fixedGeometry.generation()).isNotEqualTo(fixedGeneration);

        fixedRows.mExtentReads = 0;
        for (int frame = 0; frame < 5; frame++) {
            assertThat(fixedPlane.sceneLayout().mPassive.sceneGeometry().indexed()).isFalse();
        }
        assertThat(fixedRows.mExtentReads).isEqualTo(5);

        fixedRows.mHint = 100;
        fixedRows.mExtentReads = 0;
        final SceneGeometry<?> recoveredFixed = fixedPlane.sceneLayout().mPassive.sceneGeometry();
        assertThat(recoveredFixed.indexed()).isTrue();
        assertThat(recoveredFixed.distance(20, 520, false)).isEqualTo(50000L);
        assertThat(fixedRows.mExtentReads).isEqualTo(2);

        final AbstractAdapterView<BaseAdapter, ?> prefixPlane = new ListView<>(mContext);
        final StalePrefixRows prefixRows = new StalePrefixRows();
        preparePassive(prefixPlane, prefixRows);
        final SceneGeometry<?> prefixGeometry = prefixPlane.sceneLayout().mPassive.sceneGeometry();
        assertThat(prefixGeometry.indexed()).isTrue();
        final long prefixGeneration = prefixGeometry.generation();
        prefixPlane.placeScene(0, 0, false, false, 100);
        assertThat(prefixPlane.getChildCount()).isZero();
        assertThat(prefixGeometry.generation()).isNotEqualTo(prefixGeneration);

        prefixRows.mGenerationReads = 0;
        prefixRows.mPrefixReads = 0;
        for (int frame = 0; frame < 5; frame++) {
            assertThat(prefixPlane.sceneLayout().mPassive.sceneGeometry().indexed()).isFalse();
        }
        assertThat(prefixRows.mGenerationReads).isEqualTo(5);
        assertThat(prefixRows.mPrefixReads).isZero();

        prefixRows.mReportedSize = 150;
        prefixRows.mGeneration++;
        final SceneGeometry<?> recoveredPrefix = prefixPlane.sceneLayout().mPassive.sceneGeometry();
        assertThat(recoveredPrefix.indexed()).isTrue();
        assertThat(recoveredPrefix.distance(0, 100, false)).isEqualTo(15000L);
    }

    @Test
    public void scrollingIntoDisagreeingFixedExtentRowDropsIndexAndBumpsGeneration() {
        final CountingFixedRows rows = new CountingFixedRows(100);
        rows.mOutlierPosition = 5;
        rows.mOutlierSize = 140;
        final AbstractAdapterView<BaseAdapter, ?> plane = attachActiveList(rows);

        final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(geometry.indexed()).isTrue();
        assertThat(geometry.distance(0, 10, false)).isEqualTo(1000L);
        final long generationBefore = geometry.generation();

        for (int step = 0; step < 4; step++) {
            plane.scrollByPixels(100);
        }

        assertThat(geometry.generation()).isNotEqualTo(generationBefore);
        final SceneGeometry<?> updated = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(updated.indexed()).isFalse();
        assertThat(updated.distance(0, 10, true)).isEqualTo(1040L);
    }

    @Test
    public void
            scalarItemExtentObservesUnmaterializedScrolledRowAndInvalidatesOnWidespreadMismatch() {
        final OutlierScalarRows unmaterializedOutliers = new OutlierScalarRows(100, 6, 7, 135);
        final AbstractAdapterView<BaseAdapter, ?> patched =
                attachActiveList(unmaterializedOutliers);
        patched.scrollToPositionWithOffset(4, 0);
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        patched.forceLayout();
        patched.measure(spec, spec);
        patched.layout(0, 0, VIEWPORT, VIEWPORT);
        final SceneGeometry<?> patchedGeometry = patched.sceneLayout().mPassive.sceneGeometry();
        assertThat(patchedGeometry.indexed()).isTrue();

        patched.scrollByPixels(150);

        final SceneGeometry<?> afterPatch = patched.sceneLayout().mPassive.sceneGeometry();
        assertThat(afterPatch.indexed()).isTrue();
        assertThat(afterPatch.distance(0, 10, false)).isEqualTo(1070L);

        final OutlierScalarRows widespread = new OutlierScalarRows(100, 2, 12, 35);
        final AbstractAdapterView<BaseAdapter, ?> broken = attachActiveList(widespread);
        final SceneGeometry<?> brokenGeometry = broken.sceneLayout().mPassive.sceneGeometry();
        assertThat(brokenGeometry.indexed()).isTrue();
        final long generationBefore = brokenGeometry.generation();

        broken.scrollByPixels(200);

        assertThat(brokenGeometry.generation()).isNotEqualTo(generationBefore);
        final SceneGeometry<?> afterInvalidation = broken.sceneLayout().mPassive.sceneGeometry();
        assertThat(afterInvalidation.indexed()).isFalse();
        assertThat(afterInvalidation.distance(2, 8, true)).isEqualTo(210L);
    }

    @Test
    public void prefixItemExtentIndexHealsMoreThanFourSparseStaleRowsAcrossSteadyFrames() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final SparseStalePrefixRows rows = new SparseStalePrefixRows();
        preparePassive(plane, rows);

        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        rows.mGenerationReads = 0;

        for (int index = 0; index < 6; index++) {
            final int position = index * 10;
            final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
            assertThat(geometry.indexed()).isTrue();
            plane.placeScene(position, 0, true, false, 100);
            assertThat(plane.getChildCount()).isEqualTo(1);
        }

        assertThat(rows.mGenerationReads).isEqualTo(6);
        final SceneGeometry<?> finalGeometry = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(finalGeometry.indexed()).isTrue();
        assertThat(finalGeometry.distance(0, 60, false)).isEqualTo(6150L);
    }

    @Test
    public void dualProviderAdapterDetectsChangesInEitherFixedOrVariableHints() {
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(mContext);
        final DualProviderRows rows = new DualProviderRows();
        rows.mFixedHint = 100;
        rows.mVariableSize = 80;
        preparePassive(plane, rows);

        final SceneGeometry<?> first = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(first.indexed()).isTrue();
        assertThat(first.distance(0, 10, false)).isEqualTo(1000L);

        rows.mFixedReads = 0;
        rows.mVariableGenReads = 0;
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(rows.mFixedReads).isEqualTo(1);
        assertThat(rows.mVariableGenReads).isEqualTo(1);

        rows.mFixedHint = 120;
        final SceneGeometry<?> resizedFixed = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(resizedFixed.indexed()).isTrue();
        assertThat(resizedFixed.distance(0, 10, false)).isEqualTo(1200L);

        rows.mFixedHint = 0;
        final SceneGeometry<?> switchedVariable = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(switchedVariable.indexed()).isTrue();
        assertThat(switchedVariable.distance(0, 10, false)).isEqualTo(800L);

        rows.mVariableSize = 90;
        rows.mVariableGen++;
        final SceneGeometry<?> updatedVariable = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(updatedVariable.indexed()).isTrue();
        assertThat(updatedVariable.distance(0, 10, false)).isEqualTo(900L);

        rows.mFixedHint = 110;
        final SceneGeometry<?> restoredFixed = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(restoredFixed.indexed()).isTrue();
        assertThat(restoredFixed.distance(0, 10, false)).isEqualTo(1100L);
    }

    @Test
    public void gridPatternViewDefinitionMutationsInvalidateSceneGeometryAndClearStaleExtents() {
        final GridPatternView<BaseAdapter> pattern = new GridPatternView<>(mContext);
        pattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(1, 0, 1, 1)));
        final AbstractAdapterView<BaseAdapter, ?> plane = pattern;
        preparePassive(plane, new PlainRows(100));

        final SceneGeometry<?> geometry = plane.sceneLayout().mPassive.sceneGeometry();
        assertThat(geometry.indexed()).isTrue();
        assertThat(geometry.extent(0)).isEqualTo(400L);
        plane.placeScene(0, 0, true, false, 100);
        assertThat(plane.getChildCount()).isPositive();

        final long genBeforeAdd = geometry.generation();
        pattern.add(
                Arrays.asList(
                        new GridPatternItemDefinition(0, 0, 1, 1),
                        new GridPatternItemDefinition(0, 1, 1, 1)));
        assertThat(geometry.generation()).isNotEqualTo(genBeforeAdd);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().extent(1)).isEqualTo(100L);

        final long genBeforeClear = geometry.generation();
        pattern.clear();
        assertThat(geometry.generation()).isNotEqualTo(genBeforeClear);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().extent(0)).isEqualTo(200L);

        final long genBeforeSet = geometry.generation();
        final GridPatternLayoutManager gridLayout = (GridPatternLayoutManager) plane.sceneLayout();
        gridLayout.setGridPatternGroupDefinitions(
                Collections.singletonList(
                        new GridPatternGroupDefinition(
                                true,
                                Arrays.asList(
                                        new GridPatternItemDefinition(0, 0, 1, 1),
                                        new GridPatternItemDefinition(0, 1, 1, 1)))));
        assertThat(geometry.generation()).isNotEqualTo(genBeforeSet);
        assertThat(plane.sceneLayout().mPassive.sceneGeometry().extent(0)).isEqualTo(100L);
    }

    @Test
    public void asymmetricPaddingSwapLayoutDirectionConfigurationAndActiveReplayInvalidateIndex() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        activity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final FrameLayout host = new FrameLayout(activity);
        activity.setContentView(host);
        final AdapterViewManager manager = new AdapterViewManager();
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        false, false, false, 0, SnapPosition.center, true, 0, false, false, true);
        final CountingLayoutManager layout = new CountingLayoutManager(host, manager, attributes);
        final LayoutManager<?> managerBase = layout;
        managerBase.replaceAdapter(new PlainRows(100));
        managerBase.mPassive.setPassive(true);
        host.setPadding(10, 0, 20, 0);
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        host.measure(spec, spec);
        host.layout(0, 0, VIEWPORT, VIEWPORT);
        managerBase.measure(host, spec, spec);

        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(1);

        host.setPadding(20, 0, 10, 0);
        host.layout(0, 0, VIEWPORT, VIEWPORT);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(2);

        host.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        host.layout(0, 0, VIEWPORT, VIEWPORT);
        assertThat(host.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(3);

        final AbstractAdapterView<BaseAdapter, ?> prefixPlane = new ListView<>(mContext);
        final CountingPrefixRows prefixRows = new CountingPrefixRows();
        preparePassive(prefixPlane, prefixRows);
        assertThat(prefixPlane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        prefixRows.mGenerationReads = 0;
        prefixRows.mPrefixReads = 0;
        assertThat(prefixPlane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(prefixRows.mGenerationReads).isEqualTo(1);
        assertThat(prefixRows.mPrefixReads).isZero();

        final Configuration config = prefixPlane.getResources().getConfiguration();
        final float originalFontScale = config.fontScale;
        try {
            config.fontScale = originalFontScale + 0.5f;
            prefixRows.mGenerationReads = 0;
            prefixRows.mPrefixReads = 0;
            assertThat(prefixPlane.sceneLayout().mPassive.sceneGeometry().indexed()).isTrue();
            assertThat(prefixRows.mGenerationReads).isEqualTo(3);
            assertThat(prefixRows.mPrefixReads).isEqualTo(2);
        } finally {
            config.fontScale = originalFontScale;
        }

        final AbstractAdapterView<BaseAdapter, ?> replayPlane =
                attachActiveList(new InvalidPrefixRows());
        final LayoutManager<?> replayLayout = replayPlane.sceneLayout();
        replayLayout.prepareFiniteSeek(false);
        replayPlane.scrollByPixels(400);
        assertThat(replayLayout.prepareFiniteSeek(true)).isTrue();
        assertThat(replayLayout.measuredIndexIsValid()).isTrue();
        assertThat(replayLayout.isScenePixelIndexCurrent()).isFalse();
        replayLayout.finishFiniteSeek();
    }

    @Test
    public void midProjectionIndexFailureInExtentAndDistanceBumpsGenerationAndAborts() {
        final FrameLayout host = new FrameLayout(mContext);
        final AdapterViewManager manager = new AdapterViewManager();
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        false, false, false, 0, SnapPosition.center, true, 0, false, false, true);
        final CountingLayoutManager layout = new CountingLayoutManager(host, manager, attributes);
        final LayoutManager<?> managerBase = layout;
        managerBase.replaceAdapter(new PlainRows(100));
        managerBase.mPassive.setPassive(true);
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        host.measure(spec, spec);
        host.layout(0, 0, VIEWPORT, VIEWPORT);
        managerBase.measure(host, spec, spec);

        final SceneGeometry<?> first = managerBase.mPassive.sceneGeometry();
        assertThat(first.indexed()).isTrue();
        final long genBeforeExtent = first.generation();
        layout.mFailStart = true;
        assertThat(first.extent(5)).isEqualTo(-1L);
        assertThat(first.generation()).isNotEqualTo(genBeforeExtent);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isFalse();

        layout.mFailStart = false;
        layout.mHintGeneration++;
        final SceneGeometry<?> second = managerBase.mPassive.sceneGeometry();
        assertThat(second.indexed()).isTrue();
        final long genBeforeDistance = second.generation();
        layout.mFailStart = true;
        assertThat(second.distance(0, 10, true)).isEqualTo(Long.MIN_VALUE);
        assertThat(second.generation()).isNotEqualTo(genBeforeDistance);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isFalse();
    }

    @Test
    public void reentrantMutationInsideHintGenerationAndPreparePixelIndexNeverCachesStaleState() {
        final FrameLayout host = new FrameLayout(mContext);
        final AdapterViewManager manager = new AdapterViewManager();
        final LayoutManagerAttributes attributes =
                new LayoutManagerAttributes(
                        false, false, false, 0, SnapPosition.center, true, 0, false, false, true);
        final CountingLayoutManager layout = new CountingLayoutManager(host, manager, attributes);
        final LayoutManager<?> managerBase = layout;
        final PlainRows rows = new PlainRows(100);
        managerBase.replaceAdapter(rows);
        managerBase.mPassive.setPassive(true);
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        host.measure(spec, spec);
        host.layout(0, 0, VIEWPORT, VIEWPORT);
        managerBase.measure(host, spec, spec);

        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(1);

        layout.mOnHintRead =
                new Runnable() {
                    @Override
                    public void run() {
                        layout.mOnHintRead = null;
                        rows.notifyDataSetChanged();
                    }
                };
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(2);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(2);

        final long genBeforeReconfigure = managerBase.mPassive.sceneGeometry().generation();
        layout.mOnHintRead =
                new Runnable() {
                    @Override
                    public void run() {
                        layout.mOnHintRead = null;
                        layout.mHintGeneration++;
                        managerBase.mSnap.setCellSnapAlignment(new SnapAlignment(0.25, 0.5, 0));
                    }
                };
        final SceneGeometry<?> afterReconfigure = managerBase.mPassive.sceneGeometry();
        assertThat(afterReconfigure.generation()).isNotEqualTo(genBeforeReconfigure);
        assertThat(afterReconfigure.indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(3);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(3);

        layout.mOnPrepare =
                new Runnable() {
                    @Override
                    public void run() {
                        layout.mOnPrepare = null;
                        rows.notifyDataSetChanged();
                    }
                };
        layout.mHintGeneration++;
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isFalse();
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(5);
        assertThat(managerBase.mPassive.sceneGeometry().indexed()).isTrue();
        assertThat(layout.mPrepareCalls).isEqualTo(5);
    }

    private void preparePassive(
            final AbstractAdapterView<BaseAdapter, ?> plane, final BaseAdapter adapter) {
        plane.setSceneHost(null, true);
        plane.setAdapter(adapter);
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        plane.measure(spec, spec);
        plane.layout(0, 0, VIEWPORT, VIEWPORT);
    }

    private AbstractAdapterView<BaseAdapter, ?> attachActiveList(final BaseAdapter adapter) {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        final AbstractAdapterView<BaseAdapter, ?> plane = new ListView<>(activity);
        plane.setAdapter(adapter);
        root.addView(plane, new FrameLayout.LayoutParams(VIEWPORT, VIEWPORT));
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT, View.MeasureSpec.EXACTLY);
        plane.measure(spec, spec);
        plane.layout(0, 0, VIEWPORT, VIEWPORT);
        return plane;
    }

    private static final class CountingLayoutManager extends ListLayoutManager {
        private int mPrepareCalls;
        private boolean mCanIndex = true;
        private boolean mIndexCurrent = true;
        private boolean mFailStart;
        private int mItemSize = 100;
        private int mSpacing;
        private long mHintGeneration;
        private Runnable mOnHintRead;
        private Runnable mOnPrepare;

        CountingLayoutManager(
                final ViewGroup viewGroup,
                final AdapterViewManager adapterViewManager,
                final LayoutManagerAttributes attributes) {
            super(viewGroup, null, adapterViewManager, attributes);
        }

        @Override
        public int getCellSpacing() {
            return mSpacing;
        }

        @Override
        protected long sceneHintGeneration() {
            final long value = mHintGeneration;
            if (mOnHintRead != null) mOnHintRead.run();
            return value;
        }

        @Override
        protected boolean preparePixelIndex() {
            mPrepareCalls++;
            if (mOnPrepare != null) mOnPrepare.run();
            mIndexCurrent = mCanIndex;
            return mCanIndex;
        }

        @Override
        protected boolean isScenePixelIndexCurrent() {
            return mIndexCurrent;
        }

        @Override
        protected long getIndexedCellStart(final int cell) {
            if (mFailStart) {
                mIndexCurrent = false;
                return -1L;
            }
            return cell * ((long) mItemSize + mSpacing);
        }

        @Override
        protected void invalidatePixelIndex() {
            mIndexCurrent = false;
            invalidateScenePixelIndex();
        }
    }

    private static class PlainRows extends IncrementalAdapter {
        final int mSize;
        final int mCount;

        PlainRows(final int size) {
            this(size, 2000);
        }

        PlainRows(final int size, final int count) {
            mSize = size;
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
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final View view = convert == null ? new View(parent.getContext()) : convert;
            final int extent = extentFor(position);
            view.setLayoutParams(new ViewGroup.LayoutParams(VIEWPORT, extent));
            return view;
        }

        int extentFor(final int position) {
            return mSize;
        }
    }

    private static final class CountingFixedRows extends PlainRows
            implements FixedItemExtentProvider {
        private int mHint;
        private int mExtentReads;
        private int mOutlierPosition = -1;
        private int mOutlierSize;

        CountingFixedRows(final int size) {
            super(size);
        }

        @Override
        int extentFor(final int position) {
            return position == mOutlierPosition ? mOutlierSize : mSize;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            mExtentReads++;
            return mHint == 0 ? mSize : mHint;
        }
    }

    private static final class CountingPrefixRows extends PlainRows implements ItemExtentProvider {
        private int mGenerationReads;
        private int mPrefixReads;
        private long mGeneration;

        CountingPrefixRows() {
            super(100);
        }

        @Override
        int extentFor(final int position) {
            return 80 + (position % 4) * 20;
        }

        long expectedPrefix(final int exclusiveEnd) {
            final int fullCycles = exclusiveEnd / 4;
            long sum = fullCycles * 440L;
            for (int pos = fullCycles * 4; pos < exclusiveEnd; pos++) {
                sum += extentFor(pos);
            }
            return sum;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return extentFor(position);
        }

        @Override
        public long getItemExtentPrefix(
                final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
            mPrefixReads++;
            return expectedPrefix(exclusiveEnd);
        }

        @Override
        public long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
            mGenerationReads++;
            return mGeneration;
        }
    }

    private static final class CountingScalarRows extends PlainRows implements ItemExtentProvider {
        private int mGenerationReads;
        private int mItemExtentReads;
        private long mGeneration;

        CountingScalarRows() {
            super(100);
        }

        @Override
        int extentFor(final int position) {
            return 70 + (position % 3) * 15;
        }

        long expectedDistance(final int first, final int last) {
            long sum = 0;
            for (int pos = first; pos < last; pos++) {
                sum += extentFor(pos);
            }
            return sum;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            mItemExtentReads++;
            return extentFor(position);
        }

        @Override
        public long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
            mGenerationReads++;
            return mGeneration;
        }
    }

    private static final class OutlierScalarRows extends PlainRows implements ItemExtentProvider {
        private final int mReported;
        private final int mFirstOutlier;
        private final int mLastOutlier;
        private final int mOutlierSize;

        OutlierScalarRows(
                final int reported,
                final int firstOutlier,
                final int lastOutlier,
                final int outlierSize) {
            super(reported);
            mReported = reported;
            mFirstOutlier = firstOutlier;
            mLastOutlier = lastOutlier;
            mOutlierSize = outlierSize;
        }

        @Override
        int extentFor(final int position) {
            return position >= mFirstOutlier && position <= mLastOutlier ? mOutlierSize : mReported;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return mReported;
        }
    }

    private static final class SparseStalePrefixRows extends PlainRows
            implements ItemExtentProvider {
        private int mGenerationReads;

        SparseStalePrefixRows() {
            super(100);
        }

        @Override
        int extentFor(final int position) {
            return position % 10 == 0 && position <= 50 ? 125 : 100;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return 100;
        }

        @Override
        public long getItemExtentPrefix(
                final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
            return exclusiveEnd * 100L;
        }

        @Override
        public long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
            mGenerationReads++;
            return 0L;
        }
    }

    private static final class DualProviderRows extends PlainRows
            implements FixedItemExtentProvider, ItemExtentProvider {
        private int mFixedHint;
        private int mVariableSize;
        private long mVariableGen;
        private int mFixedReads;
        private int mVariableGenReads;

        DualProviderRows() {
            super(100);
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            mFixedReads++;
            return mFixedHint;
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return mVariableSize;
        }

        @Override
        public long getItemExtentPrefix(
                final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
            return mVariableSize > 0 ? (long) exclusiveEnd * mVariableSize : -1L;
        }

        @Override
        public long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
            mVariableGenReads++;
            return mVariableGen;
        }
    }

    private static final class InvalidPrefixRows extends PlainRows implements ItemExtentProvider {
        InvalidPrefixRows() {
            super(100, 20);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return 100;
        }

        @Override
        public long getItemExtentPrefix(
                final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
            return 0L;
        }
    }

    private static final class StalePrefixRows extends PlainRows implements ItemExtentProvider {
        private int mReportedSize = 30;
        private long mGeneration;
        private int mGenerationReads;
        private int mPrefixReads;

        StalePrefixRows() {
            super(150);
        }

        @Override
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return mReportedSize;
        }

        @Override
        public long getItemExtentPrefix(
                final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
            mPrefixReads++;
            return (long) exclusiveEnd * mReportedSize;
        }

        @Override
        public long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
            mGenerationReads++;
            return mGeneration;
        }
    }
}
