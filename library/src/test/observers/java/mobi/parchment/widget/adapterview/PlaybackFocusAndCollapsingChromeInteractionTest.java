// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.makeWindowVisible;
import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.relayout;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.content.pm.ApplicationInfo;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.FixedRowsAdapter;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class PlaybackFocusAndCollapsingChromeInteractionTest {

    private final LibraryInteractionTestSupport mHost = new LibraryInteractionTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @Test
    public void activePlaybackFocusHandlesReverseLayoutRtlCircularWrapAndIdlePreDrawShortCircuit() {
        // 1. Reverse vertical layout: advancing toward higher adapter indices moves physically DOWN
        // (displacement > 0), so nextCandidate must point to active + 1!
        final ListView<FixedRowsAdapter> reversed =
                mHost.mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.surface_vertical_padded_list_view, mHost.mRoot, false)
                        .findViewById(R.id.surface_vertical_padded_list_view);
        reversed.setPadding(0, 0, 0, 0);
        reversed.setAdapter(new FixedRowsAdapter(20, 100, true));
        reversed.setReverseLayout(true);
        mHost.mRoot.addView(reversed, new FrameLayout.LayoutParams(200, 300));
        relayout(reversed, 200, 300);
        makeWindowVisible(reversed);

        final PlaybackFocusConfig cfg =
                new PlaybackFocusConfig.Builder()
                        .dwellMillis(0L)
                        .maxScrollVelocityPxPerSec(100_000f)
                        .hysteresisFraction(0f)
                        .build();
        final ActivePlaybackFocusController revCtrl =
                reversed.observePlaybackFocus(cfg, (a, b, c, d, e) -> {});
        try {
            revCtrl.evaluateNow();
            assertThat(revCtrl.getActivePosition()).isEqualTo(1);

            // In reverseLayout, scrolling UP (negative scrollByPixels -> positive displacement)
            // advances toward higher adapter positions!
            reversed.scrollByPixels(-300);
            revCtrl.evaluateNow();
            assertThat(revCtrl.getActivePosition()).isEqualTo(4);
            assertThat(revCtrl.getNextCandidatePosition()).isEqualTo(5);

            // Idle onPreDraw short-circuits without re-evaluating!
            final int evalsBefore = revCtrl.mEvaluationCount;
            reversed.getViewTreeObserver().dispatchOnPreDraw();
            reversed.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(revCtrl.mEvaluationCount).isEqualTo(evalsBefore);

            // Visibility change invalidates pre-draw cache and triggers evaluation.
            reversed.setVisibility(View.INVISIBLE);
            reversed.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(revCtrl.mEvaluationCount).isGreaterThan(evalsBefore);
            assertThat(revCtrl.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        } finally {
            revCtrl.close();
        }

        // 2. Horizontal RTL with logical direction: advancing toward higher indices moves LEFT.
        mHost.mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final ListView<FixedRowsAdapter> rtl =
                mHost.mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.surface_list_view, mHost.mRoot, false)
                        .findViewById(R.id.surface_list_view);
        rtl.setAdapter(
                new FixedRowsAdapter(20, 100, true, 100, ViewGroup.LayoutParams.MATCH_PARENT));
        rtl.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtl.setUseLogicalDirection(true);
        mHost.mRoot.addView(rtl, new FrameLayout.LayoutParams(300, 120));
        relayout(rtl, 300, 120);
        makeWindowVisible(rtl);

        final ActivePlaybackFocusController rtlCtrl =
                rtl.observePlaybackFocus(cfg, (a, b, c, d, e) -> {});
        try {
            rtlCtrl.evaluateNow();
            rtl.scrollByPixels(-300);
            rtlCtrl.evaluateNow();
            assertThat(rtlCtrl.getActivePosition()).isEqualTo(4);
            assertThat(rtlCtrl.getNextCandidatePosition()).isEqualTo(5);
        } finally {
            rtlCtrl.close();
        }

        // 3. Circular list wraps nextCandidatePosition modulo itemCount across seam!
        final ListView<FixedRowsAdapter> circular =
                mHost.mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.settle_list_circular, mHost.mRoot, false)
                        .findViewById(R.id.settle_list);
        circular.setAdapter(new FixedRowsAdapter(5, 100, true));
        mHost.mRoot.addView(circular, new FrameLayout.LayoutParams(200, 300));
        relayout(circular, 200, 300);
        makeWindowVisible(circular);

        final ActivePlaybackFocusController circCtrl =
                circular.observePlaybackFocus(cfg, (a, b, c, d, e) -> {});
        try {
            // Scroll forward until item 4 (last item) is centered -> nextCandidate wraps to 0!
            circular.scrollToPositionWithOffset(3, 0);
            relayout(circular, 200, 300);
            circCtrl.evaluateNow();
            assertThat(circCtrl.getActivePosition()).isEqualTo(4);
            assertThat(circCtrl.getNextCandidatePosition()).isZero();

            // Scroll backward so item 0 is centered with direction -1 -> nextCandidate wraps to 4!
            circular.scrollToPositionWithOffset(4, 0);
            relayout(circular, 200, 300);
            circular.scrollByPixels(-10);
            circCtrl.evaluateNow();
            assertThat(circCtrl.getActivePosition()).isZero();
            assertThat(circCtrl.getNextCandidatePosition()).isEqualTo(4);
        } finally {
            circCtrl.close();
        }
    }

    @Test
    public void collapsingChromeTrackerHandlesReverseLayoutRtlPostSnapSmoothnessAndScrollToTop() {
        // 1. Reverse vertical layout collapses 0 -> 1 and hides chrome when scrolling toward higher
        // indices.
        final ListView<FixedRowsAdapter> reversed =
                mHost.mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.surface_vertical_padded_list_view, mHost.mRoot, false)
                        .findViewById(R.id.surface_vertical_padded_list_view);
        reversed.setPadding(0, 0, 0, 0);
        reversed.setAdapter(new FixedRowsAdapter(20, 100, true));
        reversed.setReverseLayout(true);
        mHost.mRoot.addView(reversed, new FrameLayout.LayoutParams(200, 300));
        relayout(reversed, 200, 300);

        final CollapsingChromeTracker revTracker =
                CollapsingChromeTracker.attach(reversed, 200f, 50f, 40f, null);
        try {
            assertThat(revTracker.getCollapseProgress()).isZero();
            assertThat(revTracker.isChromeVisible()).isTrue();
            reversed.scrollByPixels(-100); // forward in reverseLayout
            assertThat(revTracker.getCollapseProgress()).isCloseTo(0.5f, within(1e-4f));
            assertThat(revTracker.isChromeVisible()).isFalse();

            // Programmatic scrollToPosition(0) resyncs via onScrollItemsChanged!
            reversed.scrollToPosition(0);
            relayout(reversed, 200, 300);
            assertThat(revTracker.getCollapseProgress()).isZero();
            assertThat(revTracker.isChromeVisible()).isTrue();
        } finally {
            revTracker.close();
        }

        // 2. Horizontal RTL with logical direction.
        mHost.mActivity.getApplicationInfo().flags |= ApplicationInfo.FLAG_SUPPORTS_RTL;
        final ListView<FixedRowsAdapter> rtl =
                mHost.mActivity
                        .getLayoutInflater()
                        .inflate(R.layout.surface_list_view, mHost.mRoot, false)
                        .findViewById(R.id.surface_list_view);
        rtl.setAdapter(
                new FixedRowsAdapter(20, 100, true, 100, ViewGroup.LayoutParams.MATCH_PARENT));
        rtl.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rtl.setUseLogicalDirection(true);
        mHost.mRoot.addView(rtl, new FrameLayout.LayoutParams(300, 120));
        relayout(rtl, 300, 120);

        final CollapsingChromeTracker rtlTracker =
                CollapsingChromeTracker.attach(rtl, 200f, 50f, 40f, null);
        try {
            rtl.scrollByPixels(-100);
            assertThat(rtlTracker.getCollapseProgress()).isCloseTo(0.5f, within(1e-4f));
            assertThat(rtlTracker.isChromeVisible()).isFalse();
        } finally {
            rtlTracker.close();
        }

        // 3. Post-snap 1px scroll moves smoothly from 0f and 1f without teleporting.
        final ListView<FixedRowsAdapter> list = new ListView<>(mHost.mActivity);
        list.setSnapAlignment(SnapAlignment.START);
        list.setAdapter(new FixedRowsAdapter(20, 100, true));
        mHost.mRoot.addView(list, new FrameLayout.LayoutParams(200, 300));
        relayout(list, 200, 300);
        final CollapsingChromeTracker tracker =
                CollapsingChromeTracker.attach(list, 200f, 50f, 40f, null);
        try {
            tracker.setSnapHeaderToNearestEdge(true);
            list.scrollByPixels(70); // 0.35
            tracker.handleScrollStateChanged(ScrollState.dragging);
            tracker.handleScrollStateChanged(ScrollState.idle);
            assertThat(tracker.getCollapseProgress()).isZero();

            // 1px scroll down moves smoothly to 0.005 (NOT 0.355!).
            list.scrollByPixels(1);
            assertThat(tracker.getCollapseProgress()).isCloseTo(0.005f, within(1e-4f));

            // Snap to 1f at effective 120px, then 1px up moves smoothly to 0.995 (NOT 0.595!).
            list.scrollByPixels(119); // effective = 120 -> 0.60
            tracker.handleScrollStateChanged(ScrollState.dragging);
            tracker.handleScrollStateChanged(ScrollState.idle);
            assertThat(tracker.getCollapseProgress()).isEqualTo(1f);
            list.scrollByPixels(-1);
            assertThat(tracker.getCollapseProgress()).isCloseTo(0.995f, within(1e-4f));
        } finally {
            tracker.close();
        }
    }
}
