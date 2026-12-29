// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SectionAdapter.CollapseMode;
import mobi.parchment.widget.adapterview.SectionScrubber.Section;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class HapticsLassoAccordionChromeFoldableTest {

    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mActivity = Robolectric.buildActivity(Activity.class).setup().get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    // -------------------------------------------------------------------------
    // 1. SnapAlignment presets, maxFlingItems, tap-to-snap, keyboard shortcuts
    // -------------------------------------------------------------------------

    @Test
    public void snapAlignmentPresetsAndFactoriesProduceExactAnchorGeometry() {
        assertThat(SnapAlignment.START.getViewportFraction()).isEqualTo(0.0);
        assertThat(SnapAlignment.START.getCellFraction()).isEqualTo(0.0);
        assertThat(SnapAlignment.START.getOffsetPx()).isZero();
        assertThat(SnapAlignment.START.start(400, 100)).isZero();

        assertThat(SnapAlignment.CENTER.getViewportFraction()).isEqualTo(0.5);
        assertThat(SnapAlignment.CENTER.getCellFraction()).isEqualTo(0.5);
        assertThat(SnapAlignment.CENTER.start(400, 100)).isEqualTo(150L);

        assertThat(SnapAlignment.END.getViewportFraction()).isEqualTo(1.0);
        assertThat(SnapAlignment.END.getCellFraction()).isEqualTo(1.0);
        assertThat(SnapAlignment.END.start(400, 100)).isEqualTo(300L);

        final SnapAlignment keyline = SnapAlignment.keyline(0.25, 12);
        assertThat(keyline.getViewportFraction()).isEqualTo(0.25);
        assertThat(keyline.getCellFraction()).isEqualTo(0.5);
        assertThat(keyline.getOffsetPx()).isEqualTo(12);
        assertThat(keyline.start(400, 100)).isEqualTo(62L);

        assertThat(SnapAlignment.forHinge(null, 1000, 1000)).isEqualTo(SnapAlignment.CENTER);
        assertThat(SnapAlignment.forHinge(FoldHingeBounds.NONE, 1000, 1000))
                .isEqualTo(SnapAlignment.CENTER);

        final FoldHingeBounds tabletop =
                new FoldHingeBounds(new Rect(0, 480, 1000, 520), false, true);
        final SnapAlignment tabletopSnap = SnapAlignment.forHinge(tabletop, 1000, 1000);
        assertThat(tabletopSnap.getViewportFraction()).isCloseTo(0.24, within(1e-6));
        assertThat(tabletopSnap.getCellFraction()).isEqualTo(0.5);

        final FoldHingeBounds bookRightLarger =
                new FoldHingeBounds(new Rect(380, 0, 420, 1000), true, true);
        final SnapAlignment bookSnap = SnapAlignment.forHinge(bookRightLarger, 1000, 1000);
        assertThat(bookSnap.getViewportFraction()).isCloseTo(0.71, within(1e-6));

        final FoldHingeBounds bookSymmetric =
                new FoldHingeBounds(new Rect(480, 0, 520, 1000), true, true);
        final SnapAlignment symSnap = SnapAlignment.forHinge(bookSymmetric, 1000, 1000);
        assertThat(symSnap.getViewportFraction()).isCloseTo(0.24, within(1e-6));
    }

    @Test
    public void maxFlingItemsCapsSnapFlingDeltaWithoutPagerMode() {
        final ListView<FixedRowsAdapter> list = createVerticalList(20, 100, 300, 300);
        list.setSnapAlignment(SnapAlignment.START);
        list.scrollToPositionWithOffset(5, 0);
        relayout(list, 300, 300);

        assertThat(list.getMaxFlingItems()).isZero();
        assertThatIllegalArgumentException().isThrownBy(() -> list.setMaxFlingItems(-1));

        final LayoutManager<?> layout = list.sceneLayout();
        assertThat(list.getFirstVisiblePosition()).isEqualTo(5);

        // Unbounded forward fling (-800px) lands ~8 items ahead (item 13).
        final int unboundedAdj = layout.getFlingSnapAdjustment(list, -800);
        assertThat(-800 + unboundedAdj).isEqualTo(-800);

        // Cap to 2 items without pager mode.
        list.setMaxFlingItems(2);
        assertThat(list.getMaxFlingItems()).isEqualTo(2);
        final int cappedForwardAdj = layout.getFlingSnapAdjustment(list, -800);
        assertThat(-800 + cappedForwardAdj).isEqualTo(-200);

        final int cappedBackwardAdj = layout.getFlingSnapAdjustment(list, 800);
        assertThat(800 + cappedBackwardAdj).isEqualTo(200);

        // Gentle fling within cap (-100px = 1 item) is NOT over-forced to 2 items.
        final int gentleAdj = layout.getFlingSnapAdjustment(list, -100);
        assertThat(-100 + gentleAdj).isEqualTo(-100);

        // Magnetic snap adjustment also respects maxFlingItems.
        final int magneticAdj = layout.getMagneticSnapAdjustment(list, -900, -3000f);
        assertThat(-900 + magneticAdj).isEqualTo(-200);

        // Reset to 0 restores unbounded flings.
        list.setMaxFlingItems(0);
        assertThat(-800 + layout.getFlingSnapAdjustment(list, -800)).isEqualTo(-800);
    }

    @Test
    public void tapToSnapAlignsOffCenterVisibleItemAndCanBeDisabled() {
        final ListView<FixedRowsAdapter> list = createVerticalList(10, 100, 300, 300);
        list.setSnapAlignment(SnapAlignment.CENTER);
        relayout(list, 300, 300);

        assertThat(list.isTapToSnapEnabled()).isFalse();

        // Explicitly disable tap-to-snap: bridge returns 0 even with SnapAlignment active.
        list.setTapToSnapEnabled(false);
        final View item2 = list.sceneLayout().getViewForPosition(2);
        assertThat(item2).isNotNull();
        final LayoutManagerBridge bridge = new LayoutManagerBridge(list.sceneLayout());
        assertThat(bridge.onSingleTapUp(list, item2)).isZero();

        // Enable tap-to-snap: tapping off-center item 2 smoothly snaps it to viewport center.
        list.setTapToSnapEnabled(true);
        assertThat(list.isTapToSnapEnabled()).isTrue();
        assertThat(bridge.onSingleTapUp(list, item2)).isNotZero();

        // Direct onClick(child) smoothly animates item 2 onto the center reading line.
        list.onClick(item2);
        advanceFrames(60);
        final View centered = list.sceneLayout().getViewForPosition(2);
        assertThat(centered).isNotNull();
        final int childCenter = (centered.getTop() + centered.getBottom()) / 2;
        assertThat(childCenter).isCloseTo(150, within(2));
    }

    @Test
    public void keyboardShortcutsHandlePageUpDownHomeEndAcrossModes() {
        final FixedRowsAdapter adapter = new FixedRowsAdapter(20, 100, true);
        adapter.mDisabledPositions.add(0);
        adapter.mDisabledPositions.add(19);
        final ListView<FixedRowsAdapter> list = createVerticalList(adapter, 300, 300);
        list.setFocusable(true);
        list.setFocusableInTouchMode(true);

        // MOVE_HOME skips disabled item 0 and focuses first enabled item 1 via onKeyDown.
        assertThat(list.onKeyDown(KeyEvent.KEYCODE_MOVE_HOME, downKey(KeyEvent.KEYCODE_MOVE_HOME)))
                .isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(1);

        // PAGE_DOWN advances by one 300px viewport page (3 items of 100px): 1 -> 4 -> 7.
        assertThat(list.onKeyDown(KeyEvent.KEYCODE_PAGE_DOWN, downKey(KeyEvent.KEYCODE_PAGE_DOWN)))
                .isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(4);

        assertThat(list.dispatchKeyEvent(downKey(KeyEvent.KEYCODE_PAGE_DOWN))).isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(7);

        // PAGE_UP retreats by one viewport page: 7 -> 4.
        assertThat(list.onKeyDown(KeyEvent.KEYCODE_PAGE_UP, downKey(KeyEvent.KEYCODE_PAGE_UP)))
                .isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(4);

        // MOVE_END skips disabled item 19 and focuses last enabled item 18.
        assertThat(list.onKeyDown(KeyEvent.KEYCODE_MOVE_END, downKey(KeyEvent.KEYCODE_MOVE_END)))
                .isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(18);
    }

    @Test
    public void keyboardShortcutsRespectReverseLayoutAndHorizontalRtl() {
        // Reversed vertical list: item 0 sits at bottom [200,300], items 1..2 fill above it;
        // visual UP (PAGE_UP) advances toward higher adapter indices (0 -> 3).
        @SuppressWarnings("unchecked")
        final ListView<FixedRowsAdapter> reversed =
                (ListView<FixedRowsAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.surface_vertical_padded_list_view, mRoot, false);
        reversed.setPadding(0, 0, 0, 0);
        reversed.setAdapter(new FixedRowsAdapter(20, 100, true));
        reversed.setReverseLayout(true);
        mRoot.addView(reversed, new FrameLayout.LayoutParams(300, 300));
        relayout(reversed, 300, 300);

        assertThat(
                        reversed.onKeyDown(
                                KeyEvent.KEYCODE_MOVE_HOME, downKey(KeyEvent.KEYCODE_MOVE_HOME)))
                .isTrue();
        assertThat(reversed.getSelectedItemPosition()).isZero();

        assertThat(reversed.onKeyDown(KeyEvent.KEYCODE_PAGE_UP, downKey(KeyEvent.KEYCODE_PAGE_UP)))
                .isTrue();
        assertThat(reversed.getSelectedItemPosition()).isEqualTo(3);

        assertThat(
                        reversed.onKeyDown(
                                KeyEvent.KEYCODE_PAGE_DOWN, downKey(KeyEvent.KEYCODE_PAGE_DOWN)))
                .isTrue();
        assertThat(reversed.getSelectedItemPosition()).isZero();

        // Horizontal RTL with logical direction: PAGE_DOWN advances forward logically (0 -> 3).
        mActivity.getApplicationInfo().flags |=
                android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        @SuppressWarnings("unchecked")
        final ListView<FixedRowsAdapter> rtlHorizontal =
                (ListView<FixedRowsAdapter>)
                        mActivity
                                .getLayoutInflater()
                                .inflate(R.layout.reveal_selecting_horizontal, mRoot, false);
        rtlHorizontal.setAdapter(
                new FixedRowsAdapter(20, 100, true, 100, ViewGroup.LayoutParams.MATCH_PARENT));
        rtlHorizontal.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtlHorizontal.setUseLogicalDirection(true);
        mRoot.addView(rtlHorizontal, new FrameLayout.LayoutParams(300, 120));
        relayout(rtlHorizontal, 300, 120);

        assertThat(
                        rtlHorizontal.onKeyDown(
                                KeyEvent.KEYCODE_MOVE_HOME, downKey(KeyEvent.KEYCODE_MOVE_HOME)))
                .isTrue();
        assertThat(rtlHorizontal.getSelectedItemPosition()).isZero();

        assertThat(
                        rtlHorizontal.onKeyDown(
                                KeyEvent.KEYCODE_PAGE_DOWN, downKey(KeyEvent.KEYCODE_PAGE_DOWN)))
                .isTrue();
        assertThat(rtlHorizontal.getSelectedItemPosition()).isGreaterThan(0);

        assertThat(
                        rtlHorizontal.onKeyDown(
                                KeyEvent.KEYCODE_MOVE_END, downKey(KeyEvent.KEYCODE_MOVE_END)))
                .isTrue();
        assertThat(rtlHorizontal.getSelectedItemPosition()).isEqualTo(19);
    }

    // -------------------------------------------------------------------------
    // 2. Velocity-Aware Haptic Detent Engine + Wiring
    // -------------------------------------------------------------------------

    @Test
    public void hapticDetentConfigValidationAndDefaults() {
        final HapticDetentConfig defaults = HapticDetentConfig.defaults();
        assertThat(defaults.isEnabled()).isTrue();
        assertThat(defaults.getMinIntervalMs()).isEqualTo(28L);
        assertThat(defaults.getMaxVelocityPxPerSec()).isEqualTo(4500f);
        assertThat(defaults.isSnapTickEnabled()).isTrue();
        assertThat(defaults.isScrubTickEnabled()).isTrue();
        assertThat(defaults.isGestureDetentsEnabled()).isTrue();

        final HapticDetentConfig disabled = HapticDetentConfig.disabled();
        assertThat(disabled.isEnabled()).isFalse();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HapticDetentConfig.Builder().setMinIntervalMs(-1L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new HapticDetentConfig.Builder().setMaxVelocityPxPerSec(-0.1f));
        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new HapticDetentConfig.Builder().setMaxVelocityPxPerSec(Float.NaN));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new HapticDetentConfig.Builder()
                                .setMaxVelocityPxPerSec(Float.POSITIVE_INFINITY));
    }

    @Test
    public void hapticDetentControllerEnforcesVelocityCooldownCategoriesAndApiTiers() {
        final FakeClock clock = new FakeClock(1000L);
        final RecordingView host = new RecordingView(mActivity);

        final HapticDetentConfig config =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(30L)
                        .setMaxVelocityPxPerSec(2000f)
                        .build();
        final HapticDetentController controller = new HapticDetentController(config, clock, 34);

        // High-speed fling suppresses SNAP_TICK and SCRUB_TICK.
        assertThat(controller.trigger(host, HapticDetentType.SNAP_TICK, 2500f)).isFalse();
        assertThat(controller.trigger(host, HapticDetentType.SCRUB_TICK, -2500f)).isFalse();
        assertThat(controller.trigger(host, HapticDetentType.SNAP_TICK, Float.NaN)).isFalse();
        assertThat(host.mConstants).isEmpty();

        // Within velocity limit fires and records cooldown timestamp.
        assertThat(controller.trigger(host, HapticDetentType.SNAP_TICK, 1500f)).isTrue();
        assertThat(host.mConstants).containsExactly(HapticFeedbackConstants.SEGMENT_TICK);

        // Cooldown blocks trigger at +29ms, allows at +30ms.
        clock.mNowMs = 1029L;
        assertThat(controller.trigger(host, HapticDetentType.SCRUB_TICK, 500f)).isFalse();
        clock.mNowMs = 1030L;
        assertThat(controller.trigger(host, HapticDetentType.SCRUB_TICK, 500f)).isTrue();
        assertThat(host.mConstants)
                .containsExactly(
                        HapticFeedbackConstants.SEGMENT_TICK,
                        HapticFeedbackConstants.SEGMENT_FREQUENT_TICK);

        // reset() clears cooldown immediately.
        controller.reset();
        assertThat(controller.trigger(host, HapticDetentType.DRAG_START, 9999f)).isTrue();
        assertThat(host.mConstants.get(host.mConstants.size() - 1))
                .isEqualTo(HapticFeedbackConstants.GESTURE_START);

        // Category toggles gate independently.
        final HapticDetentConfig noSnap =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(0L)
                        .setSnapTickEnabled(false)
                        .setScrubTickEnabled(true)
                        .setGestureDetentsEnabled(false)
                        .build();
        final HapticDetentController filtered = new HapticDetentController(noSnap, clock, 34);
        assertThat(filtered.trigger(host, HapticDetentType.SNAP_TICK)).isFalse();
        assertThat(filtered.trigger(host, HapticDetentType.CONFIRM)).isFalse();
        assertThat(filtered.trigger(host, HapticDetentType.SCRUB_TICK)).isTrue();

        // Disabled config and null arguments return false.
        final HapticDetentController off =
                new HapticDetentController(HapticDetentConfig.disabled(), clock, 34);
        assertThat(off.trigger(host, HapticDetentType.CONFIRM)).isFalse();
        assertThat(controller.trigger(null, HapticDetentType.CONFIRM)).isFalse();
        assertThat(controller.trigger(host, null)).isFalse();

        // Verify API 34+, API 30-33, and API 21-29 mapping tiers.
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SNAP_TICK, 34))
                .isEqualTo(HapticFeedbackConstants.SEGMENT_TICK);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SCRUB_TICK, 34))
                .isEqualTo(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK);
        assertThat(
                        HapticDetentController.resolveFeedbackConstant(
                                HapticDetentType.SWIPE_THRESHOLD, 34))
                .isEqualTo(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.CONFIRM, 34))
                .isEqualTo(HapticFeedbackConstants.CONFIRM);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.REJECT, 34))
                .isEqualTo(HapticFeedbackConstants.REJECT);

        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SNAP_TICK, 30))
                .isEqualTo(HapticFeedbackConstants.CLOCK_TICK);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.DRAG_START, 30))
                .isEqualTo(HapticFeedbackConstants.GESTURE_START);
        assertThat(
                        HapticDetentController.resolveFeedbackConstant(
                                HapticDetentType.SWIPE_THRESHOLD, 30))
                .isEqualTo(HapticFeedbackConstants.GESTURE_START);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.CONFIRM, 30))
                .isEqualTo(HapticFeedbackConstants.CONFIRM);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.REJECT, 30))
                .isEqualTo(HapticFeedbackConstants.REJECT);

        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.SNAP_TICK, 21))
                .isEqualTo(HapticFeedbackConstants.CLOCK_TICK);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.DRAG_START, 21))
                .isEqualTo(HapticFeedbackConstants.LONG_PRESS);
        assertThat(
                        HapticDetentController.resolveFeedbackConstant(
                                HapticDetentType.SWIPE_THRESHOLD, 21))
                .isEqualTo(HapticFeedbackConstants.VIRTUAL_KEY);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.CONFIRM, 21))
                .isEqualTo(HapticFeedbackConstants.VIRTUAL_KEY);
        assertThat(HapticDetentController.resolveFeedbackConstant(HapticDetentType.REJECT, 21))
                .isEqualTo(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    @Test
    public void hostSnapCrossingAndSectionScrubberEmitHapticDetentsWhenOptedIn() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new FixedRowsAdapter(20, 100, true));
        mRoot.addView(list, new FrameLayout.LayoutParams(300, 300));
        relayout(list, 300, 300);

        // Off by default.
        assertThat(list.getHapticDetentConfig()).isNull();
        list.scrollByPixels(150);
        assertThat(list.mHapticConstants).isEmpty();

        // Opt-in with 0ms cooldown so consecutive test ticks fire deterministically.
        final HapticDetentConfig cfg =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(0L)
                        .setMaxVelocityPxPerSec(100_000f)
                        .build();
        list.setHapticDetentConfig(cfg);
        assertThat(list.getHapticDetentConfig()).isSameAs(cfg);

        list.scrollByPixels(120);
        list.scrollByPixels(120);
        assertThat(list.mHapticConstants).isNotEmpty();

        // SectionScrubber emits SCRUB_TICK on chapter crossings via paired host or own config.
        final List<Integer> scrubberHits = new ArrayList<>();
        final SectionScrubber scrubber = new SectionScrubber(mActivity);
        scrubber.setHapticHost(list);
        scrubber.setSections(
                Arrays.asList(
                        new Section(1L, "Alpha", 0),
                        new Section(2L, "Beta", 10),
                        new Section(3L, "Gamma", 15)));
        scrubber.setOnSectionScrubListener(section -> scrubberHits.add((int) section.getKey()));

        // Scrubbing to chapter 2 and chapter 3 triggers detents; repeating chapter 3 does not.
        assertThat(scrubber.scrubToKey(2L)).isTrue();
        assertThat(scrubber.scrubToKey(3L)).isTrue();
        assertThat(scrubber.scrubToKey(3L)).isTrue();
        assertThat(scrubberHits).containsExactly(2, 3, 3);

        // Local scrubber config round-trip.
        scrubber.setHapticDetentConfig(cfg);
        assertThat(scrubber.getHapticDetentConfig()).isSameAs(cfg);
    }

    // -------------------------------------------------------------------------
    // 3. VSync Proximity-Ramped Drag Auto-Scroll & 2D Range-Select Lasso
    // -------------------------------------------------------------------------

    @Test
    public void itemGesturesAutoScrollRampIsQuadraticRefreshRateInvariantAndCappedAt32Ms() {
        // Quadratic proximity ramp math.
        assertThat(ItemGestures.computeAutoScrollProximity(150f, 300, 40)).isZero();
        assertThat(ItemGestures.computeAutoScrollProximity(20f, 300, 40))
                .isCloseTo(0.5f, within(1e-5f));
        assertThat(ItemGestures.computeAutoScrollProximity(0f, 300, 40)).isEqualTo(1f);
        assertThat(ItemGestures.computeAutoScrollProximity(-10f, 300, 40)).isEqualTo(1f);
        assertThat(ItemGestures.computeAutoScrollProximity(280f, 300, 40))
                .isCloseTo(0.5f, within(1e-5f));

        final float speedHalf = ItemGestures.computeAutoScrollSpeedPxPerSec(0.5f, 960f);
        final float speedFull = ItemGestures.computeAutoScrollSpeedPxPerSec(1.0f, 960f);
        assertThat(speedHalf).isCloseTo(240f, within(1e-3f));
        assertThat(speedFull).isCloseTo(960f, within(1e-3f));

        // 32ms frame delta cap prevents jank teleportation.
        assertThat(ItemGestures.computeClampedFrameDeltaNanos(1_000_000_000L, 1_250_000_000L))
                .isEqualTo(32_000_000L);

        // Refresh-rate invariance: 60Hz, 90Hz, and 120Hz scroll identical distance over 1 second.
        final int dist60 = simulateAutoScrollDistance(60);
        final int dist90 = simulateAutoScrollDistance(90);
        final int dist120 = simulateAutoScrollDistance(120);
        assertThat(dist60).isGreaterThan(100);
        assertThat(Math.abs(dist60 - dist90)).isLessThanOrEqualTo(2);
        assertThat(Math.abs(dist60 - dist120)).isLessThanOrEqualTo(2);
    }

    @Test
    public void itemGesturesEmitsHapticsOnDragPickupDropTargetChangeAndSwipeCommit() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        list.setSnapAlignment(SnapAlignment.START);
        mRoot.addView(list, new FrameLayout.LayoutParams(300, 400));
        relayout(list, 300, 400);
        list.setHapticDetentConfig(new HapticDetentConfig.Builder().setMinIntervalMs(0L).build());

        final List<String> events = new ArrayList<>();
        list.setOnItemGestureListener(
                new OnItemGestureListener() {
                    @Override
                    public boolean canDrag(final int position) {
                        return true;
                    }

                    @Override
                    public boolean onMove(final int fromPosition, final int toPosition) {
                        events.add("move:" + fromPosition + "->" + toPosition);
                        return true;
                    }

                    @Override
                    public boolean canSwipe(final int position, final int direction) {
                        return true;
                    }

                    @Override
                    public boolean onSwipe(final int position, final int direction) {
                        events.add("swipe:" + position);
                        return true;
                    }
                });

        // 1. Drag pickup -> move to row 1 (drop target change) -> drop.
        final View row0 = list.sceneLayout().getViewForPosition(0);
        assertThat(row0).isNotNull();
        final long t0 = SystemClock.uptimeMillis();
        dispatchTouch(list, t0, MotionEvent.ACTION_DOWN, 150f, 50f);
        assertThat(list.onLongClick(row0)).isTrue();
        final int afterPickupCount = list.mHapticConstants.size();
        assertThat(afterPickupCount).isEqualTo(1);

        dispatchTouch(list, t0 + 16, MotionEvent.ACTION_MOVE, 150f, 150f);
        assertThat(list.mHapticConstants.size()).isEqualTo(2);

        dispatchTouch(list, t0 + 32, MotionEvent.ACTION_UP, 150f, 150f);
        assertThat(events).contains("move:0->1");

        // 2. Swipe past threshold -> SWIPE_THRESHOLD detent, release -> CONFIRM detent.
        list.mHapticConstants.clear();
        dispatchTouch(list, t0 + 100, MotionEvent.ACTION_DOWN, 50f, 50f);
        dispatchTouch(list, t0 + 116, MotionEvent.ACTION_MOVE, 100f, 50f);
        dispatchTouch(list, t0 + 132, MotionEvent.ACTION_MOVE, 240f, 50f);
        assertThat(list.mHapticConstants).hasSize(1);
        dispatchTouch(list, t0 + 148, MotionEvent.ACTION_UP, 240f, 50f);
        assertThat(list.mHapticConstants).hasSize(2);
        assertThat(events).contains("swipe:0");
    }

    @Test
    public void lassoCannotRestoreOverDisabledClearedOrReplacedChoices() {
        final ListView<FixedRowsAdapter> list = createVerticalList(10, 100, 300, 400);
        try (final DragRangeSelectController lasso = DragRangeSelectController.attach(list, null)) {
            list.setItemChecked(0, true);
            lasso.startSelection(1);
            list.setMultiSelectEnabled(false);
            assertThat(lasso.isActive()).isFalse();
            list.setMultiSelectEnabled(true);
            list.setItemChecked(2, true);
            lasso.cancelSelection();
            assertThat(list.getCheckedItemIds()).containsExactly(1002L);

            lasso.startSelection(1);
            list.clearChoices();
            lasso.cancelSelection();
            assertThat(list.getCheckedItemIds()).isEmpty();

            lasso.startSelection(1);
            list.restoreCheckedItemIds(new long[] {1003L, 1000L});
            assertThat(lasso.isActive()).isFalse();
        }
        assertThat(list.getCheckedItemIds()).containsExactly(1003L, 1000L);
    }

    @Test
    public void lassoSkipsSupersededCallbacksAndHaptics() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        mRoot.addView(list, new FrameLayout.LayoutParams(300, 400));
        relayout(list, 300, 400);
        list.setHapticDetentConfig(new HapticDetentConfig.Builder().setMinIntervalMs(0L).build());
        final List<Integer> events = new ArrayList<>();
        try (final DragRangeSelectController lasso =
                DragRangeSelectController.attach(
                        list, (anchor, current, selectedCount) -> events.add(current))) {
            list.setOnCheckedItemsChangedListener(host -> lasso.cancelSelection());
            lasso.startSelection(1);
            assertThat(events).isEmpty();
            assertThat(list.mHapticConstants).isEmpty();
            assertThat(list.getCheckedItemIds()).isEmpty();

            list.setOnCheckedItemsChangedListener(null);
            lasso.startSelection(0);
            list.setOnCheckedItemsChangedListener(host -> lasso.updateSelection(3));
            lasso.updateSelection(2);
            assertThat(events).containsExactly(0, 3);
            assertThat(list.mHapticConstants).hasSize(2);
            list.setOnCheckedItemsChangedListener(null);
            lasso.endSelection();
        }
    }

    @Test
    public void lassoReplacementDuringRollbackLeavesOnlyTheLatestControllerRegistered() {
        final AbstractAdapterView<?, ?> list = createVerticalList(10, 100, 300, 400);
        final DragRangeSelectController original = DragRangeSelectController.attach(list, null);
        original.startSelection(1);
        final DragRangeSelectController[] replacement = new DragRangeSelectController[1];
        list.setOnCheckedItemsChangedListener(host -> {
            host.setOnCheckedItemsChangedListener(null);
            original.startSelection(2);
            replacement[0] = DragRangeSelectController.attach(host, null);
        });
        final DragRangeSelectController superseded = DragRangeSelectController.attach(list, null);
        assertThat(original.isActive()).isFalse();
        assertThat(list.getDragRangeSelectController()).isSameAs(replacement[0]);
        superseded.startSelection(3);
        assertThat(superseded.isActive()).isFalse();
        replacement[0].close();
        assertThat(list.extensions().hasCapability(CollectionHostExtension.CAP_LONG_CLICK))
                .isFalse();
    }

    @Test
    public void lassoLongPressReleasesTheCollectionTouchEvenWithoutMoving() {
        final AbstractAdapterView<?, ?> list = createVerticalList(10, 100, 300, 400);
        try (final DragRangeSelectController lasso = DragRangeSelectController.attach(list, null)) {
            final long now = SystemClock.uptimeMillis();
            dispatchTouch(list, now, MotionEvent.ACTION_DOWN, 150f, 50f);
            assertThat(list.mTouchCoordinator.isPointerDown()).isTrue();
            assertThat(list.onLongClick(list.getChildAt(0))).isTrue();
            dispatchTouch(list, now + 600, MotionEvent.ACTION_UP, 150f, 50f);
            assertThat(lasso.isActive()).isFalse();
            assertThat(list.mTouchCoordinator.isPointerDown()).isFalse();
            assertThat(list.getCheckedItemIds()).containsExactly(1000L);
        }
    }

    @Test
    public void lassoReentrantFocusLossDuringRollbackDoesNotLatchEscape() {
        final AbstractAdapterView<?, ?> list = createVerticalList(10, 100, 300, 400);
        try (final DragRangeSelectController lasso = DragRangeSelectController.attach(list, null)) {
            lasso.startSelection(1);
            list.setOnCheckedItemsChangedListener(host -> host.onWindowFocusChanged(false));
            final int escape = KeyEvent.KEYCODE_ESCAPE;
            assertThat(lasso.onHostKeyEvent(downKey(escape), list.mNavigation)).isTrue();
            final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, escape);
            assertThat(lasso.onHostKeyEvent(up, list.mNavigation)).isFalse();
        }
    }

    @Test
    public void lassoWindowFocusLossRollsBackAndReleasesPendingKeyUp() {
        final AbstractAdapterView<?, ?> list = createVerticalList(10, 100, 300, 400);
        try (final DragRangeSelectController lasso = DragRangeSelectController.attach(list, null)) {
            lasso.startSelection(1);
            list.onWindowFocusChanged(false);
            assertThat(lasso.isActive()).isFalse();
            assertThat(list.getCheckedItemIds()).isEmpty();

            list.onWindowFocusChanged(true);
            lasso.startSelection(1);
            assertThat(lasso.onHostKeyEvent(downKey(KeyEvent.KEYCODE_ENTER), list.mNavigation))
                    .isTrue();
            list.onWindowFocusChanged(false);
            final KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER);
            assertThat(lasso.onHostKeyEvent(up, list.mNavigation)).isFalse();
            assertThat(list.getCheckedItemIds()).containsExactly(1001L);
        }
    }

    @Test
    public void dragRangeSelectControllerPreservesSnapshotAndHandlesSelectDeselectAnd2DGrid() {
        final GridView<FixedRowsAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(3);
        grid.setSnapAlignment(SnapAlignment.START);
        final FixedRowsAdapter adapter = new FixedRowsAdapter(18, 100, true);
        adapter.mDisabledPositions.add(4);
        grid.setAdapter(adapter);
        grid.setMultiSelectEnabled(true);
        mRoot.addView(grid, new FrameLayout.LayoutParams(300, 300));
        relayout(grid, 300, 300);

        // Pre-lasso checked items: 0 and 7.
        grid.setItemChecked(0, true);
        grid.setItemChecked(7, true);

        final List<String> callbacks = new ArrayList<>();
        final DragRangeSelectController lasso =
                DragRangeSelectController.attach(
                        grid,
                        (anchor, current, selectedCount) ->
                                callbacks.add(anchor + ":" + current + ":" + selectedCount));

        // 1. Select-lasso from unchecked anchor 2 -> 6 (skipping disabled 4), then shrink to 3.
        lasso.startSelection(2);
        assertThat(lasso.isActive()).isTrue();
        assertThat(lasso.getAnchorPosition()).isEqualTo(2);
        assertThat(lasso.getCurrentPosition()).isEqualTo(2);
        assertThat(grid.isItemChecked(2)).isTrue();
        assertThat(grid.getCheckedItemIds().length).isEqualTo(3); // 0, 2, 7

        lasso.updateSelection(6);
        assertThat(lasso.getCurrentPosition()).isEqualTo(6);
        assertThat(grid.isItemChecked(0)).isTrue();
        assertThat(grid.isItemChecked(2)).isTrue();
        assertThat(grid.isItemChecked(3)).isTrue();
        assertThat(grid.isItemChecked(4)).isFalse(); // disabled
        assertThat(grid.isItemChecked(5)).isTrue();
        assertThat(grid.isItemChecked(6)).isTrue();
        assertThat(grid.isItemChecked(7)).isTrue();

        // Shrink back to 3: 5 and 6 restored to pre-lasso unchecked; 0 and 7 stay checked!
        lasso.updateSelection(3);
        assertThat(grid.isItemChecked(0)).isTrue();
        assertThat(grid.isItemChecked(2)).isTrue();
        assertThat(grid.isItemChecked(3)).isTrue();
        assertThat(grid.isItemChecked(5)).isFalse();
        assertThat(grid.isItemChecked(6)).isFalse();
        assertThat(grid.isItemChecked(7)).isTrue();

        // Sweep backwards past anchor to 1: selects [1..2] and restores 3 to unchecked!
        lasso.updateSelection(1);
        assertThat(grid.isItemChecked(1)).isTrue();
        assertThat(grid.isItemChecked(2)).isTrue();
        assertThat(grid.isItemChecked(3)).isFalse();
        assertThat(grid.isItemChecked(0)).isTrue();
        assertThat(grid.isItemChecked(7)).isTrue();
        lasso.endSelection();
        assertThat(lasso.isActive()).isFalse();
        assertThat(lasso.getAnchorPosition()).isEqualTo(AdapterView.INVALID_POSITION);

        // 2. Deselect-lasso starting on checked item 2 -> 0: unchecks [0..2], then shrink to 1
        // restores 0!
        lasso.startSelection(2);
        assertThat(grid.isItemChecked(2)).isFalse();
        lasso.updateSelection(0);
        assertThat(grid.isItemChecked(0)).isFalse();
        assertThat(grid.isItemChecked(1)).isFalse();
        assertThat(grid.isItemChecked(2)).isFalse();
        assertThat(grid.isItemChecked(7)).isTrue();

        lasso.updateSelection(1);
        assertThat(grid.isItemChecked(0)).isTrue(); // Restored to pre-lasso checked!
        assertThat(grid.isItemChecked(1)).isFalse();
        assertThat(grid.isItemChecked(2)).isFalse();
        lasso.endSelection();

        // 3. Long-press touch interception across 2D grid cells (cell 0 at (50,50) -> cell 5 at
        // (250,150)).
        final View cell0 = grid.sceneLayout().getViewForPosition(0);
        assertThat(cell0).isNotNull();
        grid.clearChoices();
        final long t = SystemClock.uptimeMillis();
        dispatchTouch(grid, t, MotionEvent.ACTION_DOWN, 50f, 50f);
        assertThat(grid.onLongClick(cell0)).isTrue();
        assertThat(lasso.isActive()).isTrue();
        assertThat(lasso.getAnchorPosition()).isZero();

        dispatchTouch(grid, t + 16, MotionEvent.ACTION_MOVE, 250f, 150f);
        assertThat(lasso.getCurrentPosition()).isEqualTo(5);
        assertThat(grid.isItemChecked(0)).isTrue();
        assertThat(grid.isItemChecked(1)).isTrue();
        assertThat(grid.isItemChecked(2)).isTrue();
        assertThat(grid.isItemChecked(3)).isTrue();
        assertThat(grid.isItemChecked(4)).isFalse(); // disabled
        assertThat(grid.isItemChecked(5)).isTrue();

        // Moving pointer into bottom edge hot zone triggers VSync proximity edge auto-scroll
        // and extends selection across newly scrolled-in cells.
        dispatchTouch(grid, t + 24, MotionEvent.ACTION_MOVE, 250f, 295f);
        long nowNanos = 1_000_000_000L;
        for (int frame = 0; frame < 30; frame++) {
            lasso.stepAutoScroll(nowNanos);
            nowNanos += 16_666_667L;
        }
        assertThat(grid.getFirstVisiblePosition()).isGreaterThan(0);
        assertThat(lasso.getCurrentPosition()).isGreaterThan(5);

        dispatchTouch(grid, t + 32, MotionEvent.ACTION_UP, 250f, 150f);
        assertThat(lasso.isActive()).isFalse();

        // close() detaches cleanly.
        lasso.close();
        lasso.startSelection(0);
        assertThat(lasso.isActive()).isFalse();
        assertThat(callbacks).isNotEmpty();
    }

    // -------------------------------------------------------------------------
    // 4. Expandable / Collapsible Sections (SectionAdapter)
    // -------------------------------------------------------------------------

    @Test
    public void sectionAdapterCollapseExpandModesMutationsAndStateRestore() {
        final SectionAdapter sections =
                new SectionAdapter(
                        8,
                        SectionAdapter.StableIdMode.ISOLATED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        final KeyedRows sectionA = new KeyedRows(10, 11, 12);
        final KeyedRows sectionB = new KeyedRows(20, 21, 22, 23);
        final KeyedRows sectionC = new KeyedRows(30, 31);

        sections.insertSection(0, sectionA, 1);
        sections.insertSection(1, sectionB, 2);
        sections.insertSection(2, sectionC, 3);

        final UpdateRecorder observer = new UpdateRecorder();
        sections.registerDataSetObserver(observer);

        // Defaults and unknown-key error checks.
        assertThat(sections.isSectionExpanded(1)).isTrue();
        assertThat(sections.getSectionCollapseMode(2)).isEqualTo(CollapseMode.HIDE_ALL);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> sections.setSectionExpanded(99, false));
        assertThatIllegalArgumentException().isThrownBy(() -> sections.isSectionExpanded(99));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> sections.setSectionCollapseMode(99, CollapseMode.HIDE_ALL));
        assertThatIllegalArgumentException().isThrownBy(() -> sections.getSectionCollapseMode(99));

        // Collapse section 2 in HIDE_ALL mode -> emits exact REMOVE(3, 4).
        final long idB0 = sections.getItemId(3);
        final long idB2 = sections.getItemId(5);
        final long idC0 = sections.getItemId(7);

        sections.setSectionExpanded(2, false);
        assertThat(sections.isSectionExpanded(2)).isFalse();
        assertThat(sections.getCount()).isEqualTo(5); // 3 + 0 + 2
        assertThat(sections.getItem(3)).isEqualTo(30);
        assertThat(sections.positionForStableId(idB0)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(sections.positionForStableId(idB2)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(sections.positionForStableId(idC0)).isEqualTo(3);
        assertThat(sections.getItemExtent(3, mRoot, true)).isEqualTo(50);
        assertThat(sections.getItemExtentPrefix(5, mRoot, true)).isEqualTo(250L);
        assertThat(observer.mLastUpdate.mapPosition(3)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(observer.mLastUpdate.mapPosition(7)).isEqualTo(3);

        // Idempotent collapse emits zero extra updates.
        final int updateCountBefore = observer.mUpdateCount;
        sections.setSectionExpanded(2, false);
        assertThat(observer.mUpdateCount).isEqualTo(updateCountBefore);

        // Child mutations while collapsed in HIDE_ALL emit ZERO spurious notifications.
        sectionB.mItems.add(24);
        sectionB.notifyItemRangeInserted(4, 1);
        sectionB.notifyItemRangeChanged(1, 1, "hiddenPayload");
        assertThat(observer.mUpdateCount).isEqualTo(updateCountBefore);
        assertThat(sections.getCount()).isEqualTo(5);

        // Switching collapse mode while collapsed HIDE_ALL -> KEEP_FIRST_ROW_HEADER inserts 1 row.
        sections.setSectionCollapseMode(2, CollapseMode.KEEP_FIRST_ROW_HEADER);
        assertThat(sections.getSectionCollapseMode(2))
                .isEqualTo(CollapseMode.KEEP_FIRST_ROW_HEADER);
        assertThat(sections.getCount()).isEqualTo(6); // 3 + 1 + 2
        assertThat(sections.getItem(3)).isEqualTo(20);
        assertThat(sections.getItem(4)).isEqualTo(30);
        assertThat(sections.positionForStableId(idB0)).isEqualTo(3);
        assertThat(sections.positionForStableId(idB2)).isEqualTo(LayoutManager.INVALID_POSITION);
        assertThat(sections.positionForStableId(idC0)).isEqualTo(4);
        assertThat(sections.getItemExtentPrefix(4, mRoot, true)).isEqualTo(200L);

        // In KEEP_FIRST_ROW_HEADER: mutating hidden rows (>=1) emits nothing, changing row 0 emits
        // CHANGE.
        final int beforeHiddenChange = observer.mUpdateCount;
        sectionB.notifyItemRangeChanged(2, 1, "stillHidden");
        assertThat(observer.mUpdateCount).isEqualTo(beforeHiddenChange);

        sectionB.notifyItemRangeChanged(0, 1, "headerPayload");
        assertThat(observer.mUpdateCount).isEqualTo(beforeHiddenChange + 1);
        assertThat(observer.mLastUpdate.payloadAt(3)).isEqualTo("headerPayload");

        // Expanding section 2 from KEEP_FIRST_ROW_HEADER emits exact INSERT(4, 4) keeping header 3
        // intact.
        sections.setSectionExpanded(2, true);
        assertThat(sections.getCount()).isEqualTo(10); // 3 + 5 + 2
        assertThat(sections.getItem(3)).isEqualTo(20);
        assertThat(sections.getItem(7)).isEqualTo(24);
        assertThat(sections.getItem(8)).isEqualTo(30);
        assertThat(observer.mLastUpdate.mapPosition(3)).isEqualTo(3);
        assertThat(observer.mLastUpdate.mapPosition(4)).isEqualTo(8);

        // Save & restore expanded state across a fresh SectionAdapter instance.
        sections.setSectionExpanded(1, false);
        sections.setSectionExpanded(3, false);
        final Bundle saved = sections.saveExpandedState();

        final SectionAdapter restored =
                new SectionAdapter(
                        8,
                        SectionAdapter.StableIdMode.ISOLATED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        restored.insertSection(0, new KeyedRows(10, 11, 12), 1);
        restored.insertSection(1, new KeyedRows(20, 21, 22), 2);
        // Key 3 is intentionally absent (e.g. removed section); key 4 is newly added.
        restored.insertSection(2, new KeyedRows(40, 41), 4);
        restored.setSectionExpanded(2, false);

        restored.restoreExpandedState(null); // no-op
        assertThat(restored.isSectionExpanded(2)).isFalse();

        restored.restoreExpandedState(saved);
        assertThat(restored.isSectionExpanded(1)).isFalse();
        assertThat(restored.isSectionExpanded(2)).isTrue();
        assertThat(restored.isSectionExpanded(4)).isTrue();
        assertThat(restored.getCount()).isEqualTo(5); // 0 + 3 + 2
    }

    // -------------------------------------------------------------------------
    // 5. Collapsing Hero / Floating Chrome Tracker
    // -------------------------------------------------------------------------

    @Test
    public void collapsingChromeTrackerComputesProgressHysteresisAndEdgeSnap() {
        final ListView<FixedRowsAdapter> list = createVerticalList(30, 100, 300, 300);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, 0f, 40f, 30f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, 200f, -1f, 30f, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CollapsingChromeTracker.attach(list, 200f, 40f, -1f, null));

        final List<String> states = new ArrayList<>();
        final CollapsingChromeTracker tracker =
                CollapsingChromeTracker.attach(
                        list,
                        200f,
                        50f,
                        40f,
                        (progress, visible) ->
                                states.add(Math.round(progress * 100) + ":" + visible));

        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();

        // Scroll down 30px (< 50px hide threshold): progress = 0.15, chrome stays visible.
        list.scrollByPixels(30);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.15f, within(1e-4f));
        assertThat(tracker.isChromeVisible()).isTrue();

        // Scroll down another 30px (cumulative 60px >= 50px): progress = 0.30, chrome hides!
        list.scrollByPixels(30);
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.30f, within(1e-4f));
        assertThat(tracker.isChromeVisible()).isFalse();

        // Scroll past collapseRangePx (200px): progress clamps at 1.0.
        list.scrollByPixels(240);
        assertThat(tracker.getCollapseProgress()).isEqualTo(1f);
        assertThat(tracker.isChromeVisible()).isFalse();

        // Scroll up 25px (< 40px show threshold): stays hidden.
        list.scrollByPixels(-25);
        assertThat(tracker.isChromeVisible()).isFalse();

        // Scroll up another 20px (cumulative 45px >= 40px): reveals chrome!
        list.scrollByPixels(-20);
        assertThat(tracker.isChromeVisible()).isTrue();

        // Hide again, then return all the way to offset 0 (< showThreshold from 20px -> still
        // reveals at 0!).
        list.scrollByPixels(60);
        assertThat(tracker.isChromeVisible()).isFalse();
        list.scrollByPixels(-315); // back to 0
        assertThat(list.getScrollOffsetPixels()).isZero();
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();

        // Edge snap on drag/fling settling to IDLE mid-collapse.
        tracker.setSnapHeaderToNearestEdge(true);
        assertThat(tracker.isSnapHeaderToNearestEdge()).isTrue();
        list.scrollByPixels(70); // progress = 0.35 (< 0.5)
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.35f, within(1e-4f));
        tracker.handleScrollStateChanged(ScrollState.dragging);
        tracker.handleScrollStateChanged(ScrollState.idle);
        assertThat(tracker.getCollapseProgress()).isZero();

        // Post-snap scroll continues smoothly from 0f without teleporting back to offset/range.
        list.scrollByPixels(60); // +60px from snapped 0f -> 0.30
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.30f, within(1e-4f));
        list.scrollByPixels(70); // +130px from snapped 0f -> 0.65 (>= 0.5)
        assertThat(tracker.getCollapseProgress()).isCloseTo(0.65f, within(1e-4f));
        tracker.handleScrollStateChanged(ScrollState.settling);
        tracker.handleScrollStateChanged(ScrollState.idle);
        assertThat(tracker.getCollapseProgress()).isEqualTo(1f);

        // reset() restores (0f, true) and close() detaches cleanly.
        tracker.reset();
        assertThat(tracker.getCollapseProgress()).isZero();
        assertThat(tracker.isChromeVisible()).isTrue();

        final int countBeforeClose = states.size();
        tracker.close();
        list.scrollByPixels(100);
        assertThat(states).hasSize(countBeforeClose);
    }

    // -------------------------------------------------------------------------
    // 6. Foldable Hinge-Aware Placement (FoldHingeBounds, GridLayoutManager)
    // -------------------------------------------------------------------------

    @Test
    public void foldHingeBoundsMathAndLaneSplittingHandlesSymmetricAsymmetricAndCreaseHinges() {
        assertThat(HingeSpanPolicy.values())
                .containsExactly(
                        HingeSpanPolicy.SPAN_ACROSS,
                        HingeSpanPolicy.LEFT_PANE_ONLY,
                        HingeSpanPolicy.RIGHT_PANE_ONLY);

        assertThat(FoldHingeBounds.NONE.isEmpty()).isTrue();
        assertThat(FoldHingeBounds.NONE.leftPaneWidth(1000)).isEqualTo(1000);
        assertThat(FoldHingeBounds.NONE.rightPaneWidth(1000)).isZero();
        assertThat(FoldHingeBounds.NONE.computeLeftLaneCount(1000, 4)).isEqualTo(4);

        // Defensive Rect copy check.
        final Rect mutable = new Rect(480, 0, 520, 1000);
        final FoldHingeBounds vertical = new FoldHingeBounds(mutable, true, true);
        mutable.set(0, 0, 0, 0);
        assertThat(vertical.isEmpty()).isFalse();
        assertThat(vertical.getHingeWidthPx()).isEqualTo(40);
        assertThat(vertical.getHingeHeightPx()).isEqualTo(1000);
        final Rect copy = vertical.getHingeRect();
        copy.set(1, 2, 3, 4);
        assertThat(vertical.getHingeRect()).isEqualTo(new Rect(480, 0, 520, 1000));

        assertThat(vertical.leftPaneWidth(1000)).isEqualTo(480);
        assertThat(vertical.rightPaneStart(1000)).isEqualTo(520);
        assertThat(vertical.rightPaneWidth(1000)).isEqualTo(480);
        assertThat(vertical.computeLeftLaneCount(1000, 4)).isEqualTo(2);
        assertThat(vertical.computeLeftLaneCount(1000, 2)).isEqualTo(1);

        // Extreme asymmetry still guarantees >= 1 lane on each non-empty pane when totalLanes >= 2.
        final FoldHingeBounds skewed = new FoldHingeBounds(new Rect(50, 0, 70, 1000), true, true);
        assertThat(skewed.computeLeftLaneCount(1000, 4)).isEqualTo(1);

        // 0px vertical crease is non-empty and splits panes cleanly.
        final FoldHingeBounds crease = new FoldHingeBounds(new Rect(500, 0, 500, 1000), true, true);
        assertThat(crease.isEmpty()).isFalse();
        assertThat(crease.getHingeWidthPx()).isZero();
        assertThat(crease.leftPaneWidth(1000)).isEqualTo(500);
        assertThat(crease.rightPaneStart(1000)).isEqualTo(500);
        assertThat(crease.rightPaneWidth(1000)).isEqualTo(500);

        // Horizontal tabletop hinge geometry.
        final FoldHingeBounds horizontal =
                new FoldHingeBounds(new Rect(0, 470, 1000, 530), false, true);
        assertThat(horizontal.isEmpty()).isFalse();
        assertThat(horizontal.isVerticalHinge()).isFalse();
        assertThat(horizontal.topPaneHeight(1000)).isEqualTo(470);
        assertThat(horizontal.bottomPaneStart(1000)).isEqualTo(530);
        assertThat(horizontal.bottomPaneHeight(1000)).isEqualTo(470);
    }

    @Test
    public void gridViewPartitionsLanesAroundVerticalSeparatingHingeWithoutCrossingFold() {
        final GridView<FixedRowsAdapter> grid = new GridView<>(mActivity);
        grid.setFixedLaneCount(4);
        grid.setAdapter(new FixedRowsAdapter(16, 100, true));
        mRoot.addView(grid, new FrameLayout.LayoutParams(1000, 400));

        // 1. Symmetric vertical separating hinge [480, 520] (40px gutter): 2 left + 2 right lanes.
        final FoldHingeBounds symmetricHinge =
                new FoldHingeBounds(new Rect(480, 0, 520, 400), true, true);
        grid.setFoldHingeBounds(symmetricHinge);
        assertThat(grid.getFoldHingeBounds()).isEqualTo(symmetricHinge);
        relayout(grid, 1000, 400);

        final View c0 = grid.sceneLayout().getViewForPosition(0);
        final View c1 = grid.sceneLayout().getViewForPosition(1);
        final View c2 = grid.sceneLayout().getViewForPosition(2);
        final View c3 = grid.sceneLayout().getViewForPosition(3);
        assertThat(c0).isNotNull();
        assertThat(c1).isNotNull();
        assertThat(c2).isNotNull();
        assertThat(c3).isNotNull();

        assertThat(c0.getLeft()).isZero();
        assertThat(c0.getRight()).isEqualTo(240);
        assertThat(c1.getLeft()).isEqualTo(240);
        assertThat(c1.getRight()).isEqualTo(480); // Stops at hinge left!
        assertThat(c2.getLeft()).isEqualTo(520); // Starts at hinge right!
        assertThat(c2.getRight()).isEqualTo(760);
        assertThat(c3.getLeft()).isEqualTo(760);
        assertThat(c3.getRight()).isEqualTo(1000);

        // 2. Asymmetric hinge [380, 420] with 3 lanes -> 1 left lane (380px) + 2 right lanes (290px
        // each).
        grid.setFixedLaneCount(3);
        grid.setFoldHingeBounds(new FoldHingeBounds(new Rect(380, 0, 420, 400), true, true));
        relayout(grid, 1000, 400);

        final View a0 = grid.sceneLayout().getViewForPosition(0);
        final View a1 = grid.sceneLayout().getViewForPosition(1);
        final View a2 = grid.sceneLayout().getViewForPosition(2);
        assertThat(a0).isNotNull();
        assertThat(a1).isNotNull();
        assertThat(a2).isNotNull();
        assertThat(a0.getLeft()).isZero();
        assertThat(a0.getRight()).isEqualTo(380);
        assertThat(a1.getLeft()).isEqualTo(420);
        assertThat(a1.getRight()).isEqualTo(710);
        assertThat(a2.getLeft()).isEqualTo(710);
        assertThat(a2.getRight()).isEqualTo(1000);

        // 3. Clearing hinge restores standard uniform 4-column 250px math.
        grid.setFixedLaneCount(4);
        grid.setFoldHingeBounds(null);
        relayout(grid, 1000, 400);
        final View u1 = grid.sceneLayout().getViewForPosition(1);
        final View u2 = grid.sceneLayout().getViewForPosition(2);
        assertThat(u1).isNotNull();
        assertThat(u2).isNotNull();
        assertThat(u1.getRight()).isEqualTo(500);
        assertThat(u2.getLeft()).isEqualTo(500);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private ListView<FixedRowsAdapter> createVerticalList(
            final int count, final int itemHeight, final int width, final int height) {
        return createVerticalList(new FixedRowsAdapter(count, itemHeight, true), width, height);
    }

    private ListView<FixedRowsAdapter> createVerticalList(
            final FixedRowsAdapter adapter, final int width, final int height) {
        final ListView<FixedRowsAdapter> list = new ListView<>(mActivity);
        list.setAdapter(adapter);
        list.scrollToPositionWithOffset(0, 0);
        mRoot.addView(list, new FrameLayout.LayoutParams(width, height));
        relayout(list, width, height);
        return list;
    }

    private static void relayout(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void advanceFrames(final int frames) {
        for (int i = 0; i < frames; i++) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16));
        }
    }

    private static KeyEvent downKey(final int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }

    private static void dispatchTouch(
            final View target, final long timeMs, final int action, final float x, final float y) {
        final MotionEvent event = MotionEvent.obtain(timeMs, timeMs, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private int simulateAutoScrollDistance(final int hz) {
        final ListView<FixedRowsAdapter> list = createVerticalList(100, 100, 300, 300);
        final ItemGestures gestures =
                new ItemGestures(
                        list,
                        new OnItemGestureListener() {
                            @Override
                            public boolean canDrag(final int position) {
                                return true;
                            }

                            @Override
                            public boolean onMove(final int fromPosition, final int toPosition) {
                                return true;
                            }

                            @Override
                            public boolean canSwipe(final int position, final int direction) {
                                return false;
                            }

                            @Override
                            public boolean onSwipe(final int position, final int direction) {
                                return false;
                            }
                        },
                        list.sceneLayout());
        final View row0 = list.sceneLayout().getViewForPosition(0);
        assertThat(row0).isNotNull();
        final long downMs = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(downMs, downMs, MotionEvent.ACTION_DOWN, 150f, 50f, 0);
        final MotionEvent move =
                MotionEvent.obtain(downMs, downMs + 10, MotionEvent.ACTION_MOVE, 150f, 290f, 0);
        try {
            gestures.touch(down);
            assertThat(gestures.pickUp(row0)).isTrue();
            gestures.touch(move);
        } finally {
            down.recycle();
            move.recycle();
        }
        // Cancel scheduled Choreographer callback so we step purely with deterministic frame times.
        list.removeCallbacks(gestures.mAutoScroller);
        final long startOffset = list.getScrollOffsetPixels();
        final long frameNanos = 1_000_000_000L / hz;
        long nowNanos = 1_000_000_000L;
        // Seed timestamp on frame 0, then advance exactly 1.0s worth of frames.
        gestures.stepAutoScroll(nowNanos);
        final long seededOffset = list.getScrollOffsetPixels();
        for (int frame = 0; frame < hz; frame++) {
            nowNanos += frameNanos;
            gestures.stepAutoScroll(nowNanos);
        }
        final long endOffset = list.getScrollOffsetPixels();
        gestures.cancel();
        assertThat(seededOffset).isGreaterThanOrEqualTo(startOffset);
        return (int) (endOffset - seededOffset);
    }

    private static final class FakeClock implements HapticDetentController.Clock {
        long mNowMs;

        FakeClock(final long initialMs) {
            mNowMs = initialMs;
        }

        @Override
        public long nowMs() {
            return mNowMs;
        }
    }

    private static final class RecordingView extends View {
        final List<Integer> mConstants = new ArrayList<>();

        RecordingView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mConstants.add(feedbackConstant);
            return true;
        }
    }

    private static final class RecordingListView extends ListView<FixedRowsAdapter> {
        final List<Integer> mHapticConstants = new ArrayList<>();

        RecordingListView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mHapticConstants.add(feedbackConstant);
            return true;
        }
    }

    private static final class FixedRowsAdapter extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final int mExtent;
        private final boolean mStableIds;
        private final int mWidthParam;
        private final int mHeightParam;
        final List<Integer> mDisabledPositions = new ArrayList<>();

        FixedRowsAdapter(final int count, final int extent, final boolean stableIds) {
            this(count, extent, stableIds, ViewGroup.LayoutParams.MATCH_PARENT, extent);
        }

        FixedRowsAdapter(
                final int count,
                final int extent,
                final boolean stableIds,
                final int widthParam,
                final int heightParam) {
            mCount = count;
            mExtent = extent;
            mStableIds = stableIds;
            mWidthParam = widthParam;
            mHeightParam = heightParam;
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
            return position + 1000L;
        }

        @Override
        public boolean hasStableIds() {
            return mStableIds;
        }

        @Override
        public boolean areAllItemsEnabled() {
            return mDisabledPositions.isEmpty();
        }

        @Override
        public boolean isEnabled(final int position) {
            return !mDisabledPositions.contains(position);
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return mExtent;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setFocusable(true);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidthParam, mHeightParam));
            if (mHeightParam > 0) {
                view.setMinimumHeight(mHeightParam);
            }
            if (mWidthParam > 0) {
                view.setMinimumWidth(mWidthParam);
            }
            return view;
        }
    }

    private static final class KeyedRows extends IncrementalAdapter
            implements FixedItemExtentProvider {
        final List<Integer> mItems = new ArrayList<>();

        KeyedRows(final Integer... ids) {
            Collections.addAll(mItems, ids);
        }

        @Override
        public int getCount() {
            return mItems.size();
        }

        @Override
        public Object getItem(final int position) {
            return mItems.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mItems.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
            return 50;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            return convertView != null ? convertView : new View(parent.getContext());
        }
    }

    private static final class UpdateRecorder extends ItemUpdateObserver {
        int mUpdateCount;
        AdapterUpdate mLastUpdate;

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            mUpdateCount++;
            mLastUpdate = update;
        }

        @Override
        public void onChanged() {
            mUpdateCount++;
            mLastUpdate = null;
        }
    }
}
