// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.time.Duration;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class FractionalTouchTest {
    @Test
    public void horizontalFractionalMovesMatchRecyclerViewAtEverySample() {
        compareSamples(false);
    }

    @Test
    public void verticalFractionalMovesMatchRecyclerViewAtEverySample() {
        compareSamples(true);
    }

    private void compareSamples(final boolean vertical) {
        for (final float step : new float[] {.25f, .6f, 1.25f}) {
            final Target stock = new Target(true, vertical);
            final Target parchment = new Target(false, vertical);
            final float down = 25.25f;
            final float prime = down - stock.mSlop - 9f;
            for (final Target target : new Target[] {stock, parchment}) {
                target.touch(MotionEvent.ACTION_DOWN, down);
                target.touch(MotionEvent.ACTION_MOVE, prime);
                assertThat(target.offset()).isEqualTo(9);
            }
            // Include samples outside the viewport and a reversal at a fractional coordinate.
            for (int sample = 1; sample < 60; sample++) {
                final int index = sample <= 31 ? sample : 62 - sample;
                final float coordinate = prime - index * step;
                stock.touch(MotionEvent.ACTION_MOVE, coordinate);
                parchment.touch(MotionEvent.ACTION_MOVE, coordinate);
                assertThat(parchment.offset())
                        .as("step %s sample %s", step, sample)
                        .isEqualTo(stock.offset());
            }
            for (final Target target : new Target[] {stock, parchment}) {
                target.touch(MotionEvent.ACTION_CANCEL, prime - 3 * step);
                final int stopped = target.offset();
                target.touch(MotionEvent.ACTION_DOWN, 122.75f);
                target.touch(MotionEvent.ACTION_MOVE, 122.75f - target.mSlop + 1);
                assertThat(target.offset()).isEqualTo(stopped);
                target.touch(MotionEvent.ACTION_MOVE, 122.75f - target.mSlop - 2.5f);
                assertThat(target.offset()).isEqualTo(stopped + 3);
                target.touch(MotionEvent.ACTION_CANCEL, 122.75f - target.mSlop - 2.5f);
            }
        }
    }

    @Test
    public void pointerChangesKeepTheFocalMotionAndRebaseOnTheSurvivingFinger() {
        for (final boolean vertical : new boolean[] {false, true}) {
            for (final int lifted : new int[] {0, 1}) {
                final Target target = new Target(false, vertical);
                final float first = 140.25f - target.mSlop - 9;
                final float second = 220.75f;
                target.touch(MotionEvent.ACTION_DOWN, 140.25f);
                target.touch(MotionEvent.ACTION_MOVE, first);
                final int base = target.offset();
                target.multi(MotionEvent.ACTION_POINTER_DOWN, 1, first, second);
                assertThat(target.offset()).isEqualTo(base);
                // GestureDetector follows the two fingers' centroid. Only the second finger moves.
                target.multi(MotionEvent.ACTION_MOVE, 0, first, second - 8);
                assertThat(target.offset()).isEqualTo(base + 4);
                target.multi(MotionEvent.ACTION_POINTER_UP, lifted, first, second - 8);
                assertThat(target.offset()).isEqualTo(base + 4);
                final float survivor = lifted == 0 ? second - 8 : first;
                for (int i = 1; i <= 10; i++) {
                    final float coordinate = survivor - i * .6f;
                    target.pointers(MotionEvent.ACTION_MOVE, new int[] {1 - lifted}, coordinate);
                    assertThat(target.offset())
                            .isEqualTo(
                                    base + 4 + (int) (survivor + .5f) - (int) (coordinate + .5f));
                }
                target.pointers(MotionEvent.ACTION_CANCEL, new int[] {1 - lifted}, survivor - 6);
            }
        }
    }

    @Test
    public void fractionalMotionRetainsTheReleaseVelocityDirectionOnBothAxes() {
        for (final boolean vertical : new boolean[] {false, true}) {
            for (final boolean recycler : new boolean[] {true, false}) {
                for (final int direction : new int[] {1, -1}) {
                    final Target target = new Target(recycler, vertical);
                    target.mRoot.mAcceptFling = true;
                    target.touch(MotionEvent.ACTION_DOWN, 182.25f);
                    target.touch(MotionEvent.ACTION_MOVE, 57.25f);
                    for (int i = 1; i <= 45; i++) {
                        target.touch(MotionEvent.ACTION_MOVE, 57.25f - direction * i * 2.6f);
                    }
                    target.touch(MotionEvent.ACTION_UP, 57.25f - direction * 46 * 2.6f);
                    assertThat(direction * target.mRoot.mVelocity)
                            .as(
                                    "vertical=%s recycler=%s direction=%s",
                                    vertical, recycler, direction)
                            .isPositive();
                }
            }
        }
    }

    private static final class FlingParent extends FrameLayout {
        private final boolean mVertical;
        private boolean mAcceptFling;
        private float mVelocity;

        FlingParent(final Context context, final boolean vertical) {
            super(context);
            mVertical = vertical;
        }

        @Override
        public boolean onStartNestedScroll(final View child, final View target, final int axes) {
            return mAcceptFling;
        }

        @Override
        public boolean onNestedPreFling(final View target, final float x, final float y) {
            mVelocity = mVertical ? y : x;
            return mAcceptFling;
        }
    }

    private static final class Target {
        private final ViewGroup mView;
        private final boolean mVertical;
        private final int mSlop;
        private final FlingParent mRoot;
        private final int mStartOffset;
        private long mDown;
        private long mEventTime;

        Target(final boolean recycler, final boolean vertical) {
            mVertical = vertical;
            final Activity activity =
                    Robolectric.buildActivity(Activity.class).setup().visible().get();
            final Cards cards = new Cards(false);
            if (recycler) {
                final RecyclerView list = new RecyclerView(activity);
                list.setLayoutManager(
                        new LinearLayoutManager(
                                activity,
                                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                                false));
                list.setAdapter(new Cards.RecyclerAdapter(cards));
                mView = list;
            } else {
                final ListView<Cards.PlatformAdapter> list =
                        vertical
                                ? new ListView<>(activity)
                                : (BenchmarkActivity.BenchList)
                                        activity.getLayoutInflater()
                                                .inflate(R.layout.bench_list, null);
                list.setAdapter(new Cards.PlatformAdapter(cards));
                mView = list;
            }
            mRoot = new FlingParent(activity, vertical);
            activity.setContentView(mRoot);
            mRoot.addView(mView, 240, 240);
            final int exact = View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY);
            mRoot.measure(exact, exact);
            mRoot.layout(0, 0, 240, 240);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
            mStartOffset = rawOffset();
            mSlop = ViewConfiguration.get(activity).getScaledTouchSlop();
            mEventTime = SystemClock.uptimeMillis();
        }

        int offset() {
            return rawOffset() - mStartOffset;
        }

        private int rawOffset() {
            final Cards.Card first = (Cards.Card) mView.getChildAt(0);
            return mVertical
                    ? first.mPosition * Cards.BREADTH - first.getTop()
                    : first.mPosition * Cards.UNIT - first.getLeft();
        }

        void touch(final int action, final float coordinate) {
            pointers(action, new int[] {0}, coordinate);
        }

        void multi(final int action, final int index, final float first, final float second) {
            pointers(
                    action | (index << MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                    new int[] {0, 1},
                    first,
                    second);
        }

        void pointers(final int action, final int[] ids, final float... axis) {
            mEventTime += 4;
            if (action == MotionEvent.ACTION_DOWN) mDown = mEventTime;
            final MotionEvent.PointerProperties[] props =
                    new MotionEvent.PointerProperties[ids.length];
            final MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[ids.length];
            for (int i = 0; i < ids.length; i++) {
                props[i] = new MotionEvent.PointerProperties();
                props[i].id = ids[i];
                props[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
                coords[i] = new MotionEvent.PointerCoords();
                coords[i].x = mVertical ? 30 : axis[i];
                coords[i].y = mVertical ? axis[i] : 30;
            }
            final MotionEvent event =
                    MotionEvent.obtain(
                            mDown,
                            mEventTime,
                            action,
                            ids.length,
                            props,
                            coords,
                            0,
                            0,
                            1,
                            1,
                            0,
                            0,
                            InputDevice.SOURCE_TOUCHSCREEN,
                            0);
            try {
                assertThat(mView.dispatchTouchEvent(event)).isTrue();
            } finally {
                event.recycle();
            }
        }
    }
}
