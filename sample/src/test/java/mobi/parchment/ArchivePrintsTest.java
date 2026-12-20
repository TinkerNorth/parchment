// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import mobi.parchment.generated.ArchivePrintRowFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.OnItemGestureListener;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.fakes.RoboMenu;

@RunWith(RobolectricTestRunner.class)
public final class ArchivePrintsTest {
    @Test
    public void namedSwipeRevealsTheMatchingPrintAndStillAllowsReorderAndUndo() {
        final CatalogActivity menu = GalleryDriver.topic("Touch & focus");
        GalleryDriver.card(menu, "Archive prints").performClick();
        final ActivityController<ArchivePrintsActivity> screen =
                Robolectric.buildActivity(
                                ArchivePrintsActivity.class,
                                shadowOf(menu).getNextStartedActivity())
                        .setup();
        ListView<?> list = layout(screen.get());
        final int count = list.getCount();
        View row = list.getChildAt(1);
        final long key = list.getItemIdAtPosition(1);
        final String title =
                row.<android.widget.TextView>findViewById(R.id.archive_print_title)
                        .getText()
                        .toString();
        assertThat(action(row, "Show actions for " + title))
                .isEqualTo(mobi.parchment.R.id.parchment_swipe_start);
        assertThat(row.performAccessibilityAction(mobi.parchment.R.id.parchment_swipe_start, null))
                .isTrue();
        assertThat(row.findViewById(R.id.archive_confirm).getVisibility()).isEqualTo(View.VISIBLE);
        assertThat(list.getCount()).isEqualTo(count);
        assertThat(row.performAccessibilityAction(mobi.parchment.R.id.parchment_move_later, null))
                .isTrue();
        list = layout(screen.get());
        assertThat(list.getItemIdAtPosition(2)).isEqualTo(key);
        row = list.getChildAt(2);
        assertThat(action(row, "Hide actions for " + title))
                .isEqualTo(mobi.parchment.R.id.parchment_swipe_end);
        row.findViewById(R.id.archive_confirm).performClick();
        assertThat(list.getCount()).isEqualTo(count - 1);
        final long neighbor = list.getItemIdAtPosition(2);
        screen.recreate();
        list = layout(screen.get());
        assertThat(list.getCount()).isEqualTo(count - 1);
        final View first = list.getChildAt(0);
        assertThat(first.performAccessibilityAction(mobi.parchment.R.id.parchment_move_later, null))
                .isTrue();
        screen.get().findViewById(R.id.archive_undo).performClick();
        assertThat(list.getCount()).isEqualTo(count);
        assertThat(list.getItemIdAtPosition(2)).isEqualTo(key);
        assertThat(list.getItemIdAtPosition(3)).isEqualTo(neighbor);
        assertThat(screen.get().findViewById(R.id.archive_result).getVisibility())
                .isEqualTo(View.GONE);
    }

