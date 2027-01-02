// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.HorizontalListView;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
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
public final class PlaybackFocusCoverageTest {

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
    public void playbackFocusConfigEqualsHashCodeToStringAndBuilderValidation() {
        assertThatNullPointerException().isThrownBy(() -> new PlaybackFocusConfig.Builder(null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().minVisibleFraction(0f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().minVisibleFraction(1.1f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().minVisibleFraction(Float.NaN));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().targetFocusFraction(-0.1f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().targetFocusFraction(1.5f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().targetFocusFraction(Float.NaN));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().maxScrollVelocityPxPerSec(-1f));
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new PlaybackFocusConfig.Builder()
                                .maxScrollVelocityPxPerSec(Float.POSITIVE_INFINITY));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().dwellMillis(-1L));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().hysteresisFraction(-0.1f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().hysteresisFraction(1.5f));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new PlaybackFocusConfig.Builder().hysteresisFraction(Float.NaN));

        final PlaybackFocusConfig base = PlaybackFocusConfig.defaults();
        final PlaybackFocusConfig copy = new PlaybackFocusConfig.Builder(base).build();
        assertThat(base.equals(base)).isTrue();
        assertThat(base.equals(copy)).isTrue();
        assertThat(base.hashCode()).isEqualTo(copy.hashCode());
        assertThat(base.equals(null)).isFalse();
        assertThat(base.equals("cfg")).isFalse();

        assertThat(base)
                .isNotEqualTo(
                        new PlaybackFocusConfig.Builder(base).minVisibleFraction(0.8f).build());
        assertThat(base)
                .isNotEqualTo(
                        new PlaybackFocusConfig.Builder(base).targetFocusFraction(0.2f).build());
        assertThat(base)
                .isNotEqualTo(
                        new PlaybackFocusConfig.Builder(base)
                                .maxScrollVelocityPxPerSec(500f)
                                .build());
        assertThat(base)
                .isNotEqualTo(new PlaybackFocusConfig.Builder(base).dwellMillis(0L).build());
        assertThat(base)
                .isNotEqualTo(
                        new PlaybackFocusConfig.Builder(base).hysteresisFraction(0.3f).build());
        final PlaybackFocusConfig noPrefer =
                new PlaybackFocusConfig.Builder(base)
                        .dwellMillis(0x1_0000_0005L)
                        .preferFocusedItem(false)
                        .build();
        assertThat(base).isNotEqualTo(noPrefer);
        assertThat(base.hashCode()).isNotEqualTo(noPrefer.hashCode());
        assertThat(noPrefer.toString()).contains("preferFocusedItem=false");
    }

    @Test
    public void controllerCoversDwellVelocityEligibilityFocusPreferenceCircularAndWatchCallbacks() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final FixedRows adapter =
                FixedRows.stable(12, 200, 150).withContext(mActivity).withFocusable(true);
        list.setAdapter(adapter);
        mount(list, 200, 300);
        setWindowVisibleAndTouch(list, false);

        final List<String> events = new ArrayList<>();
        final PlaybackFocusConfig cfg =
                new PlaybackFocusConfig.Builder()
                        .minVisibleFraction(0.5f)
                        .targetFocusFraction(0.5f)
                        .maxScrollVelocityPxPerSec(500f)
                        .dwellMillis(100L)
                        .hysteresisFraction(0.15f)
                        .preferFocusedItem(true)
                        .build();

        // Eligibility excludes position 1 so next-candidate scan skips it.
        final ActivePlaybackFocusController controller =
                ActivePlaybackFocusController.observe(
                        list,
                        cfg,
                        (pos, stableId) -> pos != 1,
                        (activePos, activeId, nextPos, nextId, fast) ->
                                events.add(activePos + ":" + nextPos + ":" + fast));

        // Initial evaluation starts dwell timer; advancing past dwell commits winner.
        controller.evaluateNow();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
        assertThat(controller.getActivePosition()).isEqualTo(0);
        assertThat(controller.getActiveStableId()).isEqualTo(0L);
        assertThat(controller.getNextCandidatePosition()).isEqualTo(2);
        assertThat(controller.getNextCandidateStableId()).isEqualTo(2L);
        assertThat(controller.isScrollingTooFast()).isFalse();

