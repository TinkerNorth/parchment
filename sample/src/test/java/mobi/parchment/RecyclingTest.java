// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Looper;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.RelativeLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import mobi.parchment.generated.RecyclingCardFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.StagedAdapter;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.WorkingRangeSnapshot;
import mobi.parchment.widget.adapterview.WorkingRangeTier;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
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

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledViewFactoryMatchesInflatedTideCardStructureLayoutAndPixels() {
        final RecyclingActivity screen = mController.get();
        final ListView<RecyclingActivity.Tides> strip = charts();
        final TypedViewFactory singletonFactory = RecyclingCardFactory.INSTANCE;
        final LayoutInflater inflater = LayoutInflater.from(screen);

        final TideCard compiled = assertCompiledMatchesInflatedCard(screen, strip);

        // AsyncPoolWarmer invokes TypedViewFactory with parent == null for standalone pools.
        final View detachedFromSingleton =
                RecyclingCardFactory.INSTANCE.createView(screen, null, 0);
        assertThat(detachedFromSingleton).isInstanceOf(TideCard.class);
        assertThat(((ViewGroup) detachedFromSingleton).getChildCount()).isEqualTo(3);
        assertThat(detachedFromSingleton.getLayoutParams()).isNotNull();
        assertThat(detachedFromSingleton.getLayoutParams().width)
                .isEqualTo(compiled.getLayoutParams().width);
        assertThat(detachedFromSingleton.getLayoutParams().height)
                .isEqualTo(compiled.getLayoutParams().height);

        final View detachedFromConstructor = new RecyclingCardFactory().createView(screen, null, 0);
        assertThat(detachedFromConstructor).isInstanceOf(TideCard.class);
        assertThat(((ViewGroup) detachedFromConstructor).getChildCount()).isEqualTo(3);

        final ViewGroup[] extraParents =
                new ViewGroup[] {
                    new LinearLayout(screen),
                    new FrameLayout(screen),
                    new RelativeLayout(screen),
                    new GridPatternView<RecyclingActivity.Tides>(screen),
                };
        for (final ViewGroup parent : extraParents) {
            final View inflatedForParent = inflater.inflate(R.layout.recycling_card, parent, false);
            final View compiledForParent = singletonFactory.createView(screen, parent, 0);
            assertSameLayoutParams(compiledForParent, inflatedForParent);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledViewFactoryMatchesInflatedTideCardAtTwiceNormalFontScale() {
        RuntimeEnvironment.setFontScale(2f);
        mController.recreate();
        final RecyclingActivity screen = mController.get();
        assertThat(screen.getResources().getConfiguration().fontScale).isEqualTo(2f);
        assertCompiledMatchesInflatedCard(screen, charts());
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w320dp-h640dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledViewFactoryMatchesInflatedTideCardInRtl() {
        final RecyclingActivity screen = mController.get();
        assertThat(screen.getResources().getConfiguration().getLayoutDirection())
                .isEqualTo(View.LAYOUT_DIRECTION_RTL);
        final TideCard compiled = assertCompiledMatchesInflatedCard(screen, charts());
        assertThat(compiled.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        for (int index = 0; index < compiled.getChildCount(); index++) {
            assertThat(compiled.getChildAt(index).getLayoutDirection())
                    .isEqualTo(View.LAYOUT_DIRECTION_RTL);
        }
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.VANILLA_ICE_CREAM, qualifiers = "w320dp-h640dp-mdpi")
    public void compiledViewFactoryAndFlingLayerCacheCoordinateAcrossToggleReplaceAndRecreation() {
        final RecyclingActivity screen = mController.get();
        final String compiledOffText = screen.getString(R.string.recycling_compiled_factory_off);
        final String compiledOnText = screen.getString(R.string.recycling_compiled_factory_on);
        final String zeroActiveText =
                screen.getString(R.string.recycling_fling_layers_active, 0, 0);

        click(R.id.recycling_fling_layers);
        click(R.id.recycling_compiled_factory);
        final ListView<RecyclingActivity.Tides> strip = charts();
        markWindowVisible(strip);
        assertThat(checked(R.id.recycling_fling_layers)).isTrue();
        assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
        assertThat(strip.isFlingLayerCachingEnabled()).isTrue();
        assertThat(strip.getAdapter().usesCompiledFactory()).isTrue();
        assertThat(compiledFactoryStatus()).isEqualTo(compiledOnText);
        assertThat(flingLayerStatus()).isEqualTo(zeroActiveText);

        final boolean wasPaused = ShadowChoreographer.isPaused();
        final Duration previousFrameDelay = ShadowChoreographer.getFrameDelay();
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        int expectedPeak = 0;
        try {
            final int compiledPeak = flingAndDrawHardwareFrame(strip);
            assertThat(compiledPeak).isPositive();
            final int compiledLive = strip.getCachedFlingLayerCount();
            assertThat(compiledLive).isPositive();
            expectedPeak = compiledPeak;
            strip.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(flingLayerStatus())
                    .isEqualTo(
                            screen.getString(
                                    R.string.recycling_fling_layers_active,
                                    compiledLive,
                                    expectedPeak));

            // Toggling compiled factory OFF while layers are live discards them and keeps peak.
            click(R.id.recycling_compiled_factory);
            assertThat(checked(R.id.recycling_compiled_factory)).isFalse();
            assertThat(strip.getAdapter().usesCompiledFactory()).isFalse();
            assertThat(compiledFactoryStatus()).isEqualTo(compiledOffText);
            assertThat(strip.isFlingLayerCachingEnabled()).isTrue();
            assertThat(strip.getCachedFlingLayerCount()).isZero();
            assertThat(flingLayerStatus())
                    .isEqualTo(
                            screen.getString(
                                    R.string.recycling_fling_layers_active, 0, expectedPeak));

            strip.stopScroll();
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(strip.getChildCount()).isGreaterThan(1);

            final int xmlPeak = flingAndDrawHardwareFrame(strip);
            assertThat(xmlPeak).isPositive();
            assertThat(strip.getCachedFlingLayerCount()).isPositive();
            expectedPeak = Math.max(expectedPeak, xmlPeak);
            strip.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();

            // Toggling compiled factory back ON while layers are live discards them and keeps peak.
            click(R.id.recycling_compiled_factory);
            assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
            assertThat(strip.getAdapter().usesCompiledFactory()).isTrue();
            assertThat(compiledFactoryStatus()).isEqualTo(compiledOnText);
            assertThat(strip.isFlingLayerCachingEnabled()).isTrue();
            assertThat(strip.getCachedFlingLayerCount()).isZero();
            assertThat(flingLayerStatus())
                    .isEqualTo(
                            screen.getString(
                                    R.string.recycling_fling_layers_active, 0, expectedPeak));

            strip.stopScroll();
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(strip.getChildCount()).isGreaterThan(1);

            final int secondCompiledPeak = flingAndDrawHardwareFrame(strip);
            assertThat(secondCompiledPeak).isPositive();
            final int secondCompiledLive = strip.getCachedFlingLayerCount();
            assertThat(secondCompiledLive).isPositive();
            expectedPeak = Math.max(expectedPeak, secondCompiledPeak);
            strip.getViewTreeObserver().dispatchOnPreDraw();
            shadowOf(Looper.getMainLooper()).idle();
            assertThat(flingLayerStatus())
                    .isEqualTo(
                            screen.getString(
                                    R.string.recycling_fling_layers_active,
                                    secondCompiledLive,
                                    expectedPeak));

            // Replacing the adapter while compiled layers are live drops live count and keeps peak.
            click(R.id.recycling_replace);
            assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
            assertThat(strip.getAdapter().usesCompiledFactory()).isTrue();
            assertThat(compiledFactoryStatus()).isEqualTo(compiledOnText);
            assertThat(strip.isFlingLayerCachingEnabled()).isTrue();
            assertThat(strip.getCachedFlingLayerCount()).isZero();
            assertThat(flingLayerStatus())
                    .isEqualTo(
                            screen.getString(
                                    R.string.recycling_fling_layers_active, 0, expectedPeak));
            strip.stopScroll();
            strip.getViewTreeObserver().dispatchOnPreDraw();
            ShadowSystemClock.advanceBy(Duration.ofMillis(16));
            shadowOf(Looper.getMainLooper()).idle();
        } finally {
            ShadowChoreographer.setFrameDelay(previousFrameDelay);
            ShadowChoreographer.setPaused(wasPaused);
        }
        shadowOf(Looper.getMainLooper()).idle();

        final String retainedPeakText =
                screen.getString(R.string.recycling_fling_layers_active, 0, expectedPeak);
        mController.recreate();
        final ListView<RecyclingActivity.Tides> restored = charts();
        assertThat(checked(R.id.recycling_fling_layers)).isTrue();
        assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
        assertThat(restored.isFlingLayerCachingEnabled()).isTrue();
        assertThat(restored.getCachedFlingLayerCount()).isZero();
        assertThat(restored.getAdapter().usesCompiledFactory()).isTrue();
        assertThat(compiledFactoryStatus()).isEqualTo(compiledOnText);
        assertThat(flingLayerStatus()).isEqualTo(retainedPeakText);
    }

    @Test
    public void compiledViewFactoryDefaultsToOffWithLayoutInflaterStatus() {
        final RecyclingActivity screen = mController.get();
        assertThat(checked(R.id.recycling_compiled_factory)).isFalse();
        assertThat(charts().getAdapter().usesCompiledFactory()).isFalse();
        assertThat(compiledFactoryStatus())
                .isEqualTo(screen.getString(R.string.recycling_compiled_factory_off))
                .isEqualTo("Factory: LayoutInflater (XML)");
    }

    @Test
    public void compiledViewFactoryToggleResetsCountersSurvivesReplaceAndRecreationAndTurnsOff() {
        final RecyclingActivity screen = mController.get();
        final String offText = screen.getString(R.string.recycling_compiled_factory_off);
        final String onText = screen.getString(R.string.recycling_compiled_factory_on);

        // Drive XML counters and releases above zero so toggling ON exercises detached Totals.
        final ListView<RecyclingActivity.Tides> initialStrip = charts();
        final int initialStep =
                initialStrip.getChildAt(1).getLeft() - initialStrip.getChildAt(0).getLeft();
        initialStrip.scrollByPixels(initialStep);
        initialStrip.scrollByPixels(initialStep);
        click(R.id.recycling_replace);
        assertThat(total(R.id.recycling_unbound)).isPositive();
        assertThat(total(R.id.recycling_released)).isPositive();

        // Toggle ON: counters reset cleanly without stale onRowReleased() leakage.
        click(R.id.recycling_compiled_factory);
        final ListView<RecyclingActivity.Tides> compiledStrip = charts();
        final int compiledVisible = compiledStrip.getChildCount();
        assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
        assertThat(compiledStrip.getAdapter().usesCompiledFactory()).isTrue();
        assertThat(compiledFactoryStatus())
                .isEqualTo(onText)
                .isEqualTo("Factory: RecyclingCardFactory (compiled)");
        assertThat(compiledVisible).isGreaterThan(1);
        assertThat(total(R.id.recycling_created)).isEqualTo(compiledVisible);
        assertThat(total(R.id.recycling_released)).isZero();
        assertThat(total(R.id.recycling_prepared)).isZero();
        assertThat(total(R.id.recycling_binds))
                .isEqualTo(total(R.id.recycling_created) + total(R.id.recycling_reused));
        assertThat(compiledStrip.getChildAt(0)).isInstanceOf(TideCard.class);
        assertThat(day(compiledStrip.getChildAt(0))).isEqualTo("Day 03");
        assertThat(chart(compiledStrip.getChildAt(0))).isNotNull();

        // Scroll, reuse, unbind, and reject unknown viewType under the compiled factory.
        final int unboundBefore = total(R.id.recycling_unbound);
        final int reusedBefore = total(R.id.recycling_reused);
        final int step =
                compiledStrip.getChildAt(1).getLeft() - compiledStrip.getChildAt(0).getLeft();
        for (int index = 0; index < 4; index++) {
            assertThat(compiledStrip.scrollByPixels(step)).isEqualTo(step);
        }
        assertThat(total(R.id.recycling_unbound)).isEqualTo(unboundBefore + 4);
        assertThat(total(R.id.recycling_reused)).isGreaterThan(reusedBefore);
        assertThat(total(R.id.recycling_binds))
                .isEqualTo(total(R.id.recycling_created) + total(R.id.recycling_reused));
        assertThat(day(compiledStrip.getChildAt(0))).isEqualTo("Day 07");
        final RecyclingActivity.Tides adapterBeforeReplace = compiledStrip.getAdapter();
        assertThatThrownBy(() -> adapterBeforeReplace.createView(screen, compiledStrip, 1))
                .isInstanceOf(IllegalArgumentException.class);

        // Replace adapter preserves compiled factory mode and accumulates into current totals.
        final int createdBeforeReplace = total(R.id.recycling_created);
        click(R.id.recycling_replace);
        final ListView<RecyclingActivity.Tides> replacedStrip = charts();
        assertThat(replacedStrip.getAdapter()).isNotSameAs(adapterBeforeReplace);
        assertThat(replacedStrip.getAdapter().usesCompiledFactory()).isTrue();
        assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
        assertThat(compiledFactoryStatus()).isEqualTo(onText);
        assertThat(day(replacedStrip.getChildAt(0))).isEqualTo("Day 07");
        assertThat(total(R.id.recycling_released)).isEqualTo(createdBeforeReplace);
        assertThat(total(R.id.recycling_created)).isGreaterThan(createdBeforeReplace);

        // Activity recreation restores compiled mode before initial adapter setup.
        mController.recreate();
        final ListView<RecyclingActivity.Tides> restoredStrip = charts();
        assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
        assertThat(restoredStrip.getAdapter().usesCompiledFactory()).isTrue();
        assertThat(compiledFactoryStatus()).isEqualTo(onText);
        assertThat(day(restoredStrip.getChildAt(0))).isEqualTo("Day 07");
        assertThat(total(R.id.recycling_created)).isEqualTo(restoredStrip.getChildCount());
        assertThat(total(R.id.recycling_released)).isZero();

        // Toggling back OFF cleanly resets counters and returns to LayoutInflater.
        click(R.id.recycling_compiled_factory);
        final ListView<RecyclingActivity.Tides> xmlStrip = charts();
        assertThat(checked(R.id.recycling_compiled_factory)).isFalse();
        assertThat(xmlStrip.getAdapter().usesCompiledFactory()).isFalse();
        assertThat(compiledFactoryStatus()).isEqualTo(offText);
        assertThat(total(R.id.recycling_created)).isEqualTo(xmlStrip.getChildCount());
        assertThat(total(R.id.recycling_released)).isZero();
        final int xmlStep = xmlStrip.getChildAt(1).getLeft() - xmlStrip.getChildAt(0).getLeft();
        assertThat(xmlStrip.scrollByPixels(xmlStep)).isEqualTo(xmlStep);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void largeTypeWithCompiledFactoryKeepsTheChartAndFullBindLabelInView() {
        click(R.id.recycling_compiled_factory);
        RuntimeEnvironment.setFontScale(2f);
        mController.recreate();
        final ListView<RecyclingActivity.Tides> strip = charts();
        assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
        assertThat(strip.getAdapter().usesCompiledFactory()).isTrue();
        final View card = strip.getChildAt(0);
        final TextView dayLabel = card.findViewById(R.id.recycling_day);
        final TextView label = card.findViewById(R.id.recycling_label);
        assertThat(dayLabel.getLayout()).isNotNull();
        assertThat(label.getLayout()).isNotNull();
        assertThat(image(card).getHeight()).isGreaterThanOrEqualTo(64);
        assertThat(dayLabel.getHeight()).isGreaterThanOrEqualTo(dayLabel.getLayout().getHeight());
        assertThat(label.getHeight()).isGreaterThanOrEqualTo(label.getLayout().getHeight());
        assertThat(label.getBottom()).isLessThanOrEqualTo(strip.getHeight());
        assertThat(strip.canScrollHorizontally(1)).isTrue();
        assertThat(mController.get().findViewById(R.id.recycling_page).canScrollVertically(1))
                .isTrue();
    }

    @Test
    @Config(qualifiers = "w640dp-h320dp-land-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void shortLandscapeWithCompiledFactoryAndLargeTypeStaysScrollableAndUnclipped() {
        click(R.id.recycling_compiled_factory);
        RuntimeEnvironment.setFontScale(2f);
        mController.recreate();
        final ListView<RecyclingActivity.Tides> strip = charts();
        assertThat(checked(R.id.recycling_compiled_factory)).isTrue();
        assertThat(strip.getAdapter().usesCompiledFactory()).isTrue();
        final View card = strip.getChildAt(0);
        final TextView dayLabel = card.findViewById(R.id.recycling_day);
        final TextView label = card.findViewById(R.id.recycling_label);
        assertThat(dayLabel.getLayout()).isNotNull();
        assertThat(label.getLayout()).isNotNull();
        assertThat(image(card).getHeight()).isGreaterThanOrEqualTo(64);
        assertThat(dayLabel.getHeight()).isGreaterThanOrEqualTo(dayLabel.getLayout().getHeight());
        assertThat(label.getHeight()).isGreaterThanOrEqualTo(label.getLayout().getHeight());
        assertThat(label.getBottom()).isLessThanOrEqualTo(strip.getHeight());
        assertThat(strip.canScrollHorizontally(1)).isTrue();
        assertThat(mController.get().findViewById(R.id.recycling_page).canScrollVertically(1))
                .isTrue();
    }

    @Test
    public void preparationKeySkipsCollapsedMeasureSpecsAndPreparesVisibleOrUnspecifiedSpecs() {
        final RecyclingActivity.Tides adapter = charts().getAdapter();
        final int zeroExact = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.EXACTLY);
        final int positiveExact = View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY);
        final int zeroAtMost = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.AT_MOST);
        final int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);

        assertThat(adapter.getItemPreparationKey(0, zeroExact, positiveExact)).isNull();
        assertThat(adapter.getItemPreparationKey(0, positiveExact, zeroExact)).isNull();
        assertThat(adapter.getItemPreparationKey(0, zeroExact, zeroExact)).isNull();
        assertThat(adapter.getItemPreparationKey(0, positiveExact, positiveExact)).isEqualTo(1);
        assertThat(adapter.getItemPreparationKey(0, unspecified, unspecified)).isEqualTo(1);
        assertThat(adapter.getItemPreparationKey(0, zeroAtMost, positiveExact)).isEqualTo(1);
    }

    private static TideCard assertCompiledMatchesInflatedCard(
            final RecyclingActivity screen, final ListView<RecyclingActivity.Tides> strip) {
        final TypedViewFactory singletonFactory = RecyclingCardFactory.INSTANCE;
        final LayoutInflater inflater = LayoutInflater.from(screen);
        final TideCard inflated =
                (TideCard) inflater.inflate(R.layout.recycling_card, strip, false);
        final View compiledView = singletonFactory.createView(screen, strip, 0);
        assertThat(compiledView).isInstanceOf(TideCard.class);
        final TideCard compiled = (TideCard) compiledView;

        final Bitmap tideChart = (Bitmap) strip.getAdapter().prepareItem(6);
        assertThat(tideChart).isNotNull();
        inflated.show(7, tideChart, 3);
        compiled.show(7, tideChart, 3);

        assertThat(compiled.getClass()).isEqualTo(TideCard.class);
        assertThat(inflated.getClass()).isEqualTo(TideCard.class);
        assertThat(compiled.getId()).isEqualTo(inflated.getId());
        assertSameLayoutParams(compiled, inflated);
        assertThat(compiled.getOrientation()).isEqualTo(LinearLayout.VERTICAL);
        assertThat(compiled.getOrientation()).isEqualTo(inflated.getOrientation());
        assertSamePaddings(compiled, inflated);
        assertThat(compiled.getImportantForAccessibility())
                .isEqualTo(inflated.getImportantForAccessibility());
        assertThat(compiled.getBackground()).isNotNull();
        assertThat(inflated.getBackground()).isNotNull();

        assertThat(compiled.getChildCount()).isEqualTo(3);
        assertThat(inflated.getChildCount()).isEqualTo(3);

        final View inflatedDayView = inflated.getChildAt(0);
        final View compiledDayView = compiled.getChildAt(0);
        assertThat(compiledDayView.getClass()).isEqualTo(TextView.class);
        assertThat(compiledDayView.getClass()).isEqualTo(inflatedDayView.getClass());
        assertThat(compiledDayView.getId()).isEqualTo(R.id.recycling_day);
        assertThat(compiledDayView.getId()).isEqualTo(inflatedDayView.getId());
        assertSameLayoutParams(compiledDayView, inflatedDayView);
        assertSamePaddings(compiledDayView, inflatedDayView);
        assertSameTextViewStyle((TextView) compiledDayView, (TextView) inflatedDayView);

        final View inflatedChartView = inflated.getChildAt(1);
        final View compiledChartView = compiled.getChildAt(1);
        assertThat(compiledChartView.getClass()).isEqualTo(ImageView.class);
        assertThat(compiledChartView.getClass()).isEqualTo(inflatedChartView.getClass());
        assertThat(compiledChartView.getId()).isEqualTo(R.id.recycling_chart);
        assertThat(compiledChartView.getId()).isEqualTo(inflatedChartView.getId());
        assertSameLayoutParams(compiledChartView, inflatedChartView);
        assertThat(compiledChartView.getLayoutParams())
                .isInstanceOf(LinearLayout.LayoutParams.class);
        final LinearLayout.LayoutParams chartMargins =
                (LinearLayout.LayoutParams) compiledChartView.getLayoutParams();
        assertThat(chartMargins.topMargin).isPositive();
        assertThat(chartMargins.bottomMargin).isPositive();
        assertSamePaddings(compiledChartView, inflatedChartView);
        final ImageView compiledChart = (ImageView) compiledChartView;
        final ImageView inflatedChart = (ImageView) inflatedChartView;
        assertThat(compiledChart.getScaleType()).isEqualTo(ImageView.ScaleType.FIT_XY);
        assertThat(compiledChart.getScaleType()).isEqualTo(inflatedChart.getScaleType());
        assertThat(compiledChart.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        assertThat(compiledChart.getImportantForAccessibility())
                .isEqualTo(inflatedChart.getImportantForAccessibility());

        final View inflatedLabelView = inflated.getChildAt(2);
        final View compiledLabelView = compiled.getChildAt(2);
        assertThat(compiledLabelView.getClass()).isEqualTo(TextView.class);
        assertThat(compiledLabelView.getClass()).isEqualTo(inflatedLabelView.getClass());
        assertThat(compiledLabelView.getId()).isEqualTo(R.id.recycling_label);
        assertThat(compiledLabelView.getId()).isEqualTo(inflatedLabelView.getId());
        assertSameLayoutParams(compiledLabelView, inflatedLabelView);
        assertSamePaddings(compiledLabelView, inflatedLabelView);
        assertSameTextViewStyle((TextView) compiledLabelView, (TextView) inflatedLabelView);

        final int layoutDirection = screen.getResources().getConfiguration().getLayoutDirection();
        inflated.setLayoutDirection(layoutDirection);
        compiled.setLayoutDirection(layoutDirection);

        final int cardWidth = inflated.getLayoutParams().width;
        assertThat(cardWidth).isPositive();
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST);

        inflated.measure(widthSpec, heightSpec);
        compiled.measure(widthSpec, heightSpec);
        assertThat(compiled.getMeasuredWidth()).isEqualTo(inflated.getMeasuredWidth());
        assertThat(compiled.getMeasuredHeight()).isEqualTo(inflated.getMeasuredHeight());
        assertThat(inflated.getMeasuredWidth()).isEqualTo(cardWidth);
        assertThat(inflated.getMeasuredHeight()).isPositive();

        inflated.layout(0, 0, inflated.getMeasuredWidth(), inflated.getMeasuredHeight());
        compiled.layout(0, 0, compiled.getMeasuredWidth(), compiled.getMeasuredHeight());
        assertThat(compiled.getLayoutDirection()).isEqualTo(inflated.getLayoutDirection());
        for (int index = 0; index < inflated.getChildCount(); index++) {
            final View compiledChild = compiled.getChildAt(index);
            final View inflatedChild = inflated.getChildAt(index);
            assertThat(compiledChild.getLayoutDirection())
                    .isEqualTo(inflatedChild.getLayoutDirection());
            assertThat(compiledChild.getLeft()).isEqualTo(inflatedChild.getLeft());
            assertThat(compiledChild.getTop()).isEqualTo(inflatedChild.getTop());
            assertThat(compiledChild.getRight()).isEqualTo(inflatedChild.getRight());
            assertThat(compiledChild.getBottom()).isEqualTo(inflatedChild.getBottom());
        }

        final Bitmap inflatedBitmap = drawToBitmap(inflated);
        final Bitmap compiledBitmap = drawToBitmap(compiled);
        assertThat(hasNonBlankPixels(inflatedBitmap)).isTrue();
        assertThat(compiledBitmap.sameAs(inflatedBitmap)).isTrue();
        return compiled;
    }

    private static void assertSameLayoutParams(final View compiled, final View inflated) {
        final ViewGroup.LayoutParams compiledLp = compiled.getLayoutParams();
        final ViewGroup.LayoutParams inflatedLp = inflated.getLayoutParams();
        assertThat(compiledLp).isNotNull();
        assertThat(inflatedLp).isNotNull();
        assertThat(compiledLp.getClass()).isEqualTo(inflatedLp.getClass());
        assertThat(compiledLp.width).isEqualTo(inflatedLp.width);
        assertThat(compiledLp.height).isEqualTo(inflatedLp.height);
        if (inflatedLp instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams compiledMargins =
                    (ViewGroup.MarginLayoutParams) compiledLp;
            final ViewGroup.MarginLayoutParams inflatedMargins =
                    (ViewGroup.MarginLayoutParams) inflatedLp;
            assertThat(compiledMargins.leftMargin).isEqualTo(inflatedMargins.leftMargin);
            assertThat(compiledMargins.topMargin).isEqualTo(inflatedMargins.topMargin);
            assertThat(compiledMargins.rightMargin).isEqualTo(inflatedMargins.rightMargin);
            assertThat(compiledMargins.bottomMargin).isEqualTo(inflatedMargins.bottomMargin);
        }
    }

    private static void assertSamePaddings(final View compiled, final View inflated) {
        assertThat(compiled.getPaddingLeft()).isEqualTo(inflated.getPaddingLeft());
        assertThat(compiled.getPaddingTop()).isEqualTo(inflated.getPaddingTop());
        assertThat(compiled.getPaddingRight()).isEqualTo(inflated.getPaddingRight());
        assertThat(compiled.getPaddingBottom()).isEqualTo(inflated.getPaddingBottom());
    }

    private static void assertSameTextViewStyle(final TextView compiled, final TextView inflated) {
        assertThat(compiled.getImportantForAccessibility())
                .isEqualTo(inflated.getImportantForAccessibility());
        assertThat(compiled.getTextSize()).isEqualTo(inflated.getTextSize());
        assertThat(compiled.getCurrentTextColor()).isEqualTo(inflated.getCurrentTextColor());
        assertThat(compiled.getHintTextColors()).isNotNull();
        assertThat(inflated.getHintTextColors()).isNotNull();
        assertThat(compiled.getHintTextColors().getDefaultColor())
                .isEqualTo(inflated.getHintTextColors().getDefaultColor());
        assertThat(compiled.getLinkTextColors()).isNotNull();
        assertThat(inflated.getLinkTextColors()).isNotNull();
        assertThat(compiled.getLinkTextColors().getDefaultColor())
                .isEqualTo(inflated.getLinkTextColors().getDefaultColor());
        assertThat(compiled.getHighlightColor()).isEqualTo(inflated.getHighlightColor());
        assertThat(compiled.getTypeface()).isEqualTo(inflated.getTypeface());
        assertThat(compiled.getText().toString()).isEqualTo(inflated.getText().toString());
    }

    private static Bitmap drawToBitmap(final View view) {
        final Bitmap bitmap =
                Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(bitmap);
        view.draw(canvas);
        return bitmap;
    }

    private static boolean hasNonBlankPixels(final Bitmap bitmap) {
        int first = 0;
        boolean sawNonZero = false;
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth(); x++) {
                final int pixel = bitmap.getPixel(x, y);
                if (pixel != 0) {
                    if (!sawNonZero) {
                        first = pixel;
                        sawNonZero = true;
                    } else if (pixel != first) {
                        return true;
                    }
                }
            }
        }
        return false;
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

    private String compiledFactoryStatus() {
        return mController
                .get()
                .<TextView>findViewById(R.id.recycling_compiled_factory_status)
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
