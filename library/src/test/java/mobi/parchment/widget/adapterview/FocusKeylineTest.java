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
