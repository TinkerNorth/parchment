// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "mdpi")
public final class FocusKeylineTest {
    private static final int NOTE = 123;
    private final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    private final FrameLayout mRoot = new FrameLayout(mActivity);
    private final ListView<BaseAdapter> mShelf = new ListView<>(mActivity);

    @Before
    public void open() {
        mActivity.setContentView(mRoot);
        mShelf.setPadding(0, 12, 0, 28);
        mShelf.setAdapter(new Rows());
        mRoot.addView(mShelf, 300, 300);
        idle();
        mShelf.scrollToPositionWithOffset(6, 0);
        idle();
    }

    @Test
    @Config(sdk = {24, 35})
    public void alignsTheFocusedButtonInsideTheCardAtThePaddedLineWithoutSelecting() {
        final Button note = note(6);
        final int initial = position(note);
        assertThat(note.requestFocusFromTouch()).isTrue();
        idle();
        assertThat(position(note)).isEqualTo(initial);
        mShelf.setFocusAlignment(new SnapAlignment(.5, .5, 3));
        idle();
        assertThat(position(note)).isEqualTo(12 + 130 - 10 + 3);
        assertThat(mShelf.findFocus()).isSameAs(note);
        assertThat(mShelf.getSelectedItemPosition()).isEqualTo(-1);
    }

    @Test
    public void laterFocusWinsAndClearingThePolicyDropsQueuedMotion() {
        mShelf.setFocusAlignment(new SnapAlignment(.25, .5));
        final Button first = note(6), second = note(7);
        assertThat(first.requestFocusFromTouch()).isTrue();
        assertThat(second.requestFocus()).isTrue();
        idle();
        assertThat(position(second)).isEqualTo(12 + 65 - 10);
        final int before = position(first);
        assertThat(first.requestFocus()).isTrue();
        mShelf.setFocusAlignment(null);
        idle();
        assertThat(position(first)).isEqualTo(before);
    }

    @Test
    public void aSiblingThatTakesKeyboardFocusBeforeTheNextFrameKeepsIt() {
        final Button outside = new Button(mActivity);
        outside.setFocusableInTouchMode(true);
        mRoot.addView(outside, 100, 40);
        idle();
        final Button note = note(6);
        final int before = position(note);
        mShelf.setFocusAlignment(new SnapAlignment(.75, .5));
        assertThat(note.requestFocusFromTouch()).isTrue();
        assertThat(outside.requestFocus()).isTrue();
        idle();
        assertThat(mRoot.findFocus()).isSameAs(outside);
        assertThat(position(note)).isEqualTo(before);
    }

    @Test
    public void resizedViewportRecomputesTheFocusedControlAndFiniteMovementClampsAtTheEdge() {
        mShelf.setFocusAlignment(new SnapAlignment(.5, .5));
        final Button focus = note(6);
        assertThat(focus.requestFocusFromTouch()).isTrue();
        idle();
        mShelf.setLayoutParams(new FrameLayout.LayoutParams(300, 220));
        idle();
        assertThat(position(focus)).isEqualTo(12 + 90 - 10);
        mShelf.setSnapAlignment(new SnapAlignment(0, 0));
        mShelf.scrollToPositionWithOffset(0, 0);
        idle();
        final Button edge = note(0);
        assertThat(edge.requestFocusFromTouch()).isTrue();
        idle();
        assertThat(position(edge)).isEqualTo(12 + 61);
        assertThat(mShelf.getFirstVisiblePosition()).isZero();
    }

    @Test
    public void explicitPinnedHeadingOverloadWorksOnPlainViewGroupWithoutAbstractAdapterView() {
        final FrameLayout plainHost = new FrameLayout(mActivity);
        plainHost.setPadding(0, 10, 0, 10);
        final View pinnedHeader = new View(mActivity);
        final View focusedItem = new View(mActivity);
        plainHost.addView(pinnedHeader, new FrameLayout.LayoutParams(200, 40));
        plainHost.addView(focusedItem, new FrameLayout.LayoutParams(200, 50));
        plainHost.measure(
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        plainHost.layout(0, 0, 200, 300);
        pinnedHeader.layout(0, 10, 200, 50);
        focusedItem.layout(0, 120, 200, 170);

        final ExplicitKeylineController startKeyline =
                new ExplicitKeylineController(SnapAlignment.START);
        // Normal (not reversed): leading becomes pinnedHeader.getBottom() = 50 -> 120 - 50 = 70.
        assertThat(
                        startKeyline.measureDistance(
                                plainHost, focusedItem, true, false, pinnedHeader, false))
                .isEqualTo(70);

        // Reversed: pinned header sits at trailing edge [250..290]; trailing becomes 250.
        pinnedHeader.layout(0, 250, 200, 290);
        // fromEnd=true, START offset=0 -> desired = 250 - 50 = 200 -> actual 120 - 200 = -80.
        assertThat(
                        startKeyline.measureDistance(
                                plainHost, focusedItem, true, true, pinnedHeader, true))
                .isEqualTo(-80);
    }

    private static final class ExplicitKeylineController extends FocusKeylineController {
        ExplicitKeylineController(final SnapAlignment alignment) {
            super(alignment);
        }

        int measureDistance(
                final ViewGroup host,
                final View focused,
                final boolean vertical,
                final boolean fromEnd,
                final View pinnedHeading,
                final boolean reversed) {
            return distance(host, focused, vertical, fromEnd, pinnedHeading, reversed);
        }

        @Override
        protected int distance(final ViewGroup host, final View focus) {
            return 0;
        }

        @Override
        protected void scroll(final ViewGroup host, final int distance) {}
    }

    private Button note(final int position) {
        final AbstractAdapterView<?, ?> host = mShelf;
        return host.sceneLayout().getViewForPosition(position).findViewById(NOTE);
    }

    private int position(final View focus) {
        final android.graphics.Rect bounds = new android.graphics.Rect();
        focus.getDrawingRect(bounds);
        mShelf.offsetDescendantRectToMyCoords(focus, bounds);
        return bounds.top;
    }

    private void idle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(180));
    }

    private static final class Rows extends BaseAdapter {
        @Override
        public int getCount() {
            return 60;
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
        public View getView(final int position, final View recycled, final ViewGroup host) {
            if (recycled != null) return recycled;
            final FrameLayout row = new FrameLayout(host.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(300, 100));
            final Button note = new Button(host.getContext());
            note.setFocusableInTouchMode(true);
            note.setId(NOTE);
            final FrameLayout.LayoutParams params =
                    new FrameLayout.LayoutParams(100, 20, Gravity.TOP | Gravity.LEFT);
            params.topMargin = 61;
            row.addView(note, params);
            return row;
        }
    }
}