    @Test
    public void focusableButtonsOpenAndCancelWithoutRemovingAnyPrint() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final View row = list.getChildAt(0);
        final int count = list.getCount();
        final Button toggle = row.findViewById(R.id.archive_toggle);
        assertThat(toggle.isFocusable()).isTrue();
        toggle.performClick();
        assertThat(row.findViewById(R.id.archive_confirm).getVisibility()).isEqualTo(View.VISIBLE);
        toggle.performClick();
        assertThat(row.findViewById(R.id.archive_confirm).getVisibility()).isEqualTo(View.GONE);
        assertThat(list.getCount()).isEqualTo(count);
    }

    @Test
    @Config(qualifiers = "w320dp-h640dp-mdpi")
    public void theGripMakesRoomForArchiveControlsAtPhoneWidth() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen, 288);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        final View first = list.getChildAt(0);
        final View grip = first.findViewById(R.id.archive_grip);
        assertThat(gestures.getDragHandle(first, 0)).isSameAs(grip);
        assertThat(grip.getWidth()).isEqualTo(48);
        assertThat(first.findViewById(R.id.archive_print_title).getWidth()).isPositive();
        first.findViewById(R.id.archive_toggle).performClick();
        layout(screen, 288);
        final View open = list.getChildAt(0);
        assertThat(gestures.getDragHandle(open, 0)).isNull();
        assertThat(open.findViewById(R.id.archive_grip).getVisibility()).isEqualTo(View.GONE);
        assertThat(open.findViewById(R.id.archive_print_title).getWidth()).isPositive();
        assertThat(open.findViewById(R.id.archive_confirm).getRight()).isLessThanOrEqualTo(288);
        assertThat(gestures.getDragHandle(list.getChildAt(1), 1)).isNotNull();
        open.findViewById(R.id.archive_toggle).performClick();
        layout(screen, 288);
        assertThat(gestures.getDragHandle(list.getChildAt(0), 0).getVisibility())
                .isEqualTo(View.VISIBLE);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theInsertionLineShowsWhichEdgeWillReceiveThePrint() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        final View row = list.getChildAt(1);
        final Bitmap image =
                Bitmap.createBitmap(row.getWidth(), row.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(image);
        final View grip = row.findViewById(R.id.archive_grip);
        final int middle = grip.getLeft() + grip.getWidth() / 2;
        final int label = row.findViewById(R.id.archive_print_title).getLeft();
        final int bottom = row.getHeight() - 1;
        gestures.onDrawDropTarget(canvas, row, 2, 1);
        assertThat(image.getPixel(middle, 0)).isNotEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(label, 0)).isEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(middle, bottom)).isEqualTo(Color.TRANSPARENT);
        image.eraseColor(Color.TRANSPARENT);
        gestures.onDrawDropTarget(canvas, row, 0, 1);
        assertThat(image.getPixel(middle, 0)).isEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(middle, bottom)).isNotEqualTo(Color.TRANSPARENT);
        assertThat(image.getPixel(label, bottom)).isEqualTo(Color.TRANSPARENT);
    }

    @Test
    public void theLastPrintRegainsItsGripWhenUndoRestoresThePrintBeforeIt() {
        verifyLastPrint(0);
    }

    @Test
    public void theLastPrintRegainsItsGripWhenUndoRestoresThePrintAfterIt() {
        verifyLastPrint(1);
    }

    @Test
    public void animatedArchiveKeepsAnOutgoingPrintUntilTheTransitionEnds() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final Menu menu = new RoboMenu(screen);
        assertThat(screen.onCreateOptionsMenu(menu)).isTrue();
        final MenuItem animate = menu.findItem(R.id.archive_animate);
        assertThat(animate.getTitle()).isEqualTo("Animate edits");
        assertThat(screen.onOptionsItemSelected(animate)).isTrue();
        final ListView<?> list = layout(screen);
        list.getChildAt(0).findViewById(R.id.archive_toggle).performClick();
        layout(screen);
        final View outgoing = list.getChildAt(0);
        outgoing.findViewById(R.id.archive_confirm).performClick();
        layout(screen);
        assertThat(outgoing.getParent()).isNotNull().isNotSameAs(list);
        assertThat(screen.onOptionsItemSelected(animate)).isTrue();
        assertThat(outgoing.getParent()).isNull();
    }

    private static void verifyLastPrint(final int archivePosition) {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        final int count = list.getCount();
        final long last = list.getItemIdAtPosition(archivePosition == 0 ? count - 1 : 0);
        for (int remaining = count; remaining > 1; remaining--) {
            list.getChildAt(archivePosition).findViewById(R.id.archive_toggle).performClick();
            layout(screen);
            list.getChildAt(archivePosition).findViewById(R.id.archive_confirm).performClick();
            layout(screen);
            assertThat(list.getCount()).isEqualTo(remaining - 1);
        }

        final View only = list.getChildAt(0);
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(last);
        assertThat(gestures.canDrag(0)).isFalse();
        assertThat(gestures.getDragHandle(only, 0)).isNull();
        assertThat(only.findViewById(R.id.archive_grip).getVisibility()).isEqualTo(View.GONE);
        assertThat(only.findViewById(R.id.archive_toggle).isEnabled()).isTrue();

        screen.findViewById(R.id.archive_undo).performClick();
        layout(screen);
        assertThat(list.getCount()).isEqualTo(2);
        assertThat(list.getItemIdAtPosition(archivePosition == 0 ? 1 : 0)).isEqualTo(last);
        for (int position = 0; position < 2; position++) {
            final View row = list.getChildAt(position);
            assertThat(gestures.canDrag(position)).isTrue();
            assertThat(gestures.getDragHandle(row, position).getVisibility())
                    .isEqualTo(View.VISIBLE);
        }
        final long second = list.getItemIdAtPosition(1);
        assertThat(gestures.canDrag(-1)).isFalse();
        assertThat(gestures.canDrag(list.getCount())).isFalse();
        assertThat(
                        list.getChildAt(1)
                                .performAccessibilityAction(
                                        mobi.parchment.R.id.parchment_move_earlier, null))
                .isTrue();
        layout(screen);
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(second);
    }

    @Test
    public void movingTheLeadingPrintKeepsTheVisibleSlotAndRevealsItsNewNeighbors() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen);
        final long first = list.getItemIdAtPosition(0);
        final long second = list.getItemIdAtPosition(1);
        final OnItemGestureListener gestures = (OnItemGestureListener) list.getAdapter();
        assertThat(gestures.onMove(0, 3)).isTrue();
        layout(screen);
        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(list.getChildAt(0).getTop()).isEqualTo(list.getPaddingTop());
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(second);
        assertThat(list.getItemIdAtPosition(3)).isEqualTo(first);
        assertThat(gestures.onMove(3, 0)).isTrue();
        layout(screen);
        assertThat(list.getFirstVisiblePosition()).isZero();
        assertThat(list.getItemIdAtPosition(0)).isEqualTo(first);
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledArchivePrintRowMatchesInflatedRowStructureAccessibilityAndPixels() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen, 360);
        assertCompiledMatchesInflatedRow(screen, list, 360, false, true);
        assertCompiledMatchesInflatedRow(screen, list, 360, true, true);

        final View detachedFromSingleton =
                ArchivePrintRowFactory.INSTANCE.createView(screen, null, 0);
        assertThat(detachedFromSingleton).isInstanceOf(LinearLayout.class);
        assertThat(((ViewGroup) detachedFromSingleton).getChildCount()).isEqualTo(4);
        assertThat(detachedFromSingleton.getLayoutParams()).isNotNull();
        assertThat(detachedFromSingleton.getLayoutParams().width)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);
        assertThat(detachedFromSingleton.getLayoutParams().height)
                .isEqualTo(ViewGroup.LayoutParams.WRAP_CONTENT);

        final View detachedFromConstructor =
                new ArchivePrintRowFactory().createView(screen, null, 0);
        assertThat(detachedFromConstructor).isInstanceOf(LinearLayout.class);
        assertThat(((ViewGroup) detachedFromConstructor).getChildCount()).isEqualTo(4);

        final LayoutInflater inflater = LayoutInflater.from(screen);
        final ViewGroup[] extraParents =
                new ViewGroup[] {
                    new LinearLayout(screen), new FrameLayout(screen), new RelativeLayout(screen),
                };
        for (final ViewGroup parent : extraParents) {
            final View inflated = inflater.inflate(R.layout.archive_print_row, parent, false);
            final View compiled = ArchivePrintRowFactory.INSTANCE.createView(screen, parent, 0);
            assertSameLayoutParams(compiled, inflated);
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledArchivePrintRowMatchesInflatedRowAtTwiceNormalFontScale() {
        RuntimeEnvironment.setFontScale(2f);
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        assertThat(screen.getResources().getConfiguration().fontScale).isEqualTo(2f);
        final ListView<?> list = layout(screen, 360);
        assertCompiledMatchesInflatedRow(screen, list, 360, false, true);
        assertCompiledMatchesInflatedRow(screen, list, 360, true, true);
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w360dp-h640dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledArchivePrintRowMatchesInflatedRowInRtl() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        assertThat(screen.getResources().getConfiguration().getLayoutDirection())
                .isEqualTo(View.LAYOUT_DIRECTION_RTL);
        final ListView<?> list = layout(screen, 360);
        final LinearLayout compiled =
                assertCompiledMatchesInflatedRow(screen, list, 360, false, true);
        assertThat(compiled.getLayoutDirection()).isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertCompiledMatchesInflatedRow(screen, list, 360, true, true);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w360dp-h640dp-mdpi")
    public void compiledArchivePrintRowMatchesInflatedRowOnApi24() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen, 360);
        assertCompiledMatchesInflatedRow(screen, list, 360, false, false);
        assertCompiledMatchesInflatedRow(screen, list, 360, true, false);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w360dp-h640dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledArchivePrintRowMatchesInflatedRowOnApi37() {
        final ArchivePrintsActivity screen =
                Robolectric.buildActivity(ArchivePrintsActivity.class).setup().get();
        final ListView<?> list = layout(screen, 360);
        assertCompiledMatchesInflatedRow(screen, list, 360, false, true);
        assertCompiledMatchesInflatedRow(screen, list, 360, true, true);
    }

    private static LinearLayout assertCompiledMatchesInflatedRow(
            final ArchivePrintsActivity screen,
            final ListView<?> list,
            final int rowWidth,
            final boolean open,
            final boolean verifyPixels) {
        final TypedViewFactory factory = ArchivePrintRowFactory.INSTANCE;
        final LayoutInflater inflater = LayoutInflater.from(screen);
        final LinearLayout inflated =
                (LinearLayout) inflater.inflate(R.layout.archive_print_row, list, false);
        final View compiledView = factory.createView(screen, list, 0);
        assertThat(compiledView).isInstanceOf(LinearLayout.class);
        final LinearLayout compiled = (LinearLayout) compiledView;

        bindArchiveRow(screen, inflated, open);
        bindArchiveRow(screen, compiled, open);

        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        assertThat(compiled.getId()).isEqualTo(inflated.getId());
        assertSameLayoutParams(compiled, inflated);
        assertThat(compiled.getOrientation()).isEqualTo(LinearLayout.HORIZONTAL);
        assertThat(compiled.getOrientation()).isEqualTo(inflated.getOrientation());
        assertThat(compiled.getGravity()).isEqualTo(inflated.getGravity());
        assertThat(compiled.getMinimumHeight()).isEqualTo(inflated.getMinimumHeight());
        assertThat(compiled.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        assertThat(compiled.getImportantForAccessibility())
                .isEqualTo(inflated.getImportantForAccessibility());
        assertThat(compiled.getBackground()).isNotNull();
        assertThat(inflated.getBackground()).isNotNull();
        assertSamePaddings(compiled, inflated);
        assertThat(compiled.getChildCount()).isEqualTo(4);
        assertThat(inflated.getChildCount()).isEqualTo(4);

        final ImageView compiledGrip = (ImageView) compiled.getChildAt(0);
        final ImageView inflatedGrip = (ImageView) inflated.getChildAt(0);
        assertThat(compiledGrip.getId()).isEqualTo(R.id.archive_grip);
        assertThat(compiledGrip.getId()).isEqualTo(inflatedGrip.getId());
        assertSameLayoutParams(compiledGrip, inflatedGrip);
        assertThat(compiledGrip.getScaleType()).isEqualTo(ImageView.ScaleType.CENTER);
        assertThat(compiledGrip.getScaleType()).isEqualTo(inflatedGrip.getScaleType());
        assertThat(compiledGrip.getDrawable()).isNotNull();
        assertThat(compiledGrip.getContentDescription()).isNull();
        assertThat(compiledGrip.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        assertThat(compiledGrip.getVisibility()).isEqualTo(inflatedGrip.getVisibility());

        final TextView compiledTitle = (TextView) compiled.getChildAt(1);
        final TextView inflatedTitle = (TextView) inflated.getChildAt(1);
        assertThat(compiledTitle.getId()).isEqualTo(R.id.archive_print_title);
        assertThat(compiledTitle.getId()).isEqualTo(inflatedTitle.getId());
        assertSameLayoutParams(compiledTitle, inflatedTitle);
        assertSamePaddings(compiledTitle, inflatedTitle);
        assertSameTextViewStyle(compiledTitle, inflatedTitle);

        final Button compiledToggle = (Button) compiled.getChildAt(2);
        final Button inflatedToggle = (Button) inflated.getChildAt(2);
        assertThat(compiledToggle.getId()).isEqualTo(R.id.archive_toggle);
        assertThat(compiledToggle.getId()).isEqualTo(inflatedToggle.getId());
        assertSameLayoutParams(compiledToggle, inflatedToggle);
        assertSamePaddings(compiledToggle, inflatedToggle);
        assertThat(compiledToggle.getMinimumWidth()).isEqualTo(inflatedToggle.getMinimumWidth());
        assertThat(compiledToggle.getMinWidth()).isEqualTo(inflatedToggle.getMinWidth());
        assertThat(compiledToggle.isFocusable()).isEqualTo(inflatedToggle.isFocusable());
        assertThat(compiledToggle.isClickable()).isEqualTo(inflatedToggle.isClickable());
        assertSameTextViewStyle(compiledToggle, inflatedToggle);

        final Button compiledConfirm = (Button) compiled.getChildAt(3);
        final Button inflatedConfirm = (Button) inflated.getChildAt(3);
        assertThat(compiledConfirm.getId()).isEqualTo(R.id.archive_confirm);
        assertThat(compiledConfirm.getId()).isEqualTo(inflatedConfirm.getId());
        assertSameLayoutParams(compiledConfirm, inflatedConfirm);
        assertSamePaddings(compiledConfirm, inflatedConfirm);
        assertThat(compiledConfirm.getVisibility()).isEqualTo(inflatedConfirm.getVisibility());
        assertThat(compiledConfirm.isFocusable()).isEqualTo(inflatedConfirm.isFocusable());
        assertSameTextViewStyle(compiledConfirm, inflatedConfirm);

        final int layoutDirection = screen.getResources().getConfiguration().getLayoutDirection();
        inflated.setLayoutDirection(layoutDirection);
        compiled.setLayoutDirection(layoutDirection);

        final int widthSpec = View.MeasureSpec.makeMeasureSpec(rowWidth, View.MeasureSpec.EXACTLY);
        final int heightSpec = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.AT_MOST);
        inflated.measure(widthSpec, heightSpec);
        compiled.measure(widthSpec, heightSpec);
        assertThat(compiled.getMeasuredWidth()).isEqualTo(inflated.getMeasuredWidth());
        assertThat(compiled.getMeasuredHeight()).isEqualTo(inflated.getMeasuredHeight());

        inflated.layout(0, 0, inflated.getMeasuredWidth(), inflated.getMeasuredHeight());
        compiled.layout(0, 0, compiled.getMeasuredWidth(), compiled.getMeasuredHeight());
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

        final AccessibilityNodeInfo compiledNode = compiled.createAccessibilityNodeInfo();
        final AccessibilityNodeInfo inflatedNode = inflated.createAccessibilityNodeInfo();
        assertThat(compiledNode.isImportantForAccessibility())
                .isEqualTo(inflatedNode.isImportantForAccessibility());
        assertThat(compiledNode.isFocusable()).isEqualTo(inflatedNode.isFocusable());

        if (verifyPixels) {
            final Bitmap inflatedBitmap = drawToBitmap(inflated);
            final Bitmap compiledBitmap = drawToBitmap(compiled);
            assertThat(hasNonBlankPixels(inflatedBitmap)).isTrue();
            assertThat(compiledBitmap.sameAs(inflatedBitmap)).isTrue();
        }
        return compiled;
    }

    private static void bindArchiveRow(
            final ArchivePrintsActivity screen, final View row, final boolean open) {
        final String title = screen.getResources().getStringArray(R.array.atlas_details)[0];
        row.<TextView>findViewById(R.id.archive_print_title).setText(title);
        row.findViewById(R.id.archive_grip).setVisibility(open ? View.GONE : View.VISIBLE);
        final Button toggle = row.findViewById(R.id.archive_toggle);
        toggle.setText(open ? R.string.archive_cancel : R.string.archive_actions);
        toggle.setContentDescription(
                screen.getString(
                        open ? R.string.archive_hide_named : R.string.archive_show_named, title));
        final Button confirm = row.findViewById(R.id.archive_confirm);
        confirm.setVisibility(open ? View.VISIBLE : View.GONE);
        confirm.setContentDescription(screen.getString(R.string.archive_confirm_named, title));
    }

    private static void assertSameLayoutParams(final View compiled, final View inflated) {
        final ViewGroup.LayoutParams compiledLp = compiled.getLayoutParams();
        final ViewGroup.LayoutParams inflatedLp = inflated.getLayoutParams();
        assertThat(compiledLp).isNotNull();
        assertThat(inflatedLp).isNotNull();
        assertThat(compiledLp.getClass()).isEqualTo(inflatedLp.getClass());
        assertThat(compiledLp.width).isEqualTo(inflatedLp.width);
        assertThat(compiledLp.height).isEqualTo(inflatedLp.height);
        if (inflatedLp instanceof LinearLayout.LayoutParams) {
            final LinearLayout.LayoutParams compiledLinear = (LinearLayout.LayoutParams) compiledLp;
            final LinearLayout.LayoutParams inflatedLinear = (LinearLayout.LayoutParams) inflatedLp;
            assertThat(compiledLinear.weight).isEqualTo(inflatedLinear.weight);
            assertThat(compiledLinear.gravity).isEqualTo(inflatedLinear.gravity);
        }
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
        assertThat(compiled.getTypeface()).isEqualTo(inflated.getTypeface());
        assertThat(compiled.getTransformationMethod() == null)
                .isEqualTo(inflated.getTransformationMethod() == null);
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

    private static ListView<?> layout(final ArchivePrintsActivity screen) {
        return layout(screen, 420);
    }

    private static ListView<?> layout(final ArchivePrintsActivity screen, final int pixels) {
        final ListView<?> list = screen.findViewById(R.id.parchment_view);
        final int width = View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY);
        final int height = View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY);
        list.measure(width, height);
        list.layout(0, 0, pixels, 360);
        return list;
    }

    private static int action(final View view, final String label) {
        for (final AccessibilityNodeInfo.AccessibilityAction action :
                view.createAccessibilityNodeInfo().getActionList()) {
            if (label.contentEquals(String.valueOf(action.getLabel()))) return action.getId();
        }
        return 0;
    }
}
