// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class TvFocusInputAndScrollHardeningTest {
    private static final int WIDTH = 300;
    private static final int HEIGHT = 300;
    private static final int ITEM_HEIGHT = 100;
    private static final int CARD_BUTTON_ID = 0x51001;
    private static final int LEFT_BTN = 0x51010;
    private static final int CENTER_BTN = 0x51011;
    private static final int RIGHT_BTN = 0x51012;

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class);
        mActivity = mController.setup().visible().windowFocusChanged(true).get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
        shadowOf(Looper.getMainLooper()).idle();
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    // -------------------------------------------------------------------------
    // 1. Default FOCUS_AFTER_DESCENDANTS & XML override preservation
    // -------------------------------------------------------------------------

    @Test
    public void defaultDescendantFocusabilityIsAfterDescendantsAndRespectsExplicitXmlOverride() {
        final RecordingListView programmatic = new RecordingListView(mActivity);
        assertThat(programmatic.getDescendantFocusability())
                .isEqualTo(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        final MutableCardAdapter adapter = new MutableCardAdapter(6, ITEM_HEIGHT, true, false);
        programmatic.setAdapter(adapter);
        mountAndLayout(programmatic, WIDTH, HEIGHT);
        assertThat(programmatic.requestFocus()).isTrue();
        assertThat(programmatic.findFocus()).isSameAs(rowAt(programmatic, 0));

        // Non-focusable rows still fall back to container focus.
        final RecordingListView nonFocusableList = new RecordingListView(mActivity);
        nonFocusableList.setAdapter(new MutableCardAdapter(4, ITEM_HEIGHT, false, false));
        mRoot.removeAllViews();
        mountAndLayout(nonFocusableList, WIDTH, HEIGHT);
        assertThat(nonFocusableList.requestFocus()).isTrue();
        assertThat(nonFocusableList.isFocused()).isTrue();

        // Inflated XML without android:descendantFocusability defaults to FOCUS_AFTER_DESCENDANTS.
        final View defaultXml =
                LayoutInflater.from(mActivity)
                        .inflate(R.layout.surface_vertical_list_view, mRoot, false);
        final ListView<?> defaultList = defaultXml.findViewById(R.id.surface_vertical_list_view);
        assertThat(defaultList.getDescendantFocusability())
                .isEqualTo(ViewGroup.FOCUS_AFTER_DESCENDANTS);

        // Inflated XML with explicit android:descendantFocusability="beforeDescendants" preserves
        // it.
        final ListView<?> explicitBefore =
                (ListView<?>)
                        LayoutInflater.from(mActivity)
                                .inflate(
                                        R.layout.tv_descendant_focusability_explicit, mRoot, false);
        assertThat(explicitBefore.getDescendantFocusability())
                .isEqualTo(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
    }

    // -------------------------------------------------------------------------
    // 2. Confirm & long-press keys (incl. BUTTON_A) + BUTTON_B multi-select
    // -------------------------------------------------------------------------

    @Test
    public void confirmKeysActivateFocusedCardAndHostSelectionWithClickSoundAndPressedState() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(6, ITEM_HEIGHT, true, false));
        final List<Integer> clicks = new ArrayList<>();
        list.setOnItemClickListener((parent, view, position, id) -> clicks.add(position));
        mountAndLayout(list, WIDTH, HEIGHT);

        final View row1 = rowAt(list, 1);
        assertThat(row1.requestFocus()).isTrue();

        final int[] confirmKeys = {
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A
        };
        for (int i = 0; i < confirmKeys.length; i++) {
            final int key = confirmKeys[i];
            final long t = 1000L + i * 100L;
            final KeyEvent down = new KeyEvent(t, t, KeyEvent.ACTION_DOWN, key, 0);
            assertThat(list.dispatchKeyEvent(down)).isTrue();
            assertThat(row1.isPressed()).isTrue();

            final KeyEvent up = new KeyEvent(t, t + 20L, KeyEvent.ACTION_UP, key, 0);
            assertThat(list.dispatchKeyEvent(up)).isTrue();
            assertThat(clicks).hasSize(i + 1);
            assertThat(clicks.get(i)).isEqualTo(1);
        }
        assertThat(list.mSounds)
                .containsExactly(
                        SoundEffectConstants.CLICK,
                        SoundEffectConstants.CLICK,
                        SoundEffectConstants.CLICK,
                        SoundEffectConstants.CLICK);

        // Canceled UP does not trigger onClick.
        final long cancelT = 2000L;
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        cancelT,
                                        cancelT,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_BUTTON_A,
                                        0)))
                .isTrue();
        final KeyEvent canceledUp =
                new KeyEvent(
                        cancelT,
                        cancelT + 20L,
                        KeyEvent.ACTION_UP,
                        KeyEvent.KEYCODE_BUTTON_A,
                        0,
                        0,
                        -1,
                        0,
                        KeyEvent.FLAG_CANCELED);
        assertThat(list.dispatchKeyEvent(canceledUp)).isTrue();
        assertThat(clicks).hasSize(4);

        // Host-focused non-focusable rows invoke click for selected position.
        final RecordingListView hostFocused = new RecordingListView(mActivity);
        hostFocused.setAdapter(new MutableCardAdapter(5, ITEM_HEIGHT, false, false));
        final List<Integer> hostClicks = new ArrayList<>();
        hostFocused.setOnItemClickListener((parent, view, pos, id) -> hostClicks.add(pos));
        mRoot.removeAllViews();
        mountAndLayout(hostFocused, WIDTH, HEIGHT);
        assertThat(hostFocused.requestFocus()).isTrue();
        assertThat(hostFocused.isFocused()).isTrue();
        hostFocused.setSelection(2);
        pressKey(hostFocused, KeyEvent.KEYCODE_DPAD_CENTER, 3000L);
        assertThat(hostClicks).containsExactly(2);
    }

    @Test
    public void confirmKeyLongPressFiresOnLongClickWithHapticAndSuppressesClickOnUp() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(5, ITEM_HEIGHT, true, false));
        final List<Integer> clicks = new ArrayList<>();
        final List<Integer> longClicks = new ArrayList<>();
        list.setOnItemClickListener((parent, view, pos, id) -> clicks.add(pos));
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            longClicks.add(pos);
            return true;
        });
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        final long t = 4000L;
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        t,
                                        t,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_CENTER,
                                        0)))
                .isTrue();
        final KeyEvent longRepeat =
                new KeyEvent(
                        t,
                        t + 500L,
                        KeyEvent.ACTION_DOWN,
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        1,
                        0,
                        -1,
                        0,
                        KeyEvent.FLAG_LONG_PRESS);
        assertThat(list.dispatchKeyEvent(longRepeat)).isTrue();
        assertThat(longClicks).containsExactly(0);
        assertThat(list.mHaptics).contains(HapticFeedbackConstants.LONG_PRESS);

        final KeyEvent up =
                new KeyEvent(t, t + 550L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0);
        assertThat(list.dispatchKeyEvent(up)).isTrue();
        assertThat(clicks).isEmpty();
    }

    @Test
    public void clickableDescendantConsumesConfirmKeyWithoutDoubleFiringItemClick() {
        final RecordingListView list = new RecordingListView(mActivity);
        final List<Integer> itemClicks = new ArrayList<>();
        final List<Integer> buttonClicks = new ArrayList<>();
        list.setAdapter(new ClickableChildAdapter(4, buttonClicks));
        list.setOnItemClickListener((parent, view, pos, id) -> itemClicks.add(pos));
        mountAndLayout(list, WIDTH, HEIGHT);

        final View button = rowAt(list, 0).findViewById(CARD_BUTTON_ID);
        assertThat(button.requestFocus()).isTrue();
        pressKey(list, KeyEvent.KEYCODE_ENTER, 5000L);

        assertThat(buttonClicks).containsExactly(0);
        assertThat(itemClicks).isEmpty();
    }

    @Test
    public void confirmKeyReturnsFalseWithoutHandlersAndButtonBCancelsActiveMultiSelectOnly() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(5, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        // No listeners, no multi-select, no tap-to-snap => confirm key returns false.
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
                .isFalse();

        // Enable multi-select: confirm key toggles checked state; BUTTON_B clears when non-empty
        // and returns false when empty (so platform falls back to BACK).
        list.setMultiSelectEnabled(true);
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B)))
                .isFalse();

        pressKey(list, KeyEvent.KEYCODE_BUTTON_A, 6000L);
        assertThat(list.getCheckedItemIds().length).isEqualTo(1);
        assertThat(list.isItemChecked(0)).isTrue();

        final long t = 6100L;
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0)))
                .isTrue();
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        t,
                                        t + 20L,
                                        KeyEvent.ACTION_UP,
                                        KeyEvent.KEYCODE_BUTTON_B,
                                        0)))
                .isTrue();
        assertThat(list.getCheckedItemIds().length).isZero();

        // Once empty, BUTTON_B is NOT swallowed.
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        t + 50L,
                                        t + 50L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_BUTTON_B,
                                        0)))
                .isFalse();
    }

    // -------------------------------------------------------------------------
    // 3. TV Navigation Sound Effects & HapticDetentController
    // -------------------------------------------------------------------------

    @Test
    @Config(sdk = 30)
    public void navigationSoundEffectsPreApi31EmitDirectionAndStaySilentAtBoundaries() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(3, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        // Top boundary no-op: silent!
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_UP, 1000L)).isFalse();
        assertThat(list.mSounds).isEmpty();

        // Down -> pos 1, Down -> pos 2.
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1100L)).isTrue();
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1200L)).isTrue();
        // Bottom boundary no-op: silent!
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1300L)).isFalse();
        // Up -> pos 1.
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_UP, 1400L)).isTrue();

        assertThat(list.mSounds)
                .containsExactly(
                        SoundEffectConstants.NAVIGATION_DOWN,
                        SoundEffectConstants.NAVIGATION_DOWN,
                        SoundEffectConstants.NAVIGATION_UP);
    }

    @Test
    @Config(sdk = 35)
    public void navigationSoundEffectsApi31PlusDistinguishSinglePressAndHeldRepeat() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(10, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        // Initial press at t=1000.
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1000L,
                                        1000L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        0)))
                .isTrue();
        // Held repeat at t=1120 (>= 90ms throttle).
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1000L,
                                        1120L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        1)))
                .isTrue();

        assertThat(list.mSounds)
                .containsExactly(
                        SoundEffectConstants.NAVIGATION_DOWN,
                        SoundEffectConstants.NAVIGATION_REPEAT_DOWN);
    }

    @Test
    public void hapticDetentControllerRespectsActualPerformHapticFeedbackReturnValue() {
        final long[] now = {1000L};
        final HapticDetentConfig config =
                new HapticDetentConfig.Builder().setMinIntervalMs(100L).build();
        final HapticDetentController controller = new HapticDetentController(config, () -> now[0]);

        final RejectingHapticView tvHost = new RejectingHapticView(mActivity);
        tvHost.mAccept = false;
        assertThat(controller.trigger(tvHost, HapticDetentType.CONFIRM, 0f)).isFalse();
        assertThat(tvHost.mCalls).isEqualTo(1);

        // Cooldown was NOT consumed when host rejected haptics!
        now[0] = 1010L;
        tvHost.mAccept = true;
        assertThat(controller.trigger(tvHost, HapticDetentType.CONFIRM, 0f)).isTrue();
        assertThat(tvHost.mCalls).isEqualTo(2);

        // Now cooldown IS active.
        now[0] = 1050L;
        assertThat(controller.trigger(tvHost, HapticDetentType.CONFIRM, 0f)).isFalse();
        assertThat(tvHost.mCalls).isEqualTo(2);
    }

    // -------------------------------------------------------------------------
    // 4. Smooth Single-Pass D-Pad Scroll, Untransformed Keyline, Sticky Header,
    //    count == 1 Scroll, Repeat Throttling & ADPF Hint, Touch -> D-Pad Exit
    // -------------------------------------------------------------------------

    @Test
    public void adjacentOffscreenDpadScrollsIncrementallyWithoutTeleportingToRowZero() {
        final RecordingListView list = new RecordingListView(mActivity);
        final MutableCardAdapter adapter = new MutableCardAdapter(10, ITEM_HEIGHT, true, false);
        list.setAdapter(adapter);
        mountAndLayout(list, WIDTH, HEIGHT);

        // Initially rows 0, 1, 2 fill [0, 300].
        final View row1 = rowAt(list, 1);
        final View row2 = rowAt(list, 2);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();
        list.mScrollDispatches = 0;

        // Visible-to-visible moves (0 -> 1 -> 2) require ZERO scrollForInput passes!
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1000L)).isTrue();
        assertThat(list.findFocus()).isSameAs(row1);
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1100L)).isTrue();
        assertThat(list.findFocus()).isSameAs(row2);
        assertThat(list.mScrollDispatches).isZero();

        // Moving from row 2 to undrawn row 3 scrolls incrementally by 100px (NOT teleport to y=0!).
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1200L)).isTrue();
        final View row3 = rowAt(list, 3);
        assertThat(list.findFocus()).isSameAs(row3);
        assertThat(row3.getTop()).isEqualTo(200);
        assertThat(row3.getBottom()).isEqualTo(300);
        // Existing rows 1 and 2 stayed attached without destructive releaseDrawnCells().
        assertThat(rowAt(list, 1)).isSameAs(row1);
        assertThat(rowAt(list, 2)).isSameAs(row2);
        assertThat(row1.getTop()).isZero();
        assertThat(row2.getTop()).isEqualTo(100);
        assertThat(list.mScrollDispatches).isEqualTo(1);
    }

    @Test
    public void focusKeylineUsesUntransformedLayoutCoordsUnder3dSpatialTransform() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(20, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        list.scrollToPositionWithOffset(6, 0);
        idle();

        final View row7 = rowAt(list, 7);
        // Apply strong 3D spatial transforms simulating CoverFlow / Wheel transforms.
        row7.setTranslationY(47f);
        row7.setScaleY(0.7f);
        row7.setRotationX(35f);

        list.setFocusAlignment(new SnapAlignment(0.5, 0.5));
        assertThat(row7.requestFocus()).isTrue();
        idle();

        // Untransformed row height is 100 inside 300px viewport -> center top must be 100!
        assertThat(row7.getTop()).isEqualTo(100);
    }

    @Test
    public void stickyHeaderClearanceUncoversCardBehindPinnedHeadingInFocusItemAndKeyline() {
        final View inflatedSticky =
                LayoutInflater.from(mActivity)
                        .inflate(R.layout.sticky_pattern_vertical, mRoot, false);
        @SuppressWarnings("unchecked")
        final GridPatternView<SectionAdapter> grid =
                (GridPatternView<SectionAdapter>) inflatedSticky.findViewById(R.id.sticky_pattern);
        final MutableCardAdapter section0 = new MutableCardAdapter(12, 80, true, false);
        final SectionAdapter sections = new SectionAdapter(2, true);
        sections.insertSection(0, section0);
        final SectionLayoutLookup<Object> lookup =
                child -> SectionLayout.rows().withPinnedHeader(48);
        grid.setAdapter(sections);
        grid.setSectionLayoutLookup(lookup);
        mountAndLayout(grid, 200, 240);

        // Scroll down so header (pos 0) pins at [0, 48] and body item 1 is partially behind it.
        ((AbstractAdapterView<?, ?>) grid).scrollForInput(-130);
        final View pinned = ((AbstractAdapterView<?, ?>) grid).sceneLayout().getPinnedHeading();
        assertThat(pinned).isNotNull();
        final int pinnedBottom = pinned.getBottom();
        assertThat(pinnedBottom).isGreaterThan(0);

        final View item2 = ((AbstractAdapterView<?, ?>) grid).sceneLayout().getViewForPosition(2);
        assertThat(item2).isNotNull();
        assertThat(item2.requestFocus()).isTrue();

        // Pressing DPAD_UP to item 1 (which is behind the pinned header) clears the pinned header!
        assertThat(pressKey(grid, KeyEvent.KEYCODE_DPAD_UP, 1000L)).isTrue();
        final View item1 = ((AbstractAdapterView<?, ?>) grid).sceneLayout().getViewForPosition(1);
        assertThat(grid.findFocus()).isSameAs(item1);
        assertThat(item1.getTop()).isGreaterThanOrEqualTo(pinnedBottom);

        // FocusKeylineController with SnapAlignment.START also clears the pinned header!
        ((AbstractAdapterView<?, ?>) grid).scrollForInput(-40);
        grid.setFocusAlignment(SnapAlignment.START);
        assertThat(item2.requestFocus()).isTrue();
        idle();
        final View pinnedAfter =
                ((AbstractAdapterView<?, ?>) grid).sceneLayout().getPinnedHeading();
        assertThat(pinnedAfter).isNotNull();
        assertThat(item2.getTop()).isGreaterThanOrEqualTo(pinnedAfter.getBottom());
    }

    @Test
    public void singleOversizedItemScrollsSmoothlyByTwentyPercentOnDpad() {
        final View inflated =
                LayoutInflater.from(mActivity)
                        .inflate(R.layout.surface_vertical_list_view, mRoot, false);
        @SuppressWarnings("unchecked")
        final ListView<Adapter> list =
                (ListView<Adapter>) inflated.findViewById(R.id.surface_vertical_list_view);
        list.setAdapter(new MutableCardAdapter(1, 1000, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);

        final View onlyItem = rowAt(list, 0);
        assertThat(onlyItem.requestFocus()).isTrue();
        assertThat(onlyItem.getTop()).isZero();

        // Viewport is 300px => 20% = 60px per press.
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1000L)).isTrue();
        assertThat(onlyItem.getTop()).isEqualTo(-60);

        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_UP, 1100L)).isTrue();
        assertThat(onlyItem.getTop()).isZero();
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_UP, 1200L)).isFalse();
    }

    @Test
    public void rapidHeldDpadRepeatsThrottleAndEmitAdpfWorkloadHint() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(30, ITEM_HEIGHT, true, false));
        final List<WorkloadHintSink.Reason> hints = new ArrayList<>();
        list.setWorkloadHintSink((cpu, gpu, reason) -> hints.add(reason));
        mountAndLayout(list, WIDTH, HEIGHT);
        setWindowVisibility(list, View.VISIBLE);
        assertThat(rowAt(list, 2).requestFocus()).isTrue();

        // Initial press at t=1000 -> moves to pos 3 (triggers scroll).
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1000L,
                                        1000L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        0)))
                .isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        // Rapid repeat at t=1030 (+30ms < 90ms): throttled, still at pos 3!
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1000L,
                                        1030L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        1)))
                .isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        // Repeat at t=1100 (+100ms >= 90ms): advances to pos 4 and emits PROGRAMMATIC_JUMP hint!
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1000L,
                                        1100L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        2)))
                .isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(4);
        assertThat(hints).contains(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
    }

    @Test
    public void touchModeDpadKeyCleanlyEntersVisibleEnabledItem() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(6, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        list.clearFocus();
        list.mForceTouchMode = true;
        assertThat(list.findFocus()).isNull();

        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1000L)).isTrue();
        assertThat(list.getSelectedItemPosition()).isEqualTo(0);
        assertThat(list.findFocus()).isNotNull();
    }

    // -------------------------------------------------------------------------
    // 5. Focus Preservation & Nested-Shelf Continuity
    // -------------------------------------------------------------------------

    @Test
    public void diffRemovalAccordionCollapseAndPrependPreserveFocusOnDrawnItemOrHeader() {
        // 5a: Diff removal of focused item falls back to nearest drawn enabled item.
        final RecordingListView list = new RecordingListView(mActivity);
        final MutableCardAdapter adapter = new MutableCardAdapter(6, ITEM_HEIGHT, true, false);
        list.setAdapter(adapter);
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 2).requestFocus()).isTrue();
        adapter.removeAt(2);
        relayout(list, WIDTH, HEIGHT);
        assertThat(list.findFocus()).isNotNull();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(2);

        // 5b: Accordion collapse falls back to collapsed section header (pos 0).
        mRoot.removeAllViews();
        final RecordingListView accordion = new RecordingListView(mActivity);
        final SectionAdapter sections = new SectionAdapter(2, true);
        final MutableCardAdapter sec0 = new MutableCardAdapter(4, ITEM_HEIGHT, true, false);
        final MutableCardAdapter sec1 = new MutableCardAdapter(4, ITEM_HEIGHT, true, false);
        sections.insertSection(0, sec0, 100);
        sections.insertSection(1, sec1, 200);
        sections.setSectionCollapseMode(100, SectionAdapter.CollapseMode.KEEP_FIRST_ROW_HEADER);
        accordion.setAdapter(sections);
        mountAndLayout(accordion, WIDTH, HEIGHT);
        assertThat(rowAt(accordion, 2).requestFocus()).isTrue();
        sections.setSectionExpanded(100, false);
        relayout(accordion, WIDTH, HEIGHT);
        assertThat(accordion.findFocus()).isSameAs(rowAt(accordion, 0));

        // 5c: PIN_TOP_IF_AT_TOP prepend pushing focused item off-screen falls back to drawn item.
        mRoot.removeAllViews();
        final RecordingListView feed = new RecordingListView(mActivity);
        feed.setPrependAnchorPolicy(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);
        final MutableCardAdapter feedAdapter = new MutableCardAdapter(6, ITEM_HEIGHT, true, false);
        feed.setAdapter(feedAdapter);
        mountAndLayout(feed, WIDTH, HEIGHT);
        assertThat(rowAt(feed, 0).requestFocus()).isTrue();
        feedAdapter.prepend(10);
        relayout(feed, WIDTH, HEIGHT);
        assertThat(feed.findFocus()).isNotNull();
        assertThat(feed.getPositionForView(feed.findFocus())).isBetween(0, 2);
    }

    @Test
    public void nestedBoundShelfPreservesRememberedCardAcrossOuterDataUpdate() {
        final ShelfStateStore store = new ShelfStateStore();
        final RecordingListView outer = new RecordingListView(mActivity);
        final NestedShelfAdapter outerAdapter = new NestedShelfAdapter(store);
        outer.setAdapter(outerAdapter);
        mountAndLayout(outer, WIDTH, HEIGHT);

        final ListView<?> shelf0 = outerAdapter.mShelf0;
        assertThat(shelf0).isNotNull();
        shelf0.scrollToPositionWithOffset(4, 0);
        relayout(shelf0, WIDTH, ITEM_HEIGHT);
        final View card5Btn =
                shelf0.sceneLayout().getViewForPosition(5).findViewById(CARD_BUTTON_ID);
        assertThat(card5Btn.requestFocus()).isTrue();
        assertThat(shelf0.getPositionForView(shelf0.findFocus())).isEqualTo(5);

        // Mutate outer feed -> restoreFocusAfterUpdate must delegate to nested bound shelf, NOT
        // clobber card 5 with card 0 via row.findViewById(CARD_BUTTON_ID)!
        outerAdapter.mRows.add(1, 99L);
        outerAdapter.notifyItemRangeInserted(1, 1);
        relayout(outer, WIDTH, HEIGHT);

        assertThat(shelf0.findFocus()).isNotNull();
        assertThat(shelf0.getPositionForView(shelf0.findFocus())).isEqualTo(5);
    }

    @Test
    public void requestShelfFocusArmsPendingRestoreAndRevealsOffscreenRememberedCard() {
        final ShelfStateStore store = new ShelfStateStore();
        final MutableCardAdapter cards = new MutableCardAdapter(15, 80, true, true);

        final ListView<MutableCardAdapter> first = horizontalShelf();
        store.bind(42L, first, cards);
        mountAndLayout(first, 240, 80);
        first.scrollToPositionWithOffset(5, 0);
        relayout(first, 240, 80);
        assertThat(rowAt(first, 6).requestFocus()).isTrue();
        mRoot.removeView(first);

        // Rebind to fresh shelf -> mPendingRestore != null before first layout.
        final ListView<MutableCardAdapter> second = horizontalShelf();
        store.bind(42L, second, cards);
        mRoot.addView(second, new FrameLayout.LayoutParams(240, 80));
        // Calling requestFocus BEFORE layout arms mRestoreShelfFocus so layout commit restores it!
        second.requestFocus(View.FOCUS_FORWARD);
        relayout(second, 240, 80);
        assertThat(second.findFocus()).isNotNull();
        assertThat(second.getPositionForView(second.findFocus())).isEqualTo(6);

        // Scroll shelf away so remembered card 6 is off-screen, clear focus, then re-enter.
        final View outside = new View(mActivity);
        outside.setFocusableInTouchMode(true);
        mRoot.addView(outside, new FrameLayout.LayoutParams(10, 10));
        assertThat(outside.requestFocus()).isTrue();
        second.scrollToPositionWithOffset(0, 0);
        relayout(second, 240, 80);
        assertThat(second.sceneLayout().isPositionDrawn(6)).isFalse();

        // TAB entry clamps cleanly to nearest drawn card without scrolling; D-pad entry reveals 6!
        assertThat(second.requestFocus(View.FOCUS_FORWARD)).isTrue();
        assertThat(second.getPositionForView(second.findFocus())).isEqualTo(2);
        assertThat(outside.requestFocus()).isTrue();
        // Re-save card 6 as remembered and scroll away so D-pad entry reveals off-screen card 6.
        second.scrollToPositionWithOffset(5, 0);
        relayout(second, 240, 80);
        assertThat(rowAt(second, 6).requestFocus()).isTrue();
        assertThat(outside.requestFocus()).isTrue();
        second.scrollToPositionWithOffset(0, 0);
        relayout(second, 240, 80);
        assertThat(second.sceneLayout().isPositionDrawn(6)).isFalse();
        assertThat(second.requestFocus(View.FOCUS_DOWN)).isTrue();
        assertThat(second.getPositionForView(second.findFocus())).isEqualTo(6);
    }

    @Test
    public void focusItemPassesOutgoingRectForHorizontalContinuityAcrossRows() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new ThreeColumnRowAdapter(5));
        mountAndLayout(list, WIDTH, HEIGHT);

        final View rightRow0 = rowAt(list, 0).findViewById(RIGHT_BTN);
        assertThat(rightRow0.requestFocus()).isTrue();
        assertThat(pressKey(list, KeyEvent.KEYCODE_DPAD_DOWN, 1000L)).isTrue();
        assertThat(list.findFocus()).isSameAs(rowAt(list, 1).findViewById(RIGHT_BTN));
    }

    @Test
    public void removeTemporarilyDetachedViewAnchorsFocusOnVisibleSibling() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(10, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        final View row0 = rowAt(list, 0);
        assertThat(row0.requestFocus()).isTrue();

        // Programmatic scroll detaches row0 into mDetachedViews and cleans it up.
        final AbstractAdapterView<?, ?> host = list;
        host.scrollForInput(-150);
        host.mDetachedHost.finishDetachedViews();

        assertThat(list.findFocus()).isNotNull();
        assertThat(list.getPositionForView(list.findFocus())).isGreaterThanOrEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // 6. Gamepad / Joystick / TV Remote Keys
    // -------------------------------------------------------------------------

    @Test
    public void gamepadBumpersAndTvChannelKeysNavigateByPage() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(20, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        assertThat(pressKey(list, KeyEvent.KEYCODE_BUTTON_R1, 1000L)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        assertThat(pressKey(list, KeyEvent.KEYCODE_CHANNEL_DOWN, 1100L)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(6);

        assertThat(pressKey(list, KeyEvent.KEYCODE_BUTTON_L1, 1200L)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        assertThat(pressKey(list, KeyEvent.KEYCODE_CHANNEL_UP, 1300L)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(0);
    }

    @Test
    public void joystickHatDeduplicatesAgainstDpadWithin25MsInBothOrders() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(10, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        // Order A: DPAD_DOWN at t=1000, then HAT_Y=+1.0 at t=1015 (<= 25ms) -> deduped (stays at
        // 1).
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1000L,
                                        1000L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        0)))
                .isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(1);
        assertThat(sendJoystick(list, 1015L, MotionEvent.AXIS_HAT_Y, 1f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(1);
        // Reset HAT to neutral.
        sendJoystick(list, 1020L, MotionEvent.AXIS_HAT_Y, 0f);

        // Order B: HAT_Y=+1.0 at t=1100 -> moves to 2; DPAD_DOWN at t=1110 (<= 25ms) -> deduped!
        assertThat(sendJoystick(list, 1100L, MotionEvent.AXIS_HAT_Y, 1f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(2);
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1110L,
                                        1110L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        0)))
                .isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(2);

        // After > 25ms (t=1140), DPAD_DOWN is NOT deduped -> moves to 3!
        assertThat(
                        list.dispatchKeyEvent(
                                new KeyEvent(
                                        1140L,
                                        1140L,
                                        KeyEvent.ACTION_DOWN,
                                        KeyEvent.KEYCODE_DPAD_DOWN,
                                        0)))
                .isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);
    }

    @Test
    public void joystickLeftStickDeadzoneHysteresisDominantAxisRepeatAndLifecycleCancel() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(20, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        // Deadzone (< 0.55) ignored.
        assertThat(sendJoystickXY(list, 1000L, 0f, 0.40f)).isFalse();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(0);

        // Diagonal ambiguity (0.70 / 0.65 < 1.25) ignored.
        assertThat(sendJoystickXY(list, 1010L, 0.70f, 0.65f)).isFalse();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(0);

        // Clean downward tilt (>= 0.55 and dominant >= 1.25x): moves immediately to 1!
        assertThat(sendJoystickXY(list, 1020L, 0.10f, 0.80f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(1);

        // Hysteresis band (0.40 >= 0.32 release): stays engaged without premature drop.
        assertThat(sendJoystickXY(list, 1050L, 0.05f, 0.40f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(1);

        // Advance 350ms (< 360ms initial repeat): still at 1.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(1);

        // Advance 20ms (total 370ms >= 360ms): first repeat fires -> pos 2!
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(2);

        // Advance 125ms (>= 120ms steady): second repeat fires -> pos 3!
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(125));
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        // Release below 0.32 cancels repeats!
        sendJoystickXY(list, 2000L, 0f, 0.20f);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        // Re-engage, then lose window focus -> cancels repeats!
        assertThat(sendJoystickXY(list, 2100L, 0f, 0.85f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(4);
        list.onWindowFocusChanged(false);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(4);

        // Re-engage, then detach from window -> cancels repeats!
        list.onWindowFocusChanged(true);
        assertThat(sendJoystickXY(list, 2200L, 0f, 0.85f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(5);
        mRoot.removeView(list);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));
        assertThat(list.getSelectedItemPosition()).isEqualTo(5);
    }

    @Test
    public void joystickTriggersAndGasBrakeUseSchmittGateForPageJumps() {
        final RecordingListView list = new RecordingListView(mActivity);
        list.setAdapter(new MutableCardAdapter(20, ITEM_HEIGHT, true, false));
        mountAndLayout(list, WIDTH, HEIGHT);
        assertThat(rowAt(list, 0).requestFocus()).isTrue();

        // Below 0.65 engage threshold: ignored.
        assertThat(sendJoystick(list, 1000L, MotionEvent.AXIS_RTRIGGER, 0.50f)).isFalse();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(0);

        // At 0.70 >= 0.65: fires PAGE_DOWN once -> pos 3.
        assertThat(sendJoystick(list, 1010L, MotionEvent.AXIS_RTRIGGER, 0.70f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        // Hysteresis hold at 0.45 (> 0.30 release): does NOT re-fire!
        assertThat(sendJoystick(list, 1020L, MotionEvent.AXIS_RTRIGGER, 0.45f)).isFalse();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        // Release to 0.20 (<= 0.30), then press GAS alias >= 0.65 -> fires PAGE_DOWN to pos 6!
        sendJoystick(list, 1030L, MotionEvent.AXIS_RTRIGGER, 0.20f);
        assertThat(sendJoystick(list, 1040L, MotionEvent.AXIS_GAS, 0.80f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(6);

        // Release GAS and press BRAKE alias >= 0.65 -> fires PAGE_UP back to pos 3!
        sendJoystick(list, 1050L, MotionEvent.AXIS_GAS, 0f);
        assertThat(sendJoystick(list, 1060L, MotionEvent.AXIS_BRAKE, 0.75f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(3);

        // Release BRAKE and press LTRIGGER >= 0.65 -> fires PAGE_UP back to pos 0!
        sendJoystick(list, 1070L, MotionEvent.AXIS_BRAKE, 0f);
        assertThat(sendJoystick(list, 1080L, MotionEvent.AXIS_LTRIGGER, 0.90f)).isTrue();
        assertThat(list.getPositionForView(list.findFocus())).isEqualTo(0);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private ListView<MutableCardAdapter> horizontalShelf() {
        final View inflated =
                LayoutInflater.from(mActivity).inflate(R.layout.surface_list_view, mRoot, false);
        @SuppressWarnings("unchecked")
        final ListView<MutableCardAdapter> shelf =
                (ListView<MutableCardAdapter>) inflated.findViewById(R.id.surface_list_view);
        return shelf;
    }

    private void mountAndLayout(final View view, final int width, final int height) {
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        relayout(view, width, height);
    }

    private static void relayout(final View view, final int width, final int height) {
        view.forceLayout();
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static View rowAt(final AbstractAdapterView<?, ?> view, final int position) {
        final View row = view.sceneLayout().getViewForPosition(position);
        assertThat(row).isNotNull();
        return row;
    }

    private static boolean pressKey(final View view, final int keyCode, final long timeMs) {
        final boolean down =
                view.dispatchKeyEvent(
                        new KeyEvent(timeMs, timeMs, KeyEvent.ACTION_DOWN, keyCode, 0));
        view.dispatchKeyEvent(new KeyEvent(timeMs, timeMs + 15L, KeyEvent.ACTION_UP, keyCode, 0));
        return down;
    }

    private static boolean sendJoystick(
            final View view, final long timeMs, final int axis, final float value) {
        final MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
        pp.id = 0;
        pp.toolType = MotionEvent.TOOL_TYPE_UNKNOWN;
        final MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
        pc.setAxisValue(axis, value);
        final MotionEvent event =
                MotionEvent.obtain(
                        timeMs,
                        timeMs,
                        MotionEvent.ACTION_MOVE,
                        1,
                        new MotionEvent.PointerProperties[] {pp},
                        new MotionEvent.PointerCoords[] {pc},
                        0,
                        0,
                        1f,
                        1f,
                        7,
                        0,
                        InputDevice.SOURCE_JOYSTICK,
                        0);
        try {
            return view.dispatchGenericMotionEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static boolean sendJoystickXY(
            final View view, final long timeMs, final float x, final float y) {
        final MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
        pp.id = 0;
        pp.toolType = MotionEvent.TOOL_TYPE_UNKNOWN;
        final MotionEvent.PointerCoords pc = new MotionEvent.PointerCoords();
        pc.setAxisValue(MotionEvent.AXIS_X, x);
        pc.setAxisValue(MotionEvent.AXIS_Y, y);
        final MotionEvent event =
                MotionEvent.obtain(
                        timeMs,
                        timeMs,
                        MotionEvent.ACTION_MOVE,
                        1,
                        new MotionEvent.PointerProperties[] {pp},
                        new MotionEvent.PointerCoords[] {pc},
                        0,
                        0,
                        1f,
                        1f,
                        7,
                        0,
                        InputDevice.SOURCE_JOYSTICK,
                        0);
        try {
            return view.dispatchGenericMotionEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static void setWindowVisibility(final View view, final int visibility) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachment != null) {
            ReflectionHelpers.setField(attachment, "mWindowVisibility", visibility);
        }
        if (view instanceof AbstractAdapterView<?, ?>) {
            ((AbstractAdapterView<?, ?>) view).onWindowVisibilityChanged(visibility);
        }
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(180));
    }

    private static final class RecordingListView extends ListView<Adapter> {
        final List<Integer> mSounds = new ArrayList<>();
        final List<Integer> mHaptics = new ArrayList<>();
        int mScrollDispatches;
        boolean mForceTouchMode;

        RecordingListView(final Context context) {
            super(context);
            setSnapAlignment(SnapAlignment.START);
            addOnScrollListener(
                    new OnScrollListener() {
                        @Override
                        public void onScrolled(
                                final AbstractAdapterView<?, ?> view, final int delta) {
                            mScrollDispatches++;
                        }

                        @Override
                        public void onScrollStateChanged(
                                final AbstractAdapterView<?, ?> view, final ScrollState state) {}
                    });
        }

        @Override
        public boolean isInTouchMode() {
            return mForceTouchMode || super.isInTouchMode();
        }

        @Override
        public void playSoundEffect(final int soundConstant) {
            mSounds.add(soundConstant);
            super.playSoundEffect(soundConstant);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mHaptics.add(feedbackConstant);
            return true;
        }
    }

    private static final class RejectingHapticView extends View {
        boolean mAccept;
        int mCalls;

        RejectingHapticView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mCalls++;
            return mAccept;
        }
    }

    private static final class MutableCardAdapter extends IncrementalAdapter {
        private final List<Long> mIds = new ArrayList<>();
        private final int mHeight;
        private final boolean mFocusable;
        private final boolean mHorizontal;
        private long mNextId = 1000L;

        MutableCardAdapter(
                final int count,
                final int height,
                final boolean focusable,
                final boolean horizontal) {
            mHeight = height;
            mFocusable = focusable;
            mHorizontal = horizontal;
            for (int i = 0; i < count; i++) {
                mIds.add(mNextId++);
            }
        }

        void removeAt(final int index) {
            mIds.remove(index);
            notifyItemRangeRemoved(index, 1);
        }

        void prepend(final int count) {
            for (int i = 0; i < count; i++) {
                mIds.add(0, mNextId++);
            }
            notifyItemRangeInserted(0, count);
        }

        @Override
        public int getCount() {
            return mIds.size();
        }

        @Override
        public Long getItem(final int position) {
            return mIds.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final TextView view =
                    convertView != null
                            ? (TextView) convertView
                            : new TextView(parent.getContext());
            view.setText("Item " + mIds.get(position));
            view.setFocusable(mFocusable);
            view.setFocusableInTouchMode(mFocusable);
            view.setLayoutParams(
                    mHorizontal
                            ? new ViewGroup.LayoutParams(
                                    mHeight, ViewGroup.LayoutParams.MATCH_PARENT)
                            : new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, mHeight));
            return view;
        }
    }

    private static final class ClickableChildAdapter extends BaseAdapter {
        private final int mCount;
        private final List<Integer> mButtonClicks;

        ClickableChildAdapter(final int count, final List<Integer> buttonClicks) {
            mCount = count;
            mButtonClicks = buttonClicks;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout row =
                    convertView != null
                            ? (FrameLayout) convertView
                            : new FrameLayout(parent.getContext());
            Button button = row.findViewById(CARD_BUTTON_ID);
            if (button == null) {
                button = new Button(parent.getContext());
                button.setId(CARD_BUTTON_ID);
                button.setFocusable(true);
                button.setFocusableInTouchMode(true);
                row.addView(button, new FrameLayout.LayoutParams(WIDTH, ITEM_HEIGHT));
                row.setLayoutParams(new ViewGroup.LayoutParams(WIDTH, ITEM_HEIGHT));
            }
            button.setOnClickListener(v -> mButtonClicks.add(position));
            return row;
        }
    }

    private static final class NestedShelfAdapter extends IncrementalAdapter {
        final List<Long> mRows = new ArrayList<>();
        private final ShelfStateStore mStore;
        ListView<ButtonCardAdapter> mShelf0;

        NestedShelfAdapter(final ShelfStateStore store) {
            mStore = store;
            mRows.add(10L);
            mRows.add(20L);
            mRows.add(30L);
        }

        @Override
        public int getCount() {
            return mRows.size();
        }

        @Override
        public Long getItem(final int position) {
            return mRows.get(position);
        }

        @Override
        public long getItemId(final int position) {
            return mRows.get(position);
        }

        @Override
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final FrameLayout wrapper =
                    convertView != null
                            ? (FrameLayout) convertView
                            : new FrameLayout(parent.getContext());
            final ListView<ButtonCardAdapter> shelf;
            if (wrapper.getChildCount() == 0) {
                final View inflated =
                        LayoutInflater.from(parent.getContext())
                                .inflate(R.layout.surface_list_view, wrapper, false);
                @SuppressWarnings("unchecked")
                final ListView<ButtonCardAdapter> cast =
                        (ListView<ButtonCardAdapter>) inflated.findViewById(R.id.surface_list_view);
                shelf = cast;
                wrapper.addView(shelf, new FrameLayout.LayoutParams(WIDTH, ITEM_HEIGHT));
                wrapper.setLayoutParams(new ViewGroup.LayoutParams(WIDTH, ITEM_HEIGHT));
            } else {
                @SuppressWarnings("unchecked")
                final ListView<ButtonCardAdapter> cast =
                        (ListView<ButtonCardAdapter>) wrapper.getChildAt(0);
                shelf = cast;
            }
            final long key = mRows.get(position);
            mStore.bind(key, shelf, new ButtonCardAdapter(10));
            if (key == 10L) mShelf0 = shelf;
            return wrapper;
        }
    }

    private static final class ButtonCardAdapter extends BaseAdapter {
        private final int mCount;

        ButtonCardAdapter(final int count) {
            mCount = count;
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
            final FrameLayout card =
                    convertView != null
                            ? (FrameLayout) convertView
                            : new FrameLayout(parent.getContext());
            if (card.findViewById(CARD_BUTTON_ID) == null) {
                final Button button = new Button(parent.getContext());
                button.setId(CARD_BUTTON_ID);
                button.setFocusable(true);
                button.setFocusableInTouchMode(true);
                card.addView(button, new FrameLayout.LayoutParams(80, ITEM_HEIGHT));
                card.setLayoutParams(new ViewGroup.LayoutParams(80, ITEM_HEIGHT));
            }
            return card;
        }
    }

    private static final class ThreeColumnRowAdapter extends BaseAdapter {
        private final int mCount;

        ThreeColumnRowAdapter(final int count) {
            mCount = count;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            if (convertView != null) return convertView;
            final LinearLayout row = new LinearLayout(parent.getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new ViewGroup.LayoutParams(WIDTH, ITEM_HEIGHT));
            final int[] ids = {LEFT_BTN, CENTER_BTN, RIGHT_BTN};
            for (final int id : ids) {
                final Button button = new Button(parent.getContext());
                button.setId(id);
                button.setFocusable(true);
                button.setFocusableInTouchMode(true);
                row.addView(button, new LinearLayout.LayoutParams(100, ITEM_HEIGHT));
            }
            return row;
        }
    }
}
