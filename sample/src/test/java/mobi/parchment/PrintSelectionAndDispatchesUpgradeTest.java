// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.ActionBar;
import android.graphics.Rect;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Duration;
import java.util.List;
import mobi.parchment.adpf.AdpfWorkloadHintSink;
import mobi.parchment.generated.DispatchReportFactory;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.DragRangeSelectController;
import mobi.parchment.widget.adapterview.FoldHingeBounds;
import mobi.parchment.widget.adapterview.GridPinchZoomController;
import mobi.parchment.widget.adapterview.PrependAnchorPolicy;
import mobi.parchment.widget.adapterview.gridview.GridView;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.fakes.RoboMenuItem;
import org.robolectric.shadows.ShadowPausedLooper;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "en-rUS-w360dp-h720dp-mdpi")
public final class PrintSelectionAndDispatchesUpgradeTest {

    @Test
    public void printSelectionPinchZoomChangesColumnsRestoresAcrossRecreationAndInstallsA11y() {
        final ActivityController<PrintSelectionActivity> screen =
                Robolectric.buildActivity(PrintSelectionActivity.class).setup();
        try {
            idleMain();
            final PrintSelectionActivity activity = screen.get();
            final GridView<?> grid = activity.findViewById(R.id.parchment_view);
            final GridPinchZoomController zoom = activity.pinchZoomController();
            assertThat(zoom).isNotNull();
            assertThat(grid.getHapticDetentConfig()).isNotNull();
            assertThat(grid.getHapticDetentConfig().isEnabled()).isTrue();
            assertThat(grid.isTouchPredictionEnabled()).isTrue();
            assertThat(grid.getResolvedLaneCount()).isEqualTo(2);

            final AccessibilityNodeInfo info = grid.createAccessibilityNodeInfo();
            final List<AccessibilityNodeInfo.AccessibilityAction> actions = info.getActionList();
            boolean hasZoomOutAction = false;
            for (int index = 0; index < actions.size(); index++) {
                if (actions.get(index).getId() == zoom.getZoomOutActionId()) {
                    hasZoomOutAction = true;
                    break;
                }
            }
            assertThat(hasZoomOutAction).isTrue();

            assertThat(
                            activity.onOptionsItemSelected(
                                    new RoboMenuItem(R.id.print_selection_zoom_out)))
                    .isTrue();
            idleMain();
            assertThat(zoom.getCurrentColumnCount()).isEqualTo(3);
            assertThat(grid.getResolvedLaneCount()).isEqualTo(3);
            assertThat(grid.getContentDescription().toString())
                    .contains("Zoom tier 3 of 4")
                    .contains("lanes: 3")
                    .contains("focus #")
                    .contains("id ");

            assertThat(
                            activity.onOptionsItemSelected(
                                    new RoboMenuItem(R.id.print_selection_zoom_out)))
                    .isTrue();
            idleMain();
            assertThat(zoom.getCurrentColumnCount()).isEqualTo(4);
            assertThat(grid.getResolvedLaneCount()).isEqualTo(4);

            screen.recreate();
            idleMain();

            final PrintSelectionActivity restored = screen.get();
            final GridView<?> restoredGrid = restored.findViewById(R.id.parchment_view);
            assertThat(restored.pinchZoomController().getCurrentColumnCount()).isEqualTo(4);
            assertThat(restoredGrid.getResolvedLaneCount()).isEqualTo(4);

            assertThat(
                            restored.onOptionsItemSelected(
                                    new RoboMenuItem(R.id.print_selection_zoom_in)))
                    .isTrue();
            idleMain();
            assertThat(restored.pinchZoomController().getCurrentColumnCount()).isEqualTo(3);
            assertThat(restoredGrid.getResolvedLaneCount()).isEqualTo(3);

            final TextView status = restored.findViewById(R.id.print_selection_status);
            assertThat(status.getText().toString())
                    .isEqualTo("Selected 0 of " + CoastAdapter.itemCount());
        } finally {
            screen.close();
        }
    }

