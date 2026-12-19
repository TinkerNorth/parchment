// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.TextView;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.StagedAdapter;
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot;
import mobi.parchment.widget.adapterview.WorkingRangeTier;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w320dp-h640dp-mdpi")
public final class RecyclingTest {
    private final ActivityController<RecyclingActivity> mController =
            Robolectric.buildActivity(RecyclingActivity.class).setup();

    @After
    public void closeScreen() {
        mController.pause().stop().destroy();
    }

    @Test
    public void upFinishesTheScreenAndOtherActionsDoNot() {
        final RecyclingActivity screen = mController.get();
        final Menu actions = new PopupMenu(screen, charts()).getMenu();
        assertThat(screen.onOptionsItemSelected(actions.add(R.string.recycling_title))).isFalse();
        assertThat(screen.isFinishing()).isFalse();
        final MenuItem up =
                actions.add(Menu.NONE, android.R.id.home, Menu.NONE, R.string.recycling_title);
        assertThat(screen.onOptionsItemSelected(up)).isTrue();
        assertThat(screen.isFinishing()).isTrue();
    }

    @Test
    public void largeTypeKeepsTheChartAndItsFullBindLabelInView() {
        RuntimeEnvironment.setFontScale(2f);
        mController.recreate();
        final ListView<?> strip = charts();
        final View card = strip.getChildAt(0);
        final TextView label = card.findViewById(R.id.recycling_label);
        assertThat(image(card).getHeight()).isGreaterThanOrEqualTo(64);
        assertThat(label.getHeight()).isGreaterThanOrEqualTo(label.getLayout().getHeight());
        assertThat(label.getBottom()).isLessThanOrEqualTo(strip.getHeight());
        assertThat(mController.get().findViewById(R.id.recycling_page).canScrollVertically(1))
                .isTrue();
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    public void theChartStripAndVerticalControlsRemainScrollableOnAShortScreen() {
        final ListView<?> strip = charts();
        assertThat(strip.canScrollHorizontally(1)).isTrue();
        assertThat(mController.get().findViewById(R.id.recycling_page).canScrollVertically(1))
                .isTrue();
    }

    @Test
    public void ordinaryScrollingRebindsExistingViewsAndUnbindsOldDays() {
        final ListView<?> strip = charts();
        final int visible = strip.getChildCount();
        assertThat(visible).isGreaterThan(1);
        assertThat(total(R.id.recycling_created)).isEqualTo(visible);
        final int unbound = total(R.id.recycling_unbound);
        final int reused = total(R.id.recycling_reused);
        assertThat(total(R.id.recycling_binds)).isEqualTo(visible + unbound);
        assertThat(total(R.id.recycling_prepared)).isZero();
        final int step = strip.getChildAt(1).getLeft();
        for (int index = 0; index < 4; index++) {
            assertThat(strip.scrollByPixels(step)).isEqualTo(step);
        }
        assertThat(total(R.id.recycling_unbound)).isEqualTo(unbound + 4);
        assertThat(total(R.id.recycling_reused)).isGreaterThan(reused);
        assertThat(total(R.id.recycling_binds))
                .isEqualTo(total(R.id.recycling_created) + total(R.id.recycling_reused));
        assertThat(day(strip.getChildAt(0))).isEqualTo("Day 05");
        assertThat(total(R.id.recycling_prepared)).isZero();
    }

    @Test
    public void aShortReversalReusesTheExactCachedChartWithoutAnotherBind() {
        click(R.id.recycling_cache);
        final ListView<?> strip = charts();
        final View first = strip.getChildAt(0);
        final int unbound = total(R.id.recycling_unbound);
        final Bitmap before = chart(first);
        final int step = strip.getChildAt(1).getLeft();
        strip.scrollByPixels(step);
        final int outbound = total(R.id.recycling_binds);
        strip.scrollByPixels(-step);
        assertThat(strip.getChildAt(0)).isSameAs(first);
        assertThat(chart(first)).isSameAs(before);
        assertThat(total(R.id.recycling_binds)).isEqualTo(outbound);
        assertThat(total(R.id.recycling_unbound)).isEqualTo(unbound);
        click(R.id.recycling_cache);
        assertThat(total(R.id.recycling_unbound)).isEqualTo(unbound + 1);
    }

    @Test
    public void swappingTheAdapterReleasesBothCachedAndVisibleCharts() {
        click(R.id.recycling_cache);
        final ListView<?> strip = charts();
        final View first = strip.getChildAt(0);
        final int step = strip.getChildAt(1).getLeft();
        strip.scrollByPixels(step);
        final int before = total(R.id.recycling_created);
        assertThat(chart(first)).isNotNull();
        assertThat(total(R.id.recycling_released)).isZero();
        click(R.id.recycling_replace);
        assertThat(total(R.id.recycling_released)).isEqualTo(before);
        assertThat(image(first).getDrawable()).isNull();
        assertThat(total(R.id.recycling_created)).isGreaterThan(before);
    }

    @Test
    public void prefetchReservesOneBoundSlotAndBothSwitchesSurviveRecreation() {
        click(R.id.recycling_prefetch);
        final ListView<?> strip = charts();
        final int unbound = total(R.id.recycling_unbound);
        strip.scrollByPixels(strip.getChildAt(1).getLeft());
        assertThat(total(R.id.recycling_unbound)).isEqualTo(unbound);
        click(R.id.recycling_prefetch);
        assertThat(total(R.id.recycling_unbound)).isEqualTo(unbound + 1);
        click(R.id.recycling_prefetch);
        click(R.id.recycling_cache);
        final ExecutorService worker =
                (ExecutorService) charts().getAdapter().getItemPreparationExecutor();
        mController.recreate();
        assertThat(worker.isShutdown()).isTrue();
        assertThat(checked(R.id.recycling_prefetch)).isTrue();
        assertThat(checked(R.id.recycling_cache)).isTrue();
        final ListView<?> restored = charts();
        final int before = total(R.id.recycling_unbound);
        final int step = restored.getChildAt(1).getLeft() - restored.getChildAt(0).getLeft();
        for (int index = 0; index < 4; index++) restored.scrollByPixels(step);
        assertThat(total(R.id.recycling_unbound)).isEqualTo(before);
        restored.scrollByPixels(step);
        assertThat(total(R.id.recycling_unbound)).isEqualTo(before + 1);
        click(R.id.recycling_cache);
        assertThat(total(R.id.recycling_unbound)).isEqualTo(before + 4);
        click(R.id.recycling_prefetch);
        assertThat(total(R.id.recycling_unbound)).isEqualTo(before + 5);
    }

    @Test
    public void aCompletedWorkerChartMatchesDemandAndRebindsTheExistingCard() throws Exception {
        final ListView<RecyclingActivity.Tides> strip = charts();
        final RecyclingActivity.Tides adapter = strip.getAdapter();
        final View card = adapter.getView(0, null, strip);
        final Bitmap first = chart(card);
        final TextView label = card.findViewById(R.id.recycling_label);
        final String initialLabel = label.getText().toString();
        final Bitmap ready = prepare(adapter, 7, new CancellationSignal());
        assertThat(ready.isMutable()).isFalse();
        assertThat(first.sameAs(ready)).isFalse();
        final View demand = adapter.getView(7, null, strip);
        assertThat(ready.sameAs(chart(demand))).isTrue();
        final int before = total(R.id.recycling_reused);
        assertThat(total(R.id.recycling_prepared)).isZero();
        final View bound = adapter.bindPreparedItem(7, card, strip, ready);
        assertThat(bound).isSameAs(card);
        assertThat(chart(card)).isSameAs(ready);
        assertThat(day(card)).isEqualTo(day(demand));
        assertThat(label.getText().toString())
                .startsWith(initialLabel.split(" · ")[0])
                .isNotEqualTo(initialLabel);
        assertThat(total(R.id.recycling_prepared)).isOne();
        assertThat(total(R.id.recycling_reused)).isEqualTo(before + 1);
    }

    @Test
    public void cancelledPreparationProducesNoChartAndNoPreparedBind() throws Exception {
        final RecyclingActivity.Tides adapter = charts().getAdapter();
        final CancellationSignal stop = new CancellationSignal();
        stop.cancel();
        assertThat(prepare(adapter, 4, stop)).isNull();
        assertThat(total(R.id.recycling_prepared)).isZero();
    }

    @Test
    public void destroyingTheScreenDetachesTheAdapterAndReleasesCharts() {
        final ActivityController<RecyclingActivity> controller =
                Robolectric.buildActivity(RecyclingActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        final RecyclingActivity screen = controller.get();
        final ListView<RecyclingActivity.Tides> strip = screen.findViewById(R.id.parchment_view);
        final RecyclingActivity.Tides adapter = strip.getAdapter();
        final ExecutorService worker = (ExecutorService) adapter.getItemPreparationExecutor();
        final View firstCard = strip.getChildAt(0);
        final TextView released = screen.findViewById(R.id.recycling_released);
        final String releasedBeforeDestroy = released.getText().toString();
        assertThat(adapter).isNotNull();
        assertThat(image(firstCard).getDrawable()).isNotNull();
        controller.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(strip.getAdapter()).isNull();
        assertThat(image(firstCard).getDrawable()).isNull();
        assertThat(released.getText().toString()).isEqualTo(releasedBeforeDestroy);
        assertThat(worker.isShutdown()).isTrue();
    }

    @Test
    public void destroyingBeforeCreateShutsDownTheWorkerWithoutCrashing() {
        final ActivityController<RecyclingActivity> controller =
                Robolectric.buildActivity(RecyclingActivity.class);
        final RecyclingActivity screen = controller.get();
        assertThat(screen.isWorkerShutdown()).isFalse();
        controller.destroy();
        assertThat(screen.isWorkerShutdown()).isTrue();
    }

    @Test
    public void stagedAdapterContract_createsPreparesAndBindsCardsAndRejectsUnknownViewType() {
        final ListView<RecyclingActivity.Tides> strip = charts();
        final StagedAdapter staged = strip.getAdapter();
        final int createdBefore = total(R.id.recycling_created);
        final int reusedBefore = total(R.id.recycling_reused);
        final int preparedBefore = total(R.id.recycling_prepared);

        final View card = staged.createView(strip.getContext(), strip, 0);
        assertThat(card).isInstanceOf(TideCard.class);
        assertThat(total(R.id.recycling_created)).isEqualTo(createdBefore + 1);

        final Object prepared = staged.prepareItem(9);
        assertThat(prepared).isInstanceOf(Bitmap.class);
        staged.bindView(9, card, strip, prepared);
        assertThat(day(card)).isEqualTo("Day 10");
        assertThat(chart(card)).isSameAs(prepared);
        assertThat(total(R.id.recycling_prepared)).isEqualTo(preparedBefore + 1);
        assertThat(total(R.id.recycling_reused)).isEqualTo(reusedBefore);

        staged.bindView(10, card, strip);
        assertThat(day(card)).isEqualTo("Day 11");
        assertThat(total(R.id.recycling_reused)).isEqualTo(reusedBefore + 1);

        assertThatThrownBy(() -> staged.createView(strip.getContext(), strip, 1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void
            workingRangeObserver_tracksSnapshotsEnteredExitedTiersAcrossScrollAndClosesOnDestroy() {
        final RecyclingActivity screen = mController.get();
        final ListView<RecyclingActivity.Tides> strip = charts();

        final WorkingRangeSnapshot initial = screen.workingRangeSnapshot();
        assertThat(initial.isEmpty()).isFalse();
        final int initialDisplayFirst = initial.getDisplayFirst();
        final int initialDisplayLast = initial.getDisplayLast();
        final int initialPreloadFirst = initial.getPreloadFirst();
        assertThat(initialDisplayFirst).isGreaterThan(initial.getVisibleLast());
        assertThat(
                        screen.isPositionInWorkingRangeTier(
                                initialDisplayFirst, WorkingRangeTier.DISPLAY))
                .isTrue();
        assertThat(
                        screen.isPositionInWorkingRangeTier(
                                initialPreloadFirst, WorkingRangeTier.PRELOAD))
                .isTrue();

        final int step = strip.getChildAt(1).getLeft();
        for (int index = 0; index < 8; index++) {
            assertThat(strip.scrollByPixels(step)).isEqualTo(step);
        }
        shadowOf(Looper.getMainLooper()).idle();

        final WorkingRangeSnapshot scrolled = screen.workingRangeSnapshot();
        assertThat(scrolled.getVisibleFirst()).isGreaterThan(initial.getVisibleFirst());
        assertThat(scrolled.getDisplayFirst()).isGreaterThan(initialDisplayLast);
        assertThat(
                        screen.isPositionInWorkingRangeTier(
                                initialDisplayFirst, WorkingRangeTier.DISPLAY))
                .isFalse();
        assertThat(
                        screen.isPositionInWorkingRangeTier(
                                scrolled.getDisplayFirst(), WorkingRangeTier.DISPLAY))
                .isTrue();
        assertThat(
                        screen.isPositionInWorkingRangeTier(
                                scrolled.getPreloadLast(), WorkingRangeTier.PRELOAD))
                .isTrue();
        assertThat(scrolled.getTrailingFirst()).isGreaterThanOrEqualTo(0);
        assertThat(
                        screen.isPositionInWorkingRangeTier(
                                scrolled.getTrailingLast(), WorkingRangeTier.TRAILING))
                .isTrue();

        final ActivityController<RecyclingActivity> lifecycleController =
                Robolectric.buildActivity(RecyclingActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        final RecyclingActivity lifecycleScreen = lifecycleController.get();
        assertThat(lifecycleScreen.isWorkingRangeClosed()).isFalse();
        lifecycleController.pause().stop().destroy();
        shadowOf(Looper.getMainLooper()).idle();
        assertThat(lifecycleScreen.isWorkingRangeClosed()).isTrue();
    }

    @Test
    public void flingLayerCacheDefaultsToOffWithZeroCachedLayers() {
        final RecyclingActivity screen = mController.get();
        final ListView<RecyclingActivity.Tides> strip = charts();
        assertThat(checked(R.id.recycling_fling_layers)).isFalse();
        assertThat(strip.isFlingLayerCachingEnabled()).isFalse();
        assertThat(strip.getCachedFlingLayerCount()).isZero();
        assertThat(flingLayerStatus())
                .isEqualTo(screen.getString(R.string.recycling_fling_layers_off));
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "w320dp-h640dp-mdpi")
    public void flingLayerCacheToggleTracksLiveAndPeakSurvivesRecreationAndDoesNotTouchPrefetch() {
        final RecyclingActivity screen = mController.get();
        final String offText = screen.getString(R.string.recycling_fling_layers_off);
        final String zeroActiveText =
                screen.getString(R.string.recycling_fling_layers_active, 0, 0);

        click(R.id.recycling_fling_layers);
        final ListView<RecyclingActivity.Tides> strip = charts();
        markWindowVisible(strip);
        assertThat(checked(R.id.recycling_fling_layers)).isTrue();
        assertThat(checked(R.id.recycling_prefetch)).isFalse();
        assertThat(strip.isFlingLayerCachingEnabled()).isTrue();
        assertThat(strip.getCachedFlingLayerCount()).isZero();
        assertThat(flingLayerStatus()).isEqualTo(zeroActiveText);

        // Verify toggling fling layer cache did not accidentally enable prefetch caching.
        final int unboundBefore = total(R.id.recycling_unbound);
        strip.scrollByPixels(strip.getChildAt(1).getLeft());
        assertThat(total(R.id.recycling_unbound)).isEqualTo(unboundBefore + 1);

        // Launch a fast horizontal fling and draw with a real API 29+ RenderNode RecordingCanvas.
        final boolean wasPaused = ShadowChoreographer.isPaused();
        final Duration previousFrameDelay = ShadowChoreographer.getFrameDelay();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        final int peakObserved;
        final String retainedPeakText;
        try {
            peakObserved = flingAndDrawHardwareFrame(strip);
            assertThat(peakObserved).isPositive();
            final String livePeakText =
                    screen.getString(
                            R.string.recycling_fling_layers_active, peakObserved, peakObserved);
            strip.getViewTreeObserver().dispatchOnPreDraw();
            // Status TextView updates coalesce via post instead of calling setText() inside
            // onPreDraw.
            assertThat(flingLayerStatus()).isEqualTo(zeroActiveText);
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(flingLayerStatus()).isEqualTo(livePeakText);

            // Stopping scroll discards live layers immediately while retaining session peak.
            strip.stopScroll();
            strip.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(strip.getCachedFlingLayerCount()).isZero();
            assertThat(flingLayerStatus()).isEqualTo(livePeakText);
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            shadowOf(Looper.getMainLooper()).idle();
            retainedPeakText =
                    screen.getString(R.string.recycling_fling_layers_active, 0, peakObserved);
            assertThat(flingLayerStatus()).isEqualTo(retainedPeakText);
        } finally {
            ShadowChoreographer.setFrameDelay(previousFrameDelay);
            ShadowChoreographer.setPaused(wasPaused);
        }

        // Checked state, enabled flag, and session peak survive Activity recreation.
        mController.recreate();
        assertThat(checked(R.id.recycling_fling_layers)).isTrue();
        assertThat(charts().isFlingLayerCachingEnabled()).isTrue();
        assertThat(charts().getCachedFlingLayerCount()).isZero();
        assertThat(flingLayerStatus()).isEqualTo(retainedPeakText);

        // Unchecking immediately disables caching, clears peak, and restores the off label.
        click(R.id.recycling_fling_layers);
        assertThat(checked(R.id.recycling_fling_layers)).isFalse();
        assertThat(charts().isFlingLayerCachingEnabled()).isFalse();
        assertThat(charts().getCachedFlingLayerCount()).isZero();
        assertThat(flingLayerStatus()).isEqualTo(offText);

        // Re-enabling starts cleanly with zeroed live and peak counts.
        click(R.id.recycling_fling_layers);
        assertThat(charts().isFlingLayerCachingEnabled()).isTrue();
        assertThat(flingLayerStatus()).isEqualTo(zeroActiveText);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "w320dp-h640dp-mdpi")
    public void destroyingActivityCancelsPendingFlingLayerStatusUpdate() {
        final ActivityController<RecyclingActivity> controller =
                Robolectric.buildActivity(RecyclingActivity.class).setup();
        shadowOf(Looper.getMainLooper()).idle();
        final RecyclingActivity screen = controller.get();
        screen.findViewById(R.id.recycling_fling_layers).performClick();
        shadowOf(Looper.getMainLooper()).idle();
        final ListView<RecyclingActivity.Tides> strip = screen.findViewById(R.id.parchment_view);
        markWindowVisible(strip);
        final TextView status = screen.findViewById(R.id.recycling_fling_layers_status);
        final String statusBeforePreDraw = status.getText().toString();

        final boolean wasPaused = ShadowChoreographer.isPaused();
        final Duration previousFrameDelay = ShadowChoreographer.getFrameDelay();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        try {
            final int peakObserved = flingAndDrawHardwareFrame(strip);
            assertThat(peakObserved).isPositive();
            strip.getViewTreeObserver().dispatchOnPreDraw();
            assertThat(status.getText().toString()).isEqualTo(statusBeforePreDraw);

            controller.pause().stop().destroy();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(status.getText().toString()).isEqualTo(statusBeforePreDraw);
        } finally {
            ShadowChoreographer.setFrameDelay(previousFrameDelay);
            ShadowChoreographer.setPaused(wasPaused);
        }
    }

    private static void markWindowVisible(final View view) {
        final Object attachment = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachment != null) {
            ReflectionHelpers.setField(attachment, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static int flingAndDrawHardwareFrame(final ListView<?> strip) {
        final long downTime = SystemClock.uptimeMillis();
        final float y = Math.max(1f, strip.getHeight() / 2f);
        dispatchHorizontalTouch(strip, downTime, downTime, MotionEvent.ACTION_DOWN, 280f, y);
        ShadowSystemClock.advanceBy(Duration.ofMillis(10));
        dispatchHorizontalTouch(
                strip, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 200f, y);
        ShadowSystemClock.advanceBy(Duration.ofMillis(10));
        dispatchHorizontalTouch(
                strip, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 100f, y);
        ShadowSystemClock.advanceBy(Duration.ofMillis(10));
        dispatchHorizontalTouch(
                strip, downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, 20f, y);

        int peak = 0;
        for (int step = 0; step < 5; step++) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            shadowOf(Looper.getMainLooper()).idle();
            final int w = Math.max(1, strip.getWidth());
            final int h = Math.max(1, strip.getHeight());
            final RenderNode parent = new RenderNode("RecyclingTestParent");
            parent.setPosition(0, 0, w, h);
            final RecordingCanvas canvas = parent.beginRecording(w, h);
            try {
                strip.draw(canvas);
            } finally {
                parent.endRecording();
                parent.discardDisplayList();
            }
            peak = Math.max(peak, strip.getCachedFlingLayerCount());
            if (peak > 0) {
                break;
            }
        }
        return peak;
    }

    private static void dispatchHorizontalTouch(
            final View target,
            final long downTime,
            final long eventTime,
            final int action,
            final float x,
            final float y) {
        final MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
        try {
            target.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private String flingLayerStatus() {
        return mController
                .get()
                .<TextView>findViewById(R.id.recycling_fling_layers_status)
                .getText()
                .toString();
    }

    private static Bitmap prepare(
            final RecyclingActivity.Tides adapter,
            final int position,
            final CancellationSignal stop)
            throws Exception {
        final Integer key = adapter.getItemPreparationKey(position, 0, 0);
        final FutureTask<Bitmap> request = new FutureTask<>(new Prepare(adapter, key, stop));
        adapter.getItemPreparationExecutor().execute(request);
        return request.get(5, TimeUnit.SECONDS);
    }

    private static final class Prepare implements Callable<Bitmap> {
        private final RecyclingActivity.Tides mAdapter;
        private final Integer mKey;
        private final CancellationSignal mStop;

        Prepare(
                final RecyclingActivity.Tides adapter,
                final Integer key,
                final CancellationSignal stop) {
            mAdapter = adapter;
            mKey = key;
            mStop = stop;
        }

        @Override
        public Bitmap call() {
            assertThat(Thread.currentThread()).isNotSameAs(Looper.getMainLooper().getThread());
            return mAdapter.prepareItemContent(mKey, mStop);
        }
    }

    private ListView<RecyclingActivity.Tides> charts() {
        shadowOf(Looper.getMainLooper()).idle();
        return mController.get().findViewById(R.id.parchment_view);
    }

    private boolean checked(final int id) {
        return mController.get().<CheckBox>findViewById(id).isChecked();
    }

    private void click(final int id) {
        mController.get().findViewById(id).performClick();
        shadowOf(Looper.getMainLooper()).idle();
    }

    private int total(final int id) {
        shadowOf(Looper.getMainLooper()).idle();
        final TextView text = mController.get().findViewById(id);
        return Integer.parseInt(text.getText().toString().split(" ")[1]);
    }

    private static ImageView image(final View card) {
        return card.findViewById(R.id.recycling_chart);
    }

    private static Bitmap chart(final View card) {
        final BitmapDrawable drawable = (BitmapDrawable) image(card).getDrawable();
        return drawable.getBitmap();
    }

    private static String day(final View card) {
        return card.<TextView>findViewById(R.id.recycling_day).getText().toString();
    }
}
