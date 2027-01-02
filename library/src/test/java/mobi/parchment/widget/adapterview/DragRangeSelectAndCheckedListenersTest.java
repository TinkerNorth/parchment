// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.dispatchTouch;
import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.obtainTwoPointerEvent;
import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.relayout;
import static org.assertj.core.api.Assertions.assertThat;

import android.content.Context;
import android.os.Parcel;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.MutableRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentType;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class DragRangeSelectAndCheckedListenersTest {

    private final LibraryInteractionTestSupport mHost = new LibraryInteractionTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void hapticsSuppressIdleProgrammaticJumpFirstFrameFastStepAndDisabledHostFlag() {
        final HapticRecordingListView list = new HapticRecordingListView(mHost.mActivity);
        final MutableRowsAdapter adapter = new MutableRowsAdapter(30, 100);
        list.setAdapter(adapter);
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        list.setHapticDetentConfig(
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(0L)
                        .setMaxVelocityPxPerSec(2000f)
                        .build());

        // Programmatic scrollToPosition at idle (displacement == 0) must NOT buzz!
        list.scrollToPosition(10);
        relayout(list, 200, 300);
        assertThat(list.mHaptics).isEmpty();

        // Background prepend must NOT buzz!
        adapter.prepend(5);
        adapter.notifyItemRangeInserted(0, 5);
        relayout(list, 200, 300);
        assertThat(list.mHaptics).isEmpty();

        // First-frame fast step (120px in 16.67ms = ~7200 px/s > 2000 px/s) is velocity-suppressed!
        list.scrollByPixels(120);
        assertThat(list.mHaptics).isEmpty();

        // Slow step (20px in 16.67ms = ~1200 px/s <= 2000 px/s) crossing boundary DOES trigger!
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        list.scrollByPixels(20);
        assertThat(list.mHaptics).isNotEmpty();

        // Host View with setHapticFeedbackEnabled(false) suppresses HapticDetentController!
        final HapticDetentController ctrl =
                new HapticDetentController(
                        new HapticDetentConfig.Builder().setMinIntervalMs(100L).build());
        list.mHaptics.clear();
        list.setHapticFeedbackEnabled(false);
        assertThat(ctrl.trigger(list, HapticDetentType.CONFIRM, 0f)).isFalse();
        assertThat(list.mHaptics).isEmpty();
        // Cooldown was NOT consumed while disabled, so re-enabling fires immediately!
        list.setHapticFeedbackEnabled(true);
        assertThat(ctrl.trigger(list, HapticDetentType.CONFIRM, 0f)).isTrue();
        assertThat(list.mHaptics).hasSize(1);
    }

    @Test
    public void dragRangeSelectControllerHandlesCancelRollbackDeletedIdsAndMultiPointer() {
        final ListView<MutableRowsAdapter> list = new ListView<>(mHost.mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        final MutableRowsAdapter adapter = new MutableRowsAdapter(10, 100);
        adapter.mDisabledPositions.add(8);
        list.setAdapter(adapter);
        list.setMultiSelectEnabled(true);
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(200, 500));
        relayout(list, 200, 500);

        list.setItemChecked(0, true); // id = 1000

        final DragRangeSelectController lasso = DragRangeSelectController.attach(list, null);

        // Disabled anchor is rejected.
        lasso.startSelection(8);
        assertThat(lasso.isActive()).isFalse();

        // Cancel rolls back to pre-lasso snapshot!
        lasso.startSelection(2);
        lasso.updateSelection(4);
        assertThat(list.isItemChecked(2)).isTrue();
        assertThat(list.isItemChecked(3)).isTrue();
        assertThat(list.isItemChecked(4)).isTrue();
        lasso.cancelSelection();
        assertThat(lasso.isActive()).isFalse();
        assertThat(list.getCheckedItemIds()).containsExactly(1000L);

        // Mid-lasso deletion of pre-checked item 0 (id=1000) NEVER resurrects ghost ID 1000,
        // and anchor (id=1002) tracks its shifted index (2 -> 1)!
        lasso.startSelection(2); // anchor id=1002
        adapter.mIds.remove(0); // deletes id=1000!
        adapter.notifyItemRangeRemoved(0, 1);
        relayout(list, 200, 500);

        lasso.updateSelection(2); // range is [shifted anchor 1 (id=1002) .. 2 (id=1003)]
        assertThat(lasso.getAnchorPosition()).isEqualTo(1);
        assertThat(list.getCheckedItemIds()).containsExactly(1002L, 1003L);

        // Cancelling also filters out deleted id=1000!
        lasso.cancelSelection();
        assertThat(list.getCheckedItemIds()).isEmpty();

        // Multi-pointer: secondary ACTION_POINTER_DOWN is ignored without aborting active lasso!
        final long t = SystemClock.uptimeMillis();
        dispatchTouch(list, t, MotionEvent.ACTION_DOWN, 100f, 50f);
        assertThat(lasso.onItemLongClick(0)).isTrue();
        assertThat(lasso.isActive()).isTrue();
        final MotionEvent secondDown =
                obtainTwoPointerEvent(
                        t,
                        t + 16,
                        MotionEvent.ACTION_POINTER_DOWN
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        100f,
                        50f,
                        150f,
                        250f);
        list.dispatchTouchEvent(secondDown);
        secondDown.recycle();
        assertThat(lasso.isActive()).isTrue();

        // Move primary pointer (id=0) to row 2 (y=250) while secondary pointer stays down.
        final MotionEvent moveBoth =
                obtainTwoPointerEvent(t, t + 32, MotionEvent.ACTION_MOVE, 100f, 250f, 150f, 50f);
        list.dispatchTouchEvent(moveBoth);
        moveBoth.recycle();
        assertThat(lasso.isActive()).isTrue();
        assertThat(lasso.getCurrentPosition()).isEqualTo(2);

        // Lift secondary pointer (id=1) -> lasso stays active!
        final MotionEvent secondUp =
                obtainTwoPointerEvent(
                        t,
                        t + 48,
                        MotionEvent.ACTION_POINTER_UP
                                | (1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                        100f,
                        250f,
                        150f,
                        50f);
        list.dispatchTouchEvent(secondUp);
        secondUp.recycle();
        assertThat(lasso.isActive()).isTrue();

        // ACTION_CANCEL aborts & restores empty pre-lasso snapshot!
        dispatchTouch(list, t + 64, MotionEvent.ACTION_CANCEL, 100f, 250f);
        assertThat(lasso.isActive()).isFalse();
        assertThat(list.getCheckedItemIds()).isEmpty();

        // Re-attaching a new controller closes the old one cleanly.
        final DragRangeSelectController replacement = DragRangeSelectController.attach(list, null);
        lasso.startSelection(0);
        assertThat(lasso.isActive()).isFalse();
        replacement.close();
    }

    @Test
    public void checkedIdsReadFromCapsOversizedFlatArrayAndMultiCheckedListenersCoexist() {
        // Oversized flat array in parcel returns EXTERNAL and leaves trailing sentinel intact.
        final Parcel parcel = Parcel.obtain();
        try {
            parcel.writeLongArray(new long[1_000_001]);
            parcel.writeInt(4242);
            parcel.setDataPosition(0);
            final CheckedIds restored = CheckedIds.readFrom(parcel);
            assertThat(restored).isSameAs(CheckedIds.EXTERNAL);
            assertThat(restored.ids()).isNull();
            assertThat(parcel.readInt()).isEqualTo(4242);
        } finally {
            parcel.recycle();
        }

        // Additive checked-items listeners coexist with primary listener without clobbering.
        final ListView<FixedRowsAdapter> list = new ListView<>(mHost.mActivity);
        list.setAdapter(new FixedRowsAdapter(10, 100, true));
        list.setMultiSelectEnabled(true);
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);

        final AtomicInteger primaryCount = new AtomicInteger();
        final AtomicInteger additiveA = new AtomicInteger();
        final AtomicInteger additiveB = new AtomicInteger();
        final AbstractAdapterView.OnCheckedItemsChangedListener listenerA =
                host -> additiveA.incrementAndGet();
        final AbstractAdapterView.OnCheckedItemsChangedListener listenerB =
                host -> additiveB.incrementAndGet();

        list.setOnCheckedItemsChangedListener(host -> primaryCount.incrementAndGet());
        list.addOnCheckedItemsChangedListener(listenerA);
        list.addOnCheckedItemsChangedListener(listenerA); // deduplicated
        list.addOnCheckedItemsChangedListener(listenerB);

        list.setItemChecked(0, true);
        assertThat(primaryCount.get()).isEqualTo(1);
        assertThat(additiveA.get()).isEqualTo(1);
        assertThat(additiveB.get()).isEqualTo(1);

        // Clearing primary preserves additive listeners.
        list.setOnCheckedItemsChangedListener(null);
        list.setItemChecked(1, true);
        assertThat(primaryCount.get()).isEqualTo(1);
        assertThat(additiveA.get()).isEqualTo(2);
        assertThat(additiveB.get()).isEqualTo(2);

        list.removeOnCheckedItemsChangedListener(listenerA);
        list.setItemChecked(2, true);
        assertThat(additiveA.get()).isEqualTo(2);
        assertThat(additiveB.get()).isEqualTo(3);
    }

    private static final class HapticRecordingListView extends ListView<MutableRowsAdapter> {
        final List<Integer> mHaptics = new ArrayList<>();

        HapticRecordingListView(final Context context) {
            super(context);
        }

        @Override
        public boolean performHapticFeedback(final int feedbackConstant) {
            mHaptics.add(feedbackConstant);
            return true;
        }
    }
}