    @Test
    public void printSelectionOptInLassoTogglesSelectsRangePersistsAndTearsDownCleanly() {
        final ActivityController<PrintSelectionActivity> screen =
                Robolectric.buildActivity(PrintSelectionActivity.class).setup();
        try {
            idleMain();
            final PrintSelectionActivity activity = screen.get();
            final GridView<?> grid = activity.findViewById(R.id.parchment_view);
            assertThat(activity.isLassoEnabled()).isFalse();
            assertThat(activity.dragRangeSelectController()).isNull();

            assertThat(activity.onOptionsItemSelected(new RoboMenuItem(R.id.print_selection_lasso)))
                    .isTrue();
            assertThat(activity.isLassoEnabled()).isTrue();
            final DragRangeSelectController lasso = activity.dragRangeSelectController();
            assertThat(lasso).isNotNull();

            lasso.startSelection(1);
            lasso.updateSelection(4);
            lasso.endSelection();
            assertThat(grid.getCheckedItemIds()).containsExactly(1, 2, 3, 4);
            final TextView status = activity.findViewById(R.id.print_selection_status);
            assertThat(status.getText().toString())
                    .isEqualTo("Selected 4 of " + CoastAdapter.itemCount());
            assertThat(status.getContentDescription().toString())
                    .isEqualTo("Selected 4 of " + CoastAdapter.itemCount() + " · range 2–5");

            screen.recreate();
            idleMain();

            final PrintSelectionActivity restored = screen.get();
            assertThat(restored.isLassoEnabled()).isTrue();
            assertThat(restored.dragRangeSelectController()).isNotNull();

            assertThat(restored.onOptionsItemSelected(new RoboMenuItem(R.id.print_selection_lasso)))
                    .isTrue();
            assertThat(restored.isLassoEnabled()).isFalse();
            assertThat(restored.dragRangeSelectController()).isNull();
        } finally {
            screen.close();
        }
    }

    @Test
    public void printSelectionBookHingeSplitsColumnsAcrossCenterAndClearsWhenDisabled() {
        final ActivityController<PrintSelectionActivity> screen =
                Robolectric.buildActivity(PrintSelectionActivity.class).setup();
        try {
            idleMain();
            final PrintSelectionActivity activity = screen.get();
            final GridView<?> grid = activity.findViewById(R.id.parchment_view);
            assertThat(activity.isHingeEnabled()).isFalse();

            assertThat(activity.onOptionsItemSelected(new RoboMenuItem(R.id.print_selection_hinge)))
                    .isTrue();
            idleMain();

            assertThat(activity.isHingeEnabled()).isTrue();
            final FoldHingeBounds hinge = grid.getFoldHingeBounds();
            assertThat(hinge).isNotNull();
            assertThat(hinge.isEmpty()).isFalse();
            assertThat(hinge.isVerticalHinge()).isTrue();
            assertThat(hinge.isSeparating()).isTrue();
            assertThat(grid.getChildAt(0).getRight())
                    .isLessThanOrEqualTo(hinge.getHingeRect().left);
            assertThat(grid.getChildAt(1).getLeft())
                    .isGreaterThanOrEqualTo(hinge.getHingeRect().right);

            screen.recreate();
            idleMain();

            final PrintSelectionActivity restored = screen.get();
            final GridView<?> restoredGrid = restored.findViewById(R.id.parchment_view);
            assertThat(restored.isHingeEnabled()).isTrue();
            assertThat(restoredGrid.getFoldHingeBounds()).isNotNull();
            assertThat(restoredGrid.getFoldHingeBounds().isSeparating()).isTrue();

            assertThat(restored.onOptionsItemSelected(new RoboMenuItem(R.id.print_selection_hinge)))
                    .isTrue();
            idleMain();

            assertThat(restored.isHingeEnabled()).isFalse();
            assertThat(restoredGrid.getFoldHingeBounds()).isEqualTo(FoldHingeBounds.NONE);
        } finally {
            screen.close();
        }
    }

