// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.PlaygroundXml;
import mobi.parchment.playground.Preset;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
public class DemoScrollToTest {

    private static final int FIRST_POSITION = 0;
    private static final int A_LATER_POSITION = 5;
    private static final int NOT_DRAWN = Integer.MIN_VALUE;
    private static final String NO_POSITION = "";

    @Test
    public void theAnimatedGoActionShowsTheRequestedPrintsOwnCompletion() {
        final DemoActivity activity = demo(Preset.viewPager);
        openScrollTo(activity);
        scrollTo(ShadowDialog.getLatestDialog(), "6");
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4));
        final java.util.ArrayList<View> results = new java.util.ArrayList<>();
        activity.getWindow()
                .getDecorView()
                .findViewsWithText(results, "Reached print 6", View.FIND_VIEWS_WITH_TEXT);
        assertThat(results).hasSize(1);
        openScrollTo(activity);
        scrollTo(ShadowDialog.getLatestDialog(), "12");
        parchmentView(activity).stopScroll();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(4));
        results.clear();
        activity.getWindow()
                .getDecorView()
                .findViewsWithText(
                        results, "Interrupted before print 12", View.FIND_VIEWS_WITH_TEXT);
        assertThat(results).hasSize(1);
    }

    @Test
    public void justifiedPrintsDisplaysTheActualNextDecodeTargetAndItsNewRequestAfterScroll() {
        final DemoActivity activity = demo(Preset.justifiedPrints);
        final AbstractAdapterView<?, ?> host = parchmentView(activity);
        final TextView readout = activity.findViewById(R.id.demo_visible_range);
        idleMainLooper();
        final String initial = readout.getText().toString();
        assertThat(initial).matches("Next print [0-9]+ · [0-9]+ × [0-9]+ px");
        host.scrollByPixels(host.getHeight());
        idleMainLooper();
        assertThat(readout.getText().toString()).startsWith("Next print ").isNotEqualTo(initial);
    }

    @Test
    public void pausingTheViewportReadoutKeepsTheMotionReadoutLive() {
        final DemoActivity activity = demo(Preset.scrollListener);
        final AbstractAdapterView<?, ?> gallery = parchmentView(activity);
        final TextView range = activity.findViewById(R.id.demo_visible_range);
        final TextView motion = activity.findViewById(R.id.demo_motion);
        final TextView toggle = activity.findViewById(R.id.demo_edit_chapter);
        idleMainLooper();
        assertThat(toggle.getText().toString()).isEqualTo("Pause visible range");
        final String firstRange = range.getText().toString();
        assertThat(firstRange).startsWith("Visible prints 0");
        toggle.performClick();
        assertThat(toggle.getText().toString()).isEqualTo("Resume visible range");
        assertThat(gallery.scrollByPixels(gallery.getWidth())).isPositive();
        idleMainLooper();
        assertThat(motion.getText().toString()).doesNotContain("Total 0 px");
        assertThat(range.getText().toString()).isEqualTo(firstRange);
        toggle.performClick();
        idleMainLooper();
        assertThat(range.getText().toString())
                .startsWith("Visible prints ")
                .isNotEqualTo(firstRange);
    }

    @Test
    public void centerSnapSwitchesToTheQuarterReadingLineAndRestoresItAfterRecreation() {
        final ActivityController<DemoActivity> controller = controller(Preset.snapping);
        showReadingLine(controller.get(), false);
        controller.get().findViewById(R.id.demo_edit_chapter).performClick();
        showReadingLine(controller.get(), true);
        controller.recreate();
        showReadingLine(controller.get(), true);
        controller.get().findViewById(R.id.demo_edit_chapter).performClick();
        showReadingLine(controller.get(), false);
    }

    private static void showReadingLine(final DemoActivity activity, final boolean quarter) {
        final android.widget.Button button = activity.findViewById(R.id.demo_edit_chapter);
        assertThat(button.getText().toString())
                .isEqualTo(
                        activity.getString(
                                quarter ? R.string.snap_use_center : R.string.snap_use_quarter));
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(activity);
        view.setSelection(6);
        layoutAtCurrentSize(view);
        final int viewWidth = view.getWidth();
        final View tile = view.getSelectedView();
        final int padded = viewWidth - view.getPaddingLeft() - view.getPaddingRight();
        assertThat(tile.getLeft())
                .isEqualTo(
                        view.getPaddingLeft()
                                + (int) ((quarter ? .25 : .5) * padded - .5 * tile.getWidth()));
    }

    private static void layoutAtCurrentSize(final View view) {
        final int viewWidth = view.getWidth();
        final int viewHeight = view.getHeight();
        final int width = View.MeasureSpec.makeMeasureSpec(viewWidth, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(viewHeight, View.MeasureSpec.EXACTLY);
        view.forceLayout();
        view.measure(width, height);
        view.layout(0, 0, viewWidth, viewHeight);
    }

    @Test
    public void circularPrintsCenterTheRealLastAndFirstCardsAndOfferTheirXml() {
        final DemoActivity activity = demo(Preset.circularScroll);
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(activity);
        final int count = view.getAdapter().getCount();
        for (final int requested : new int[] {count - 1, count}) {
            view.setSelection(requested);
            layoutAtCurrentSize(view);
            assertThat(view.getSelectedItemPosition()).isEqualTo(requested % count);
            final View card = view.getSelectedView();
            assertThat(card).isNotNull();
            final int available = view.getWidth() - view.getPaddingLeft() - view.getPaddingRight();
            assertThat(card.getLeft())
                    .isEqualTo(view.getPaddingLeft() + (available - card.getWidth()) / 2);
        }
        assertThat(
                        mobi.parchment.playground.PlaygroundXml.of(
                                Preset.circularScroll.getOptions(),
                                activity.getResources(),
                                Preset.circularScroll))
                .contains("parchment:parchment_alignCircularItems=\"true\"");
    }

    @Test
    public void masonryCountsTheSameCoastalPrintOnlyOnceAfterSustainedVisibility() {
        final ActivityController<DemoActivity> controller = controller(Preset.masonryPrints);
        final DemoActivity activity = controller.get();
        final AbstractAdapterView<?, ?> host = parchmentView(activity);
        final TextView readout = activity.findViewById(R.id.demo_motion);
        final Object attachment =
                org.robolectric.util.ReflectionHelpers.getField(host, "mAttachInfo");
        org.robolectric.util.ReflectionHelpers.setField(
                attachment, "mWindowVisibility", View.VISIBLE);
        host.requestLayout();
        idleMainLooper();
        assertThat(readout.getText().toString()).isEqualTo("Viewed 0 prints · 0 in view");
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(750));
        final int initialVisible = currentPrints(readout);
        assertThat(initialVisible).isPositive();
        final String initial = viewedPrints(readout);
        host.smoothScrollToPosition(12);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400));
        assertThat(currentPrints(readout)).isLessThan(initialVisible);
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(750));
        final String later = viewedPrints(readout);
        assertThat(later).isNotEqualTo(initial);
        assertThat(currentPrints(readout)).isPositive();
        host.smoothScrollToPosition(0);
        idleMainLooper();
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(750));
        assertThat(viewedPrints(readout)).isEqualTo(later);
        controller.recreate();
        final TextView restored = controller.get().findViewById(R.id.demo_motion);
        assertThat(viewedPrints(restored)).isEqualTo(later);
        assertThat(currentPrints(restored)).isZero();
    }

    private static String viewedPrints(final TextView readout) {
        final String status = readout.getText().toString();
        return status.substring(0, status.indexOf(" · "));
    }

    private static int currentPrints(final TextView readout) {
        final String status = readout.getText().toString();
        return Integer.parseInt(
                status.substring(status.indexOf(" · ") + 3, status.indexOf(" in view")));
    }

    @Test
    public void theScrollToAction_opensADialogOfferingTheLastPosition() {
        final DemoActivity activity = demo(Preset.listView);

        openScrollTo(activity);

        final Dialog dialog = ShadowDialog.getLatestDialog();
        assertThat(dialog.isShowing()).isTrue();
        assertThat(offeredPosition(dialog)).isEqualTo(Integer.toString(lastPosition(activity)));
    }

    @Test
    public void scrollingToAPosition_bringsThatCellToTheSnapPosition() {
        final DemoActivity activity = demo(Preset.listView);
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(activity);
        assertThat(startOf(view, A_LATER_POSITION)).isEqualTo(NOT_DRAWN);

        openScrollTo(activity);
        scrollTo(ShadowDialog.getLatestDialog(), Integer.toString(A_LATER_POSITION));
        idleMainLooper();

        assertThat(startOf(view, A_LATER_POSITION)).isEqualTo(view.getPaddingLeft());
    }

    @Test
    public void revealingALaterPrintSkipsAnimationAndPreservesSelection() {
        final DemoActivity activity = demo(Preset.listView);
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(activity);
        final int selected = view.getSelectedItemPosition();
        openScrollTo(activity);
        final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        final EditText input = dialog.findViewById(R.id.demo_scroll_to_position);
        input.setText(Integer.toString(A_LATER_POSITION));
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
        view.forceLayout();
        final int width =
                View.MeasureSpec.makeMeasureSpec(view.getWidth(), View.MeasureSpec.EXACTLY);
        final int height =
                View.MeasureSpec.makeMeasureSpec(view.getHeight(), View.MeasureSpec.EXACTLY);
        view.measure(width, height);
        view.layout(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
        assertThat(startOf(view, A_LATER_POSITION)).isEqualTo(view.getPaddingLeft());
        assertThat(view.getSelectedItemPosition()).isEqualTo(selected);
        assertThat(dialog.isShowing()).isFalse();
    }

    @Test
    public void theScrollToDialog_offersThePositionEnteredLastTime() {
        final DemoActivity activity = demo(Preset.listView);
        openScrollTo(activity);
        scrollTo(ShadowDialog.getLatestDialog(), Integer.toString(A_LATER_POSITION));
        idleMainLooper();

        openScrollTo(activity);

        assertThat(offeredPosition(ShadowDialog.getLatestDialog()))
                .isEqualTo(Integer.toString(A_LATER_POSITION));
    }

    @Test
    public void scrollingToNothing_leavesTheViewWhereItIs() {
        final DemoActivity activity = demo(Preset.listView);
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(activity);
        final int firstCellStartBefore = startOf(view, FIRST_POSITION);

        openScrollTo(activity);
        scrollTo(ShadowDialog.getLatestDialog(), NO_POSITION);
        idleMainLooper();

        assertThat(startOf(view, FIRST_POSITION)).isEqualTo(firstCellStartBefore);
    }

    @Test
    public void aRecreatedDemo_stillOffersThePositionEntered() {
        final ActivityController<DemoActivity> controller = controller(Preset.listView);
        openScrollTo(controller.get());
        scrollTo(ShadowDialog.getLatestDialog(), Integer.toString(A_LATER_POSITION));
        idleMainLooper();

        controller.recreate();
        openScrollTo(controller.get());

        assertThat(offeredPosition(ShadowDialog.getLatestDialog()))
                .isEqualTo(Integer.toString(A_LATER_POSITION));
    }

    @Test
    public void aRecreatedDemo_reopensTheScrollToDialogItWasShowing() {
        final ActivityController<DemoActivity> controller = controller(Preset.listView);
        openScrollTo(controller.get());

        controller.recreate();

        final Dialog dialog = ShadowDialog.getLatestDialog();
        assertThat(dialog.isShowing()).isTrue();
        assertThat(offeredPosition(dialog))
                .isEqualTo(Integer.toString(lastPosition(controller.get())));
    }

    @Test
    public void
            scrollToPositionInput_excludesAutofillAcceptsKeyboardInputAndRestoresAcrossRotation() {
        final ActivityController<DemoActivity> controller = controller(Preset.listView);
        openScrollTo(controller.get());
        final Dialog beforeDialog = ShadowDialog.getLatestDialog();
        final EditText beforeInput = beforeDialog.findViewById(R.id.demo_scroll_to_position);

        assertThat(beforeInput.getImportantForAutofill()).isEqualTo(View.IMPORTANT_FOR_AUTOFILL_NO);
        assertThat(beforeInput.getInputType()).isEqualTo(InputType.TYPE_CLASS_NUMBER);
        final EditorInfo editorInfo = new EditorInfo();
        final InputConnection connection = beforeInput.onCreateInputConnection(editorInfo);
        assertThat(connection).isNotNull();
        assertThat(editorInfo.inputType).isEqualTo(InputType.TYPE_CLASS_NUMBER);

        beforeInput.setSelection(0, beforeInput.length());
        assertThat(connection.commitText("7", 1)).isTrue();
        assertThat(beforeInput.getText().toString()).isEqualTo("7");

        RuntimeEnvironment.setQualifiers("+land");
        controller.recreate();
        idleMainLooper();
        assertThat(controller.get().getResources().getConfiguration().orientation)
                .isEqualTo(Configuration.ORIENTATION_LANDSCAPE);

        final Dialog afterDialog = ShadowDialog.getLatestDialog();
        assertThat(afterDialog.isShowing()).isTrue();
        final EditText afterInput = afterDialog.findViewById(R.id.demo_scroll_to_position);
        assertThat(afterInput.getImportantForAutofill()).isEqualTo(View.IMPORTANT_FOR_AUTOFILL_NO);
        assertThat(afterInput.getText().toString()).isEqualTo("7");
        final AlertDialog alertDialog = (AlertDialog) afterDialog;
        alertDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(controller.get());
        assertThat(startOf(view, 7)).isEqualTo(view.getPaddingLeft());
    }

    @Test
    public void positionOutsideTheCollection_keepsTheDialogOpenForCorrection() {
        final DemoActivity activity = demo(Preset.listView);
        openScrollTo(activity);
        final Dialog dialog = ShadowDialog.getLatestDialog();

        scrollTo(dialog, Integer.toString(lastPosition(activity) + 1));
        idleMainLooper();

        assertThat(dialog.isShowing()).isTrue();
        final EditText input = dialog.findViewById(R.id.demo_scroll_to_position);
        assertThat(input.getError()).isNotNull();
    }

    @Test
    public void fixedDemoCopiesItsOwnXml_evenWithCustomOptionsOnItsIntent() {
        final Context context = ApplicationProvider.getApplicationContext();
        final Intent intent =
                SampleNavigator.intent(context, SampleDestination.demo(Preset.viewPager));
        intent.putExtra("options", Preset.dividers.getOptions().toBundle());
        final ActivityController<DemoActivity> controller =
                Robolectric.buildActivity(DemoActivity.class, intent).setup();
        controller.recreate();
        final DemoActivity activity = controller.get();

        activity.findViewById(R.id.demo_show_xml).performClick();
        final AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        final TextView xml = dialog.findViewById(R.id.demo_xml);
        final String expected =
                PlaygroundXml.of(Preset.viewPager.getOptions(), activity.getResources());
        assertThat(xml.getText().toString()).isEqualTo(expected);
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        idleMainLooper();
        final ClipboardManager clipboard =
                (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        assertThat(clipboard.getPrimaryClip().getItemAt(0).getText().toString())
                .isEqualTo(expected);
    }

    @Test
    public void recycledPlatesChangeArtworkAndAnnounceTheirPositionAndCaption() {
        final DemoActivity activity = demo(Preset.gridView);
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(activity);
        final BaseAdapter adapter = view.getAdapter();
        final int[] prints = {
            R.drawable.atlas_light,
            R.drawable.atlas_arch,
            R.drawable.atlas_spruce,
            R.drawable.atlas_wharf,
            R.drawable.atlas_stacks,
            R.drawable.atlas_pool
        };
        final View card = adapter.getView(0, null, view);
        final FrameLayout display = new FrameLayout(activity);
        activity.setContentView(display);
        display.addView(card);
        idleMainLooper();
        final CoastImage artwork = card.findViewById(R.id.demo_artwork);
        final CoastImage expected = new CoastImage(activity, null);
        display.addView(expected, artwork.getWidth(), artwork.getHeight());
        assertThat(adapter.getCount()).isEqualTo(prints.length * 3);
        for (int position = 0; position < adapter.getCount(); position++) {
            assertThat(adapter.getView(position, card, view)).isSameAs(card);
            expected.show(prints[position % prints.length], position / prints.length);
            final Bitmap print = CoastImageTest.awaitBitmap(expected);
            final TextView caption = card.findViewById(R.id.demo_caption);
            final String label =
                    activity.getString(
                            R.string.demo_plate_description, position, caption.getText());
            assertThat(CoastImageTest.awaitBitmap(artwork)).isSameAs(print);
            assertThat(card.getContentDescription().toString()).startsWith(label);
            assertThat(caption.getText().toString()).isEqualTo(adapter.getItem(position));
        }
    }

    private static DemoActivity demo(final Preset preset) {
        return controller(preset).get();
    }

    private static ActivityController<DemoActivity> controller(final Preset preset) {
        final Context context = ApplicationProvider.getApplicationContext();
        final Intent intent = SampleNavigator.intent(context, SampleDestination.demo(preset));
        return Robolectric.buildActivity(DemoActivity.class, intent).setup();
    }

    private static void openScrollTo(final DemoActivity activity) {
        shadowOf(activity).clickMenuItem(R.id.demo_scroll_to);
        idleMainLooper();
    }

    private static void scrollTo(final Dialog dialog, final String position) {
        final EditText positionView = dialog.findViewById(R.id.demo_scroll_to_position);
        positionView.setText(position);
        final AlertDialog alertDialog = (AlertDialog) dialog;
        alertDialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    }

    private static String offeredPosition(final Dialog dialog) {
        final EditText positionView = dialog.findViewById(R.id.demo_scroll_to_position);
        return positionView.getText().toString();
    }

    private static AbstractAdapterView<BaseAdapter, ?> parchmentView(final DemoActivity activity) {
        return activity.findViewById(R.id.parchment_view);
    }

    private static int lastPosition(final DemoActivity activity) {
        final AbstractAdapterView<BaseAdapter, ?> view = parchmentView(activity);
        return view.getAdapter().getCount() - 1;
    }

    private static int startOf(final AbstractAdapterView<BaseAdapter, ?> view, final int position) {
        for (int index = 0; index < view.getChildCount(); index++) {
            final View child = view.getChildAt(index);
            final boolean isThePosition = view.getPositionForView(child) == position;
            if (isThePosition) return child.getLeft();
        }
        return NOT_DRAWN;
    }

    private static void idleMainLooper() {
        shadowOf(Looper.getMainLooper()).idle();
    }
}
