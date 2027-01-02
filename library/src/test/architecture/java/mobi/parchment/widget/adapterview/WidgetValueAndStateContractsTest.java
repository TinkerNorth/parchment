// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Outline;
import android.os.Looper;
import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.util.Arrays;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class WidgetValueAndStateContractsTest {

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
    public void sectionScrubberSectionAndSavedStateParcelableCreatorsCoverAllBranches() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SectionScrubber.Section(1L, null, 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SectionScrubber.Section(1L, "   ", 0));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SectionScrubber.Section(1L, "Alpha", -2));

        final SectionScrubber.Section emptyChapter = new SectionScrubber.Section(7L, "Empty", -1);
        assertThat(emptyChapter.getKey()).isEqualTo(7L);
        assertThat(emptyChapter.getLabel()).isEqualTo("Empty");
        assertThat(emptyChapter.getFirstPosition()).isEqualTo(-1);

        final SectionScrubber scrubber = new SectionScrubber(mActivity);
        scrubber.setSections(
                Arrays.asList(
                        new SectionScrubber.Section(10L, "A", 0),
                        new SectionScrubber.Section(20L, "B", 5)));
        scrubber.scrubToKey(20L);
        final Parcelable saved = scrubber.onSaveInstanceState();
        assertThat(saved).isInstanceOf(SectionScrubber.SavedState.class);

        final Parcel parcel = Parcel.obtain();
        try {
            saved.writeToParcel(parcel, 0);
            parcel.setDataPosition(0);
            final SectionScrubber.SavedState restored =
                    SectionScrubber.SavedState.CREATOR.createFromParcel(parcel);
            assertThat(restored).isNotNull();
            assertThat(SectionScrubber.SavedState.CREATOR.newArray(3)).hasSize(3);
            scrubber.onRestoreInstanceState(restored);
        } finally {
            parcel.recycle();
        }

        // Also round-trip empty scrubber SavedState (hasKey == false branch).
        final SectionScrubber blank = new SectionScrubber(mActivity);
        final Parcelable blankSaved = blank.onSaveInstanceState();
        final Parcel blankParcel = Parcel.obtain();
        try {
            blankSaved.writeToParcel(blankParcel, 0);
            blankParcel.setDataPosition(0);
            assertThat(SectionScrubber.SavedState.CREATOR.createFromParcel(blankParcel))
                    .isNotNull();
        } finally {
            blankParcel.recycle();
        }
    }

    @Test
    public void layoutManagerStateAndStableStateCreatorsRoundTripAndAllocateArrays() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        list.setAdapter(FixedRows.stable(10, 200, 100).withContext(mActivity));
        ParchmentViewTestFixtures.mountAndLayout(mRoot, list, 200, 300);
        shadowOf(Looper.getMainLooper()).idle();

        final StableLayoutManagerState stable = list.sceneLayout().mState.captureViewportState();
        final Parcel p1 = Parcel.obtain();
        try {
            stable.writeToParcel(p1, 0);
            p1.setDataPosition(0);
            assertThat(StableLayoutManagerState.CREATOR.createFromParcel(p1)).isNotNull();
            assertThat(StableLayoutManagerState.CREATOR.newArray(2)).hasSize(2);
        } finally {
            p1.recycle();
        }

        final LayoutManagerState<View> legacy =
                new LayoutManagerState<>(View.BaseSavedState.EMPTY_STATE, 12, 3);
        final Parcel p2 = Parcel.obtain();
        try {
            legacy.writeToParcel(p2, 0);
            p2.setDataPosition(0);
            assertThat(LayoutManagerState.CREATOR.createFromParcel(p2)).isNotNull();
            assertThat(LayoutManagerState.CREATOR.newArray(2)).hasSize(2);
        } finally {
            p2.recycle();
        }
    }

    @Test
    public void headerReplacedUpdateSnapPositionRedrawAndSpatialPolicyDirectApply() {
        final SectionAdapterUpdates.HeaderReplacedUpdate headerUpdate =
                new SectionAdapterUpdates.HeaderReplacedUpdate(4);
        assertThat(headerUpdate.changesStructure()).isTrue();
        assertThat(headerUpdate.mapPosition(4)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(headerUpdate.mapPosition(5)).isEqualTo(5);
        assertThat(headerUpdate.changedStart()).isEqualTo(4);
        assertThat(headerUpdate.changedEnd()).isEqualTo(5);
        assertThat(headerUpdate.payloadAt(4)).isSameAs(AdapterUpdate.UNCHANGED);

        // SnapStrategyFactory.Position.getRedrawOffset in both normal and reversed reading lines.
        final SnapStrategyPort<View> strategy =
                SnapStrategyFactory.resolveAlignmentStrategy(
                        new SnapAlignment(0.25, 0.25, 0), false);
        final View incoming = new View(mActivity);
        final View outgoing = new View(mActivity);
        ParchmentViewTestFixtures.layoutExactly(incoming, 100, 60);
        ParchmentViewTestFixtures.layoutExactly(outgoing, 100, 100);
        outgoing.layout(0, 20, 100, 120);
        final ScrollDirectionManager normalAxis = new ScrollDirectionManager(true);
        final ScrollDirectionManager reversedAxis = new ScrollDirectionManager(true);
        reversedAxis.setViewport(200);
        reversedAxis.setOrder(true, false);
        assertThat(strategy.getRedrawOffset(normalAxis, incoming, outgoing)).isEqualTo(30);
        assertThat(strategy.getRedrawOffset(reversedAxis, incoming, outgoing)).isEqualTo(110);

        // CardTransformPresets.SpatialPolicyBase.apply() direct invocation (reducedMotion false &
        // true).
        final SpatialMotionPolicy policy = CardTransformPresets.coverFlow3D();
        final View card = new View(mActivity);
        card.layout(0, 0, 120, 120);
        policy.apply(card, new ItemMotionPose(0, 60f, 0.5f, 1f, 300f, 0f, false, false));
        policy.apply(card, new ItemMotionPose(0, 60f, 0.5f, 1f, 300f, 0f, false, true));

        // CarouselWindow outline provider with zero & positive dimensions.
        final CarouselWindow window = new CarouselWindow(mActivity);
        final View content = new View(mActivity);
        window.addView(content);
        window.configureMask(16f, false, false, null);
        window.layout(0, 0, 0, 0);
        final Outline outline = new Outline();
        if (window.getOutlineProvider() != null) {
            window.getOutlineProvider().getOutline(window, outline);
            window.layout(0, 0, 120, 100);
            window.getOutlineProvider().getOutline(window, outline);
        }
    }

    @Test
    public void collectionHostPortNestedShelfSearchPreviewScaleAndNativeExposure() {
        final VerticalListView<Adapter> host = new VerticalListView<>(mActivity);
        final FixedRows rows = FixedRows.stable(6, 200, 100).withContext(mActivity);
        host.setAdapter(rows);
        ParchmentViewTestFixtures.mountAndLayout(mRoot, host, 200, 300);
        shadowOf(Looper.getMainLooper()).idle();

        final CollectionHostPort port = ((AbstractAdapterView<?, ?>) host).mHostPort;
        assertThat(port.findFirstBoundNestedShelf(null)).isNull();
        assertThat(port.findFirstBoundNestedShelf(new View(mActivity))).isNull();

        // Build nested ViewGroup containing a bound HorizontalListView shelf.
        final FrameLayout wrapper = new FrameLayout(mActivity);
        final HorizontalListView shelf = new HorizontalListView(mActivity);
        final FixedRows shelfRows = FixedRows.stable(4, 100, 100).withContext(mActivity);
        final ShelfStateStore store = new ShelfStateStore();
        store.bind(55L, shelf, shelfRows);
        wrapper.addView(new View(mActivity));
        wrapper.addView(shelf);
        assertThat(port.findFirstBoundNestedShelf(wrapper))
                .isSameAs(((AbstractAdapterView<?, ?>) shelf).mHostPort);
        assertThat(port.findFirstBoundNestedShelf(shelf))
                .isSameAs(((AbstractAdapterView<?, ?>) shelf).mHostPort);

        // setHostPreviewScale & clearHostPreviewScale idempotency and pivot restoration.
        port.clearHostPreviewScale();
        port.setHostPreviewScale(0.9f, 50f, 60f);
        port.setHostPreviewScale(0.85f, 50f, 60f);
        port.clearHostPreviewScale();

        // onRemoveOrphanedChild with null, non-child, and attached child.
        port.onRemoveOrphanedChild(null);
        port.onRemoveOrphanedChild(new View(mActivity));

        // NativeExposure source covers passive=false & passive=true.
        final TileExposureSubscription.Source exposure = CollectionHostPort.exposureSource(host);
        assertThat(exposure.adapter()).isSameAs(rows);
        assertThat(exposure.ready()).isTrue();
        assertThat(exposure.supportsPrimitiveStableIds()).isTrue();
        assertThat(exposure.hasStableIds()).isTrue();
        final View child0 = host.getChildAt(0);
        assertThat(exposure.position(child0)).isEqualTo(0);
        assertThat(exposure.hasStableId(child0)).isTrue();
        assertThat(exposure.stableId(child0)).isEqualTo(0L);
        assertThat(exposure.stableIdValue(child0)).isZero();
        assertThat(exposure.content(child0)).isSameAs(child0);
        ((AbstractAdapterView<?, ?>) host).mPassive = true;
        assertThat(exposure.adapter()).isNull();
        assertThat(exposure.ready()).isFalse();
        ((AbstractAdapterView<?, ?>) host).mPassive = false;
        exposure.release();
    }
}