    @Test
    public void printSelectionAdpfSinkDetachesAndClosesOnDestroy() {
        final ActivityController<PrintSelectionActivity> screen =
                Robolectric.buildActivity(PrintSelectionActivity.class).setup();
        idleMain();
        final PrintSelectionActivity activity = screen.get();
        final GridView<?> grid = activity.findViewById(R.id.parchment_view);
        final AdpfWorkloadHintSink sink = activity.adpfSink();
        assertThat(sink).isNotNull();
        assertThat(grid.getWorkloadHintSink()).isSameAs(sink);

        screen.pause().stop().destroy();

        assertThat(grid.getWorkloadHintSink()).isNull();
        assertThat(activity.adpfSink()).isNull();
        assertThat(sink.isActive()).isFalse();
    }

    @Test
    public void dispatchReportFactoryMatchesInflatedDispatchReportLayout() {
        final ActivityController<DispatchesActivity> screen =
                Robolectric.buildActivity(DispatchesActivity.class).setup();
        try {
            awaitDispatches(screen, 21, 40);
            final DispatchesActivity activity = screen.get();
            final ListView<?> list = activity.findViewById(R.id.parchment_view);

            final View inflated =
                    LayoutInflater.from(activity).inflate(R.layout.dispatch_report, list, false);
            final View compiled = DispatchReportFactory.INSTANCE.createView(activity, list, 0);

            assertTreeParity(compiled, inflated);
            assertThat(compiled.<CoastImage>findViewById(R.id.dispatches_photo).getScaleType())
                    .isEqualTo(ImageView.ScaleType.MATRIX)
                    .isEqualTo(
                            inflated.<CoastImage>findViewById(R.id.dispatches_photo)
                                    .getScaleType());

            final int widthSpec = View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY);
            final int heightSpec =
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            inflated.measure(widthSpec, heightSpec);
            compiled.measure(widthSpec, heightSpec);
            assertThat(compiled.getMeasuredWidth()).isEqualTo(inflated.getMeasuredWidth());
            assertThat(compiled.getMeasuredHeight()).isEqualTo(inflated.getMeasuredHeight());

            final View detached = DispatchReportFactory.INSTANCE.createView(activity, null, 0);
            assertThat(detached).isInstanceOf(LinearLayout.class);
        } finally {
            screen.close();
        }
    }

    @Test
    public void dispatchesPrependAnchorPolicyTogglesPersistsAndNotifiesZeroDriftPrepend() {
        final ActivityController<DispatchesActivity> screen =
                Robolectric.buildActivity(DispatchesActivity.class).setup();
        try {
            ListView<?> list = awaitDispatches(screen, 21, 40);
            final DispatchesActivity activity = screen.get();
            assertThat(activity.findViewById(R.id.dispatches_tv_anchor).isShown()).isFalse();
            assertThat(list.getPrependAnchorPolicy())
                    .isEqualTo(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
            assertThat(list.isTouchPredictionEnabled()).isTrue();

            list.scrollToPositionWithOffset(0, 0);
            idleMain();
            final String anchoredTitle = stationTitle(list.getChildAt(0));
            final int anchoredEdge = list.getViewportState().getFirstVisibleEdgePixels();
            assertThat(anchoredTitle).isEqualTo("021 · Signal Point");
            assertThat(anchoredEdge).isZero();

            activity.findViewById(R.id.dispatches_older).performClick();
            list = awaitDispatches(screen, 11, 40);

            assertThat(stationTitle(list.getChildAt(0))).isEqualTo(anchoredTitle);
            assertThat(list.getViewportState().getFirstVisibleEdgePixels()).isEqualTo(anchoredEdge);
            assertThat(activity.lastPrependedCount()).isEqualTo(10);
            assertThat(activity.lastFirstNewPosition()).isZero();
            final ActionBar bar = activity.getActionBar();
            assertThat(bar).isNotNull();
            assertThat(bar.getSubtitle().toString()).isEqualTo("Prepended +10 above");
            assertThat(activity.findViewById(R.id.dispatches_tv_prepended).isShown()).isFalse();

            assertThat(
                            activity.onOptionsItemSelected(
                                    new RoboMenuItem(R.id.dispatches_anchor_mode)))
                    .isTrue();
            assertThat(list.getPrependAnchorPolicy())
                    .isEqualTo(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);

            screen.recreate();
            list = awaitDispatches(screen, 11, 40);
            final DispatchesActivity restored = screen.get();
            assertThat(list.getPrependAnchorPolicy())
                    .isEqualTo(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);

            list.scrollToPositionWithOffset(0, 0);
            idleMain();
            assertThat(stationTitle(list.getChildAt(0))).isEqualTo("011 · Signal Point");

            restored.findViewById(R.id.dispatches_older).performClick();
            list = awaitDispatches(screen, 1, 40);
            assertThat(list.getFirstVisiblePosition()).isZero();
            assertThat(stationTitle(list.getChildAt(0))).isEqualTo("001 · Signal Point");

            assertThat(
                            restored.onOptionsItemSelected(
                                    new RoboMenuItem(R.id.dispatches_anchor_mode)))
                    .isTrue();
            assertThat(list.getPrependAnchorPolicy())
                    .isEqualTo(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        } finally {
            screen.close();
        }
    }

    @Test
    @Config(qualifiers = "en-rUS-w960dp-h540dp-land-television-xhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void tvDispatchesDpadToggleAndPrependCountSurviveRecreationAtDoubleFontScale() {
        RuntimeEnvironment.setFontScale(2f);
        try (final ActivityController<DispatchesActivity> screen =
                Robolectric.buildActivity(DispatchesActivity.class).setup()) {
            final ListView<?> list = awaitDispatches(screen, 21, 40);
            final DispatchesActivity activity = screen.get();
            final View older = activity.findViewById(R.id.dispatches_older);
            assertThat(older.requestFocusFromTouch()).isTrue();
            pressCenter(activity);
            awaitDispatches(screen, 11, 40);
            assertTvPrependCount(activity);
            focusAndToggleAnchor(activity, R.string.dispatches_anchor_pin_top);
            assertThat(list.getPrependAnchorPolicy())
                    .isEqualTo(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);

            screen.recreate();
            final ListView<?> restored = awaitDispatches(screen, 11, 40);
            assertThat(restored.getPrependAnchorPolicy())
                    .isEqualTo(PrependAnchorPolicy.PIN_TOP_IF_AT_TOP);
            assertTvPrependCount(screen.get());
            focusAndToggleAnchor(screen.get(), R.string.dispatches_anchor_maintain);
            assertThat(restored.getPrependAnchorPolicy())
                    .isEqualTo(PrependAnchorPolicy.MAINTAIN_VIEWPORT_ANCHOR);
        }
    }

    private static void focusAndToggleAnchor(final DispatchesActivity activity, final int action) {
        final View older = activity.findViewById(R.id.dispatches_older);
        assertThat(older.requestFocusFromTouch()).isTrue();
        final TextView anchor = activity.findViewById(R.id.dispatches_tv_anchor);
        final View next = older.focusSearch(View.FOCUS_LEFT);
        assertThat(next).isSameAs(anchor);
        assertThat(next.requestFocus(View.FOCUS_LEFT)).isTrue();
        assertThat(anchor.getText().toString()).isEqualTo(activity.getString(action));
        assertFullyVisible(anchor);
        pressCenter(activity);
    }

    private static void pressCenter(final DispatchesActivity activity) {
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        activity.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        idleMain();
    }

    private static void assertTvPrependCount(final DispatchesActivity activity) {
        final TextView count = activity.findViewById(R.id.dispatches_tv_prepended);
        assertThat(count.getText().toString()).isEqualTo("Prepended +10 above");
        assertFullyVisible(count);
    }

    private static void assertFullyVisible(final TextView view) {
        final Rect visible = new Rect();
        assertThat(view.getLocalVisibleRect(visible)).isTrue();
        assertThat(visible).isEqualTo(new Rect(0, 0, view.getWidth(), view.getHeight()));
        assertThat(view.getLayout().getLineEnd(view.getLineCount() - 1)).isEqualTo(view.length());
        assertThat(view.getHeight()).isGreaterThanOrEqualTo(view.getLayout().getHeight());
    }

    @Test
    public void dispatchesAdpfSinkDetachesAndClosesOnDestroy() {
        final ActivityController<DispatchesActivity> screen =
                Robolectric.buildActivity(DispatchesActivity.class).setup();
        final ListView<?> list = awaitDispatches(screen, 21, 40);
        final DispatchesActivity activity = screen.get();
        final AdpfWorkloadHintSink sink = activity.adpfSink();
        assertThat(sink).isNotNull();
        assertThat(list.getWorkloadHintSink()).isSameAs(sink);

        screen.pause().stop().destroy();

        assertThat(list.getWorkloadHintSink()).isNull();
        assertThat(activity.adpfSink()).isNull();
        assertThat(sink.isActive()).isFalse();
    }

    private static ListView<?> awaitDispatches(
            final ActivityController<DispatchesActivity> screen, final int first, final int last) {
        final ListView<?> list = screen.get().findViewById(R.id.parchment_view);
        final int expectedCount = last - first + 1;
        final ShadowPausedLooper main = (ShadowPausedLooper) shadowOf(Looper.getMainLooper());
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        main.idle();
        while (list.getCount() != expectedCount && System.nanoTime() < deadline) {
            main.poll(20);
            main.idle();
        }
        idleMain();
        assertThat(list.getCount()).isEqualTo(expectedCount);
        final TextView status = screen.get().findViewById(R.id.dispatches_status);
        assertThat(status.getText().toString()).isEqualTo("Reports " + first + "–" + last);
        return list;
    }

    private static String stationTitle(final View row) {
        return row.<TextView>findViewById(R.id.dispatches_station).getText().toString();
    }

    private static void idleMain() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    }

    private static void assertTreeParity(final View compiled, final View inflated) {
        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        assertThat(compiled.getId()).isEqualTo(inflated.getId());
        assertThat(compiled.getPaddingLeft()).isEqualTo(inflated.getPaddingLeft());
        assertThat(compiled.getPaddingTop()).isEqualTo(inflated.getPaddingTop());
        assertThat(compiled.getPaddingRight()).isEqualTo(inflated.getPaddingRight());
        assertThat(compiled.getPaddingBottom()).isEqualTo(inflated.getPaddingBottom());
        if (compiled instanceof TextView) {
            final TextView compiledText = (TextView) compiled;
            final TextView inflatedText = (TextView) inflated;
            assertThat(compiledText.getTextSize()).isEqualTo(inflatedText.getTextSize());
            assertThat(compiledText.getCurrentTextColor())
                    .isEqualTo(inflatedText.getCurrentTextColor());
        }
        if (compiled instanceof ViewGroup) {
            final ViewGroup compiledGroup = (ViewGroup) compiled;
            final ViewGroup inflatedGroup = (ViewGroup) inflated;
            assertThat(compiledGroup.getChildCount()).isEqualTo(inflatedGroup.getChildCount());
            for (int index = 0; index < compiledGroup.getChildCount(); index++) {
                assertTreeParity(compiledGroup.getChildAt(index), inflatedGroup.getChildAt(index));
            }
        }
    }
}