        // Focus change on item 2 in non-touch mode triggers Watch.onGlobalFocusChanged() and state
        // callbacks.
        list.scrollByPixels(150);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
        final View row2 = list.sceneLayout().getViewForPosition(2);
        assertThat(row2).isNotNull();
        assertThat(row2.requestFocus()).isTrue();
        final Object watch = ReflectionHelpers.getField(controller, "mWatch");
        ((ViewTreeObserver.OnGlobalFocusChangeListener) watch).onGlobalFocusChanged(null, row2);
        ((OnScrollListener) watch).onScrollStateChanged(list, ScrollState.idle);
        ((OnScrollListener) watch).onScrolled(list, -1);
        list.getViewTreeObserver().dispatchOnGlobalLayout();
        list.getViewTreeObserver().dispatchOnPreDraw();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
        controller.evaluateNow();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
        assertThat(controller.getActivePosition()).isEqualTo(2);

        // High-speed scroll suppresses switching (scrollingTooFast=true), then settles when idle.
        final long baseMs = SystemClock.uptimeMillis();
        list.scrollByPixels(100);
        list.scrollByPixels(200);
        controller.evaluate(baseMs + 5L);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));

        // Reverse scroll direction switches next-candidate lookahead backward.
        list.scrollByPixels(-120);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));

        // Detach pauses playback; reattach resumes; close emits final paused state cleanly.
        mRoot.removeView(list);
        assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        mount(list, 200, 300);
        setWindowVisibleAndTouch(list, false);
        controller.evaluateNow();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120));
        assertThat(controller.getActivePosition()).isGreaterThanOrEqualTo(0);

        controller.close();
        controller.close();
        assertThat(controller.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(events).isNotEmpty();

        // Circular horizontal list with unstable IDs & zero dwell exercises circular wrap scan +
        // positional identity.
        final CircularHorizontalList circular = new CircularHorizontalList(mActivity);
        circular.setAdapter(new FixedRows(4, 150, 120).withContext(mActivity));
        mount(circular, 300, 120);
        setWindowVisibleAndTouch(circular, true);

        final ActivePlaybackFocusController circCtrl =
                ActivePlaybackFocusController.observe(
                        circular,
                        new PlaybackFocusConfig.Builder()
                                .dwellMillis(0L)
                                .preferFocusedItem(false)
                                .build(),
                        null,
                        (a, id, next, nextId, fast) -> {});
        circCtrl.evaluateNow();
        assertThat(circCtrl.getActivePosition()).isGreaterThanOrEqualTo(0);
        assertThat(circCtrl.getNextCandidatePosition()).isGreaterThanOrEqualTo(0);
        circular.scrollByPixels(-150);
        circCtrl.evaluateNow();
        circCtrl.close();

        // Horizontal non-circular list with all items ineligible tests INVALID_POSITION winner &
        // next.
        final HorizontalListView noneEligible = new HorizontalListView(mActivity);
        noneEligible.setAdapter(FixedRows.stable(4, 150, 120).withContext(mActivity));
        mount(noneEligible, 300, 120);
        setWindowVisibleAndTouch(noneEligible, true);
        final ActivePlaybackFocusController emptyCtrl =
                ActivePlaybackFocusController.observe(
                        noneEligible,
                        new PlaybackFocusConfig.Builder().dwellMillis(0L).build(),
                        (p, id) -> false,
                        (a, id, next, nextId, fast) -> {});
        emptyCtrl.evaluateNow();
        assertThat(emptyCtrl.getActivePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        assertThat(emptyCtrl.getNextCandidatePosition()).isEqualTo(AdapterView.INVALID_POSITION);
        emptyCtrl.close();
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void setWindowVisibleAndTouch(final View view, final boolean inTouchMode) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
            ReflectionHelpers.setField(attachInfo, "mHasWindowFocus", true);
            ReflectionHelpers.setField(attachInfo, "mInTouchMode", inTouchMode);
        }
    }

    private static final class CircularHorizontalList extends ListView<Adapter> {
        CircularHorizontalList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes attrs =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            false);
            final ListLayoutManager layout = new ListLayoutManager(this, this, recycler, attrs);
            return createAdapterViewInitializer(context, false, recycler, layout, false, null, 0);
        }
    }
}
