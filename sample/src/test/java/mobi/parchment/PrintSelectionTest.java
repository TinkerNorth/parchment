// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import java.time.Duration;
import mobi.parchment.generated.PrintSelectionTileFactory;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.TypedViewFactory;
import mobi.parchment.widget.adapterview.gridview.GridView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w360dp-h720dp-mdpi")
public final class PrintSelectionTest {
    private final ActivityController<PrintSelectionActivity> mScreen =
            Robolectric.buildActivity(PrintSelectionActivity.class).setup();

    @Test
    public void tappingThenHoldingAddsAnInclusiveRangeToPreviousChecks() {
        final GridView<?> grid = grid();
        assertThat(grid.isMultiSelectEnabled()).isTrue();
        assertThat(clear().isEnabled()).isFalse();
        checkCount(0);
        touch(grid, 0, false);
        touch(grid, 2, false);
        touch(grid, 4, true);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 2, 3, 4);
        checkCount(4);
        assertThat(clear().isEnabled()).isTrue();
        touch(grid, 2, false);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 3, 4);
        assertThat(grid.getChildAt(2).isActivated()).isFalse();
        checkCount(3);
        clear().performClick();
        assertThat(grid.getCheckedItemIds()).isEmpty();
        assertThat(clear().isEnabled()).isFalse();
        checkCount(0);
    }

    @Test
    public void aHoldCanStartAndExtendTheSelectionBackwardsAfterRecreation() {
        touch(grid(), 3, true);
        checkCount(1);
        mScreen.recreate();
        final GridView<?> grid = grid();
        assertThat(grid.getCheckedItemIds()).containsExactly(3);
        assertThat(grid.getChildAt(3).isActivated()).isTrue();
        checkCount(1);
        touch(grid, 0, true);
        assertThat(grid.getCheckedItemIds()).containsExactly(3, 2, 1, 0);
        checkCount(4);
    }

    @Test
    public void keyboardRangesExtendShrinkAndClearInTheGrid() {
        final GridView<?> grid = grid();
        grid.getChildAt(0).requestFocus();
        key(grid, KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0);
        key(grid, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_SHIFT_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 1);
        key(grid, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_SHIFT_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 1, 2, 3);
        key(grid, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.META_SHIFT_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 1);
        checkCount(2);
        key(grid, KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON);
        checkCount(grid.getCount());
        key(grid, KeyEvent.KEYCODE_ESCAPE, 0);
        checkCount(0);
    }

    @Test
    public void aRangeCanBeginOffscreenAndRecycledTilesReflectOnlyTheirOwnChecks() {
        final GridView<?> grid = grid();
        touch(grid, 1, false);
        final int distance = grid.scrollByPixels(grid.getHeight());
        assertThat(distance).isPositive();
        assertThat(grid.getFirstVisiblePosition()).isGreaterThan(1);
        for (int child = 0; child < grid.getChildCount(); child++) {
            assertThat(grid.getChildAt(child).isActivated()).isFalse();
        }
        final int end = grid.getPositionForView(grid.getChildAt(2));
        touch(grid, 2, true);
        checkCount(end);
        grid.scrollByPixels(-distance);
        assertThat(grid.getChildAt(0).isActivated()).isFalse();
        assertThat(grid.getChildAt(1).isActivated()).isTrue();
        assertThat(grid.getChildAt(2).isActivated()).isTrue();
    }

    @Test
    public void controlArrowsSkipPrintsAndControlShiftAddsARange() {
        final GridView<?> grid = grid();
        grid.getChildAt(0).requestFocus();
        key(grid, KeyEvent.KEYCODE_SPACE, KeyEvent.META_CTRL_ON);
        key(grid, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.META_CTRL_ON);
        assertThat(grid.getCheckedItemIds()).containsExactly(0);
        final int addRange = KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON;
        key(grid, KeyEvent.KEYCODE_DPAD_RIGHT, addRange);
        assertThat(grid.getCheckedItemIds()).containsExactly(0, 2, 3);
        checkCount(3);
    }

    @Test
    public void accessibleChoicesAndTheVisibleSelectionStayInSync() {
        final GridView<?> grid = grid();
        final View tile = grid.getChildAt(1);
        final AccessibilityNodeInfo info = tile.createAccessibilityNodeInfo();
        assertThat(info.getContentDescription().toString()).contains("Fog Arch");
        assertThat(info.isCheckable()).isTrue();
        assertThat(tile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SELECT, null))
                .isTrue();
        assertThat(tile.isActivated()).isTrue();
        checkCount(1);
        assertThat(
                        tile.performAccessibilityAction(
                                AccessibilityNodeInfo.ACTION_CLEAR_SELECTION, null))
                .isTrue();
        assertThat(tile.isActivated()).isFalse();
        checkCount(0);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theCircleFillsGoldAndShowsACheckOnlyWhenSelected() {
        final GridView<?> grid = grid();
        final View mark = grid.getChildAt(1).findViewById(R.id.print_selection_mark);
        final Bitmap image =
                Bitmap.createBitmap(mark.getWidth(), mark.getHeight(), Bitmap.Config.ARGB_8888);
        final Canvas canvas = new Canvas(image);
        mark.draw(canvas);
        final int empty = image.getPixel(13, 6);
        touch(grid, 1, false);
        mark.draw(canvas);
        assertThat(image.getPixel(13, 6)).isEqualTo(mScreen.get().getColor(R.color.suite_gold));
        assertThat(image.getPixel(11, 16))
                .isEqualTo(mScreen.get().getColor(R.color.suite_on_accent));
        image.eraseColor(0);
        clear().performClick();
        mark.draw(canvas);
        assertThat(image.getPixel(13, 6)).isEqualTo(empty);
    }

    @Test
    @Config(qualifiers = "w320dp-h540dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void theCountAndActionsLeaveRoomForTheGridAtLargeTextSizes() {
        RuntimeEnvironment.setFontScale(2f);
        mScreen.recreate();
        final GridView<?> grid = grid();
        final TextView status = mScreen.get().findViewById(R.id.print_selection_status);
        assertThat(status.getResources().getConfiguration().fontScale).isEqualTo(2f);
        assertThat(status.getLayout().getLineEnd(0)).isGreaterThanOrEqualTo("Selected".length());
        assertThat(status.getLineCount()).isLessThanOrEqualTo(2);
        assertThat(grid.getHeight()).isGreaterThan(180);
        assertThat(grid.getChildAt(1).getLeft()).isGreaterThan(grid.getChildAt(0).getLeft());
    }

    @Test
    public void theKeyboardGuideCanBeConsultedWithoutLosingChecks() {
        touch(grid(), 0, false);
        mScreen.get().findViewById(R.id.print_selection_help).performClick();
        final Dialog dialog = ShadowDialog.getLatestDialog();
        assertThat(dialog.isShowing()).isTrue();
        final TextView instructions = dialog.findViewById(android.R.id.message);
        assertThat(instructions.getText().toString()).contains("Ctrl", "Shift", "Escape");
        mScreen.recreate();
        assertThat(dialog.isShowing()).isFalse();
        final Dialog restored = ShadowDialog.getLatestDialog();
        assertThat(restored.isShowing()).isTrue();
        restored.dismiss();
        checkCount(1);
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledPrintSelectionTileMatchesInflatedTileStructureForegroundStatesAndPixels() {
        final PrintSelectionActivity screen = mScreen.get();
        final GridView<?> grid = grid();

        final Bitmap defaultBitmap =
                assertCompiledMatchesInflatedTile(screen, grid, false, false, true);
        final Bitmap activatedBitmap =
                assertCompiledMatchesInflatedTile(screen, grid, true, false, true);
        final Bitmap pressedBitmap =
                assertCompiledMatchesInflatedTile(screen, grid, false, true, true);
        assertThat(activatedBitmap.sameAs(defaultBitmap)).isFalse();
        assertThat(pressedBitmap.sameAs(defaultBitmap)).isFalse();

        final View detachedFromSingleton =
                PrintSelectionTileFactory.INSTANCE.createView(screen, null, 0);
        assertThat(detachedFromSingleton).isInstanceOf(FrameLayout.class);
        assertThat(((ViewGroup) detachedFromSingleton).getChildCount()).isEqualTo(4);
        assertThat(detachedFromSingleton.getLayoutParams()).isNotNull();
        assertThat(detachedFromSingleton.getLayoutParams().width)
                .isEqualTo(ViewGroup.LayoutParams.MATCH_PARENT);

        final View detachedFromConstructor =
                new PrintSelectionTileFactory().createView(screen, null, 0);
        assertThat(detachedFromConstructor).isInstanceOf(FrameLayout.class);
        assertThat(((ViewGroup) detachedFromConstructor).getChildCount()).isEqualTo(4);

        final LayoutInflater inflater = LayoutInflater.from(screen);
        final ViewGroup[] extraParents =
                new ViewGroup[] {
                    new LinearLayout(screen), new FrameLayout(screen), new RelativeLayout(screen),
                };
        for (final ViewGroup parent : extraParents) {
            final View inflated = inflater.inflate(R.layout.print_selection_tile, parent, false);
            final View compiled = PrintSelectionTileFactory.INSTANCE.createView(screen, parent, 0);
            assertSameLayoutParams(compiled, inflated, true);
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledPrintSelectionTileMatchesInflatedTileAtTwiceNormalFontScale() {
        RuntimeEnvironment.setFontScale(2f);
        mScreen.recreate();
        final PrintSelectionActivity screen = mScreen.get();
        assertThat(screen.getResources().getConfiguration().fontScale).isEqualTo(2f);
        assertCompiledMatchesInflatedTile(screen, grid(), false, false, true);
        assertCompiledMatchesInflatedTile(screen, grid(), true, false, true);
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w360dp-h720dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledPrintSelectionTileMatchesInflatedTileInRtl() {
        final PrintSelectionActivity screen = mScreen.get();
        assertThat(screen.getResources().getConfiguration().getLayoutDirection())
                .isEqualTo(View.LAYOUT_DIRECTION_RTL);
        assertCompiledMatchesInflatedTile(screen, grid(), false, false, true);
        assertCompiledMatchesInflatedTile(screen, grid(), true, false, true);
    }

    @Test
    @Config(sdk = Build.VERSION_CODES.N, qualifiers = "w360dp-h720dp-mdpi")
    public void compiledPrintSelectionTileMatchesInflatedTileOnApi24() {
        final PrintSelectionActivity screen = mScreen.get();
        final GridView<?> grid = grid();
        assertCompiledMatchesInflatedTile(screen, grid, false, false, false);
        assertCompiledMatchesInflatedTile(screen, grid, true, false, false);
        assertCompiledMatchesInflatedTile(screen, grid, false, true, false);
    }

    @Test
    @Config(sdk = 37, qualifiers = "w360dp-h720dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void compiledPrintSelectionTileMatchesInflatedTileOnApi37() {
        final PrintSelectionActivity screen = mScreen.get();
        final GridView<?> grid = grid();
        assertCompiledMatchesInflatedTile(screen, grid, false, false, true);
        assertCompiledMatchesInflatedTile(screen, grid, true, false, true);
        assertCompiledMatchesInflatedTile(screen, grid, false, true, true);
    }

    private static Bitmap assertCompiledMatchesInflatedTile(
            final PrintSelectionActivity screen,
            final GridView<?> grid,
            final boolean activated,
            final boolean pressed,
            final boolean verifyPixels) {
        final TypedViewFactory factory = PrintSelectionTileFactory.INSTANCE;
        final LayoutInflater inflater = LayoutInflater.from(screen);
        final FrameLayout inflated =
                (FrameLayout) inflater.inflate(R.layout.print_selection_tile, grid, false);
        final View compiledView = factory.createView(screen, grid, 0);
        assertThat(compiledView).isInstanceOf(FrameLayout.class);
        final FrameLayout compiled = (FrameLayout) compiledView;

        bindTile(screen, inflated, activated, pressed);
        bindTile(screen, compiled, activated, pressed);

        assertThat(compiled.getClass()).isEqualTo(inflated.getClass());
        assertSameLayoutParams(compiled, inflated, false);
        assertThat(compiled.isFocusable()).isTrue();
        assertThat(compiled.isFocusable()).isEqualTo(inflated.isFocusable());
        assertThat(compiled.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        assertThat(compiled.getImportantForAccessibility())
                .isEqualTo(inflated.getImportantForAccessibility());
        assertThat(compiled.getBackground()).isNotNull();
        assertThat(inflated.getBackground()).isNotNull();
        assertThat(compiled.getForeground()).isNotNull();
        assertThat(inflated.getForeground()).isNotNull();
        assertThat(compiled.getForeground().getState())
                .containsExactly(inflated.getForeground().getState());
        assertSamePaddings(compiled, inflated);
        assertThat(compiled.getChildCount()).isEqualTo(4);
        assertThat(inflated.getChildCount()).isEqualTo(4);

        final View compiledArt = compiled.getChildAt(0);
        final View inflatedArt = inflated.getChildAt(0);
        assertThat(compiledArt.getClass()).isEqualTo(CoastImage.class);
        assertThat(compiledArt.getId()).isEqualTo(R.id.demo_artwork);
        assertSameLayoutParams(compiledArt, inflatedArt, true);
        assertThat(compiledArt.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        final TextView compiledCaption = (TextView) compiled.getChildAt(1);
        final TextView inflatedCaption = (TextView) inflated.getChildAt(1);
        assertThat(compiledCaption.getId()).isEqualTo(R.id.demo_caption);
        assertSameLayoutParams(compiledCaption, inflatedCaption, true);
        assertThat(((FrameLayout.LayoutParams) compiledCaption.getLayoutParams()).gravity)
                .isEqualTo(Gravity.BOTTOM);
        assertSamePaddings(compiledCaption, inflatedCaption);
        assertSameTextViewStyle(compiledCaption, inflatedCaption);
        assertThat(compiledCaption.getMaxLines()).isEqualTo(inflatedCaption.getMaxLines());
        assertThat(compiledCaption.getEllipsize()).isEqualTo(inflatedCaption.getEllipsize());

        final TextView compiledIndex = (TextView) compiled.getChildAt(2);
        final TextView inflatedIndex = (TextView) inflated.getChildAt(2);
        assertThat(compiledIndex.getId()).isEqualTo(R.id.demo_index);
        assertSameLayoutParams(compiledIndex, inflatedIndex, true);
        assertThat(((FrameLayout.LayoutParams) compiledIndex.getLayoutParams()).gravity)
                .isEqualTo(Gravity.TOP | Gravity.START);
        assertSamePaddings(compiledIndex, inflatedIndex);
        assertSameTextViewStyle(compiledIndex, inflatedIndex);
        assertThat(compiledIndex.getBackground()).isNotNull();

        final View compiledMark = compiled.getChildAt(3);
        final View inflatedMark = inflated.getChildAt(3);
        assertThat(compiledMark.getId()).isEqualTo(R.id.print_selection_mark);
        assertSameLayoutParams(compiledMark, inflatedMark, true);
        assertThat(((FrameLayout.LayoutParams) compiledMark.getLayoutParams()).gravity)
                .isEqualTo(Gravity.TOP | Gravity.END);
        assertThat(compiledMark.isDuplicateParentStateEnabled()).isTrue();
        assertThat(compiledMark.isDuplicateParentStateEnabled())
                .isEqualTo(inflatedMark.isDuplicateParentStateEnabled());
        assertThat(compiledMark.getDrawableState())
                .containsExactly(inflatedMark.getDrawableState());
        assertThat(compiledMark.getImportantForAccessibility())
                .isEqualTo(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        final int layoutDirection = screen.getResources().getConfiguration().getLayoutDirection();
        inflated.setLayoutDirection(layoutDirection);
        compiled.setLayoutDirection(layoutDirection);

        final int tileWidth = 160;
        final int tileHeight = inflated.getLayoutParams().height;
        final int widthSpec = View.MeasureSpec.makeMeasureSpec(tileWidth, View.MeasureSpec.EXACTLY);
        final int heightSpec =
                View.MeasureSpec.makeMeasureSpec(tileHeight, View.MeasureSpec.EXACTLY);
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

        if (verifyPixels) {
            final Bitmap inflatedBitmap = drawToBitmap(inflated);
            final Bitmap compiledBitmap = drawToBitmap(compiled);
            assertThat(hasNonBlankPixels(inflatedBitmap)).isTrue();
            assertThat(compiledBitmap.sameAs(inflatedBitmap)).isTrue();
            return compiledBitmap;
        }
        return null;
    }

    private static void bindTile(
            final PrintSelectionActivity screen,
            final FrameLayout tile,
            final boolean activated,
            final boolean pressed) {
        tile.setClipToOutline(true);
        tile.<CoastImage>findViewById(R.id.demo_artwork).show(AtlasAdapter.PRINTS[0], 0);
        tile.<TextView>findViewById(R.id.demo_caption).setText("Fog Arch");
        tile.<TextView>findViewById(R.id.demo_index)
                .setText(screen.getString(R.string.demo_index, 1));
        tile.setContentDescription(
                screen.getString(R.string.demo_plate_description, 1, "Fog Arch"));
        tile.setActivated(activated);
        tile.setPressed(pressed);
        tile.refreshDrawableState();
    }

    private static void assertSameLayoutParams(
            final View compiled, final View inflated, final boolean exactClass) {
        final ViewGroup.LayoutParams compiledLp = compiled.getLayoutParams();
        final ViewGroup.LayoutParams inflatedLp = inflated.getLayoutParams();
        assertThat(compiledLp).isNotNull();
        assertThat(inflatedLp).isNotNull();
        if (exactClass) {
            assertThat(compiledLp.getClass()).isEqualTo(inflatedLp.getClass());
        }
        assertThat(compiledLp.width).isEqualTo(inflatedLp.width);
        assertThat(compiledLp.height).isEqualTo(inflatedLp.height);
        if (inflatedLp instanceof FrameLayout.LayoutParams) {
            assertThat(((FrameLayout.LayoutParams) compiledLp).gravity)
                    .isEqualTo(((FrameLayout.LayoutParams) inflatedLp).gravity);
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

    private GridView<?> grid() {
        shadowOf(Looper.getMainLooper()).idle();
        return mScreen.get().findViewById(R.id.parchment_view);
    }

    private View clear() {
        return mScreen.get().findViewById(R.id.print_selection_clear);
    }

    private void checkCount(final int checked) {
        final TextView status = mScreen.get().findViewById(R.id.print_selection_status);
        assertThat(status.getText().toString())
                .isEqualTo("Selected " + checked + " of " + CoastAdapter.itemCount());
    }

    private static void key(final View view, final int code, final int modifiers) {
        final KeyEvent down = new KeyEvent(1, 2, KeyEvent.ACTION_DOWN, code, 0, modifiers);
        assertThat(view.dispatchKeyEvent(down)).isTrue();
        assertThat(view.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))).isTrue();
    }

    private static void touch(final GridView<?> grid, final int child, final boolean hold) {
        final View tile = grid.getChildAt(child);
        final float x = tile.getLeft() + tile.getWidth() / 2f;
        final float y = Math.min(grid.getHeight() - 1, tile.getTop() + tile.getHeight() / 2f);
        final long start = SystemClock.uptimeMillis();
        final MotionEvent down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, x, y, 0);
        grid.dispatchTouchEvent(down);
        down.recycle();
        if (hold) {
            shadowOf(Looper.getMainLooper())
                    .idleFor(Duration.ofMillis(ViewConfiguration.getLongPressTimeout() + 1));
        }
        final MotionEvent up =
                MotionEvent.obtain(
                        start, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0);
        grid.dispatchTouchEvent(up);
        up.recycle();
    }
}
