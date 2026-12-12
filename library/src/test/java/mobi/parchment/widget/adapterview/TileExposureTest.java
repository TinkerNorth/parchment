// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.SnapSettleTest.SettleListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class TileExposureTest {
    private SettleListView mList;
    private final Rows mRows = new Rows();
    private final Events mEvents = new Events();

    @Before
    public void mount() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList =
                (SettleListView)
                        activity.getLayoutInflater()
                                .inflate(R.layout.settle_list_start, root, false);
        mList.setAdapter(mRows);
        root.addView(mList, new FrameLayout.LayoutParams(120, 120));
        shadowOf(Looper.getMainLooper()).idle();
        // Robolectric's headless window reports GONE after its real view hierarchy is attached.
        final Object attachment =
                org.robolectric.util.ReflectionHelpers.getField(mList, "mAttachInfo");
        org.robolectric.util.ReflectionHelpers.setField(
                attachment, "mWindowVisibility", View.VISIBLE);
    }

    private void wheel(final int distance) {
        final float factor =
                ViewConfiguration.get(mList.getContext()).getScaledVerticalScrollFactor();
        GenericScrollInputTest.send(
                mList,
                InputDevice.SOURCE_MOUSE,
                MotionEvent.AXIS_VSCROLL,
                -distance / factor,
                1,
                0);
    }

    @Test
    public void theVisibleAreaAtTheInclusiveThresholdEntersAndTheFirstPixelBelowItExits() {
        mList.observeTileExposure(.5, 0, mEvents);
        frame();
        assertThat(mEvents.mEntered).hasSize(1);
        assertThat(mEvents.mEntered.get(0).getStableId()).isEqualTo(Long.MIN_VALUE);
        assertThat(mEvents.mEntered.get(0).getVisibleFraction()).isEqualTo(1);
        wheel(30);
        frame();
        assertThat(mEvents.mEntered).hasSize(2);
        final TileExposure second = mEvents.mEntered.get(1);
        assertThat(second.getStableId()).isEqualTo(Long.MIN_VALUE + 1);
        assertThat(second.getPosition()).isEqualTo(1);
        assertThat(second.getVisibleFraction()).isEqualTo(.5);
        final Rect visible = second.getVisibleBounds();
        assertThat(visible.top).isEqualTo(70);
        assertThat(visible.bottom).isEqualTo(120);
        visible.setEmpty();
        assertThat(second.getVisibleBounds().height()).isEqualTo(50);
        wheel(-1);
        frame();
        assertThat(mEvents.mExited).hasSize(1);
        assertThat(mEvents.mExited.get(0).getVisibleFraction()).isEqualTo(.49);
    }

    @Test
    public void aBriefExposureRestartsItsDwellClockAndCloseCancelsThePendingDeadline() {
        final TileExposureSubscription subscription = mList.observeTileExposure(.5, 200, mEvents);
        frame();
        wheel(80);
        frame();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40));
        wheel(170);
        frame();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertThat(mEvents.positions()).doesNotContain(1);
        wheel(-170);
        frame();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(199));
        assertThat(mEvents.positions()).doesNotContain(1);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1));
        assertThat(mEvents.positions()).contains(1);
        wheel(200);
        frame();
        subscription.close();
        subscription.close();
        final int calls = mEvents.mEntered.size();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        assertThat(mEvents.mEntered).hasSize(calls);
    }

    @Test
    public void ancestorClippingAndVisibilityChangeExposureWithoutMovingTheCollection() {
        final ViewGroup parent = (ViewGroup) mList.getParent();
        mList.observeTileExposure(.5, 0, mEvents);
        frame();
        parent.setClipBounds(new Rect(0, 0, 120, 39));
        frame();
        assertThat(mEvents.mExited).hasSize(1);
        assertThat(mEvents.mExited.get(0).getVisibleBounds().height()).isEqualTo(39);
        assertThat(mEvents.mExited.get(0).getVisibleFraction()).isEqualTo(.39);
        parent.setClipBounds(null);
        frame();
        assertThat(mEvents.mEntered).hasSize(2);
        parent.setVisibility(View.INVISIBLE);
        frame();
        assertThat(mEvents.mExited).hasSize(2);
        assertThat(mEvents.mExited.get(1).getVisibleFraction()).isZero();
    }

    @Test
    public void replacingTheAdapterEndsTheOldStableIdentityAndStartsANewVisit() {
        mList.observeTileExposure(.5, 0, mEvents);
        frame();
        mList.setAdapter(new Rows());
        frame();
        assertThat(mEvents.mEntered).hasSize(2);
        assertThat(mEvents.mExited).hasSize(1);
        assertThat(mEvents.mExited.get(0).getVisibleBounds().isEmpty()).isTrue();
        assertThat(mEvents.mEntered.get(1).getStableId()).isEqualTo(Long.MIN_VALUE);
    }

    @Test
    public void twoVisibleCopiesShareOneVisitThroughRebindingAndExitOnceOnDetach() {
        mRows.mRepeatFirst = true;
        mRows.notifyDataSetChanged();
        mList.setLayoutParams(new FrameLayout.LayoutParams(120, 200));
        mList.observeTileExposure(.5, 0, mEvents);
        frame();
        assertThat(mEvents.mEntered)
                .extracting(TileExposure::getStableId)
                .containsExactly(Long.MIN_VALUE);
        mRows.notifyDataSetChanged();
        frame();
        wheel(105);
        frame();
        assertThat(mEvents.mExited).isEmpty();
        assertThat(mEvents.mEntered)
                .extracting(TileExposure::getStableId)
                .containsExactly(Long.MIN_VALUE, Long.MIN_VALUE + 2);
        final ViewGroup parent = (ViewGroup) mList.getParent();
        parent.removeView(mList);
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mEvents.mExited)
                .extracting(TileExposure::getStableId)
                .containsExactlyInAnyOrder(Long.MIN_VALUE, Long.MIN_VALUE + 2);
        assertThat(mEvents.mExited).extracting(TileExposure::getVisibleFraction).containsOnly(0.0);
    }

    @Test
    public void aStableMoveBetweenVisiblePositionsKeepsTheVisitAndAPositionalRefreshRestartsIt() {
        mList.setLayoutParams(new FrameLayout.LayoutParams(120, 300));
        final TileExposureSubscription stable = mList.observeTileExposure(.5, 0, mEvents);
        frame();
        assertThat(mEvents.mEntered).hasSize(3);
        mRows.mFlipped = true;
        mRows.notifyDataSetChanged();
        frame();
        assertThat(mEvents.positions()).containsOnly(0, 1, 2);
        assertThat(mEvents.mEntered).hasSize(3);
        assertThat(mEvents.mExited).isEmpty();
        stable.close();
        final Rows positional = new Rows();
        positional.mStable = false;
        mList.setAdapter(positional);
        final Events positions = new Events();
        mList.observeTileExposure(.5, 0, positions);
        frame();
        final int count = positions.mEntered.size();
        assertThat(count).isPositive();
        assertThat(positions.mEntered.get(0).getStableId()).isNull();
        positional.notifyDataSetChanged();
        frame();
        assertThat(positions.mExited).hasSize(count);
        assertThat(positions.mEntered).hasSize(count * 2);
    }

    @Test
    public void closingInsideTheFirstEntryDiscardsEveryRemainingQueuedTransition() {
        final Closing reader = new Closing();
        reader.mWatch = mList.observeTileExposure(0, 0, reader);
        frame();
        assertThat(reader.mEntries).isEqualTo(1);
        wheel(120);
        frame();
        assertThat(reader.mEntries).isEqualTo(1);
    }

    @Test
    public void closingFromAnEarlierDetachListenerDiscardsTheExitAndStopsObservation() {
        final ViewGroup parent = (ViewGroup) mList.getParent();
        final CloseOnWindowChange observer = new CloseOnWindowChange(mList);
        frame();
        assertThat(observer.mEvents.positions()).containsExactly(0);

        parent.removeView(mList);
        parent.addView(mList);
        frame();
        wheel(110);
        frame();
        assertThat(observer.mEvents.positions()).containsExactly(0);
        assertThat(observer.mEvents.mExited).isEmpty();
    }

    @Test
    public void closingFromAnEarlierAttachListenerLeavesOtherObserversActive() {
        final ViewGroup parent = (ViewGroup) mList.getParent();
        parent.removeView(mList);
        final CloseOnWindowChange observer = new CloseOnWindowChange(mList);
        final Events active = new Events();
        mList.observeTileExposure(.5, 0, active);
        parent.addView(mList);
        frame();
        assertThat(observer.mEvents.mEntered).isEmpty();
        assertThat(active.positions()).containsExactly(0);

        parent.removeView(mList);
        parent.addView(mList);
        frame();
        assertThat(observer.mEvents.mEntered).isEmpty();
        assertThat(active.mExited).hasSize(1);
        assertThat(active.positions()).containsExactly(0, 0);
    }

    private static final class CloseOnWindowChange implements View.OnAttachStateChangeListener {
        private final Events mEvents = new Events();
        private final TileExposureSubscription mSubscription;

        CloseOnWindowChange(final SettleListView list) {
            list.addOnAttachStateChangeListener(this);
            mSubscription = list.observeTileExposure(.5, 0, mEvents);
        }

        @Override
        public void onViewAttachedToWindow(final View view) {
            close(view);
        }

        @Override
        public void onViewDetachedFromWindow(final View view) {
            close(view);
        }

        private void close(final View view) {
            view.removeOnAttachStateChangeListener(this);
            mSubscription.close();
        }
    }

    private static final class Closing implements OnTileExposureListener {
        private TileExposureSubscription mWatch;
        private int mEntries;

        @Override
        public void onTileEntered(final TileExposure tile) {
            mEntries++;
            mWatch.close();
        }

        @Override
        public void onTileExited(final TileExposure tile) {
            throw new AssertionError("Closed observation");
        }
    }

    private void frame() {
        shadowOf(Looper.getMainLooper()).idle();
        mList.getViewTreeObserver().dispatchOnPreDraw();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class Events implements OnTileExposureListener {
        private final List<TileExposure> mEntered = new ArrayList<>();
        private final List<TileExposure> mExited = new ArrayList<>();

        @Override
        public void onTileEntered(final TileExposure tile) {
            mEntered.add(tile);
        }

        @Override
        public void onTileExited(final TileExposure tile) {
            mExited.add(tile);
        }

        List<Integer> positions() {
            final List<Integer> positions = new ArrayList<>();
            for (final TileExposure tile : mEntered) positions.add(tile.getPosition());
            return positions;
        }
    }

    private static final class Rows extends BaseAdapter {
        private boolean mFlipped;
        private boolean mRepeatFirst;
        private boolean mStable = true;

        @Override
        public boolean hasStableIds() {
            return mStable;
        }

        @Override
        public int getCount() {
            return 40;
        }

        @Override
        public Integer getItem(final int position) {
            return position;
        }

        @Override
        public long getItemId(final int position) {
            if (mRepeatFirst && position == 1) return Long.MIN_VALUE;
            return Long.MIN_VALUE
                    + (mFlipped && position > 0 && position < 3 ? 3 - position : position);
        }

        @Override
        public View getView(final int p, final View convert, final ViewGroup parent) {
            if (convert != null) return convert;
            final View result = new View(parent.getContext());
            result.setLayoutParams(new ViewGroup.LayoutParams(100, 100));
            return result;
        }
    }
}
