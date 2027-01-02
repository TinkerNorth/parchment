// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import java.time.Duration;
import mobi.parchment.widget.adapterview.ParchmentViewTestFixtures.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class FocusRailTest {
    private static final int SIZE = 240;
    private static final int ROW = 60;
    private static final int DISTANCE = 2 * ROW + ROW / 2;
    private ActivityController<Activity> mController;
    private ListView<FixedRowsAdapter> mList;
    private View mRail;

    @Before
    public void mount() {
        mController = Robolectric.buildActivity(Activity.class);
        final Activity activity = mController.setup().visible().windowFocusChanged(true).get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        mList = new ListView<>(activity, Orientation.vertical, SnapPosition.start);
        mList.setAdapter(new FixedRowsAdapter(20, SIZE, ROW, true));
        ParchmentViewTestFixtures.mountAndLayout(root, mList, SIZE, SIZE);
        mRail = new View(activity);
        mRail.setFocusableInTouchMode(true);
        root.addView(mRail, 0, new FrameLayout.LayoutParams(ROW, ROW));
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(mRail.requestFocus()).isTrue();
        assertThat(mList.getChildAt(1).requestFocus()).isTrue();
    }

    @After
    public void close() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void movingTheFocusedCardAboveTheWindowKeepsFocusInTheList() {
        assertThat(mList.scrollByPixels(DISTANCE)).isEqualTo(DISTANCE);
        verifyFocus(2, 6);
    }

    @Test
    public void movingTheFocusedCardBelowTheWindowKeepsFocusInTheList() {
        mList.scrollToPositionWithOffset(6, 0);
        ParchmentViewTestFixtures.layoutExactly(mList, SIZE, SIZE);
        assertThat(mList.getChildAt(3).requestFocus()).isTrue();
        assertThat(mList.getPositionForView(mList.findFocus())).isEqualTo(9);
        assertThat(mList.scrollByPixels(-DISTANCE)).isEqualTo(-DISTANCE);
        verifyFocus(3, 7);
    }

    @Test
    public void scrollingAnUnfocusedListLeavesTheRailAlone() {
        assertThat(mRail.requestFocus()).isTrue();
        assertThat(mList.scrollByPixels(DISTANCE)).isEqualTo(DISTANCE);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
        assertThat(mRail.isFocused()).isTrue();
    }

    private void verifyFocus(final int first, final int last) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
        assertThat(mList.getFirstVisiblePosition()).isEqualTo(first);
        assertThat(mRail.isFocused()).isFalse();
        assertThat(mList.getPositionForView(mList.findFocus())).isBetween(first, last);
    }
}
