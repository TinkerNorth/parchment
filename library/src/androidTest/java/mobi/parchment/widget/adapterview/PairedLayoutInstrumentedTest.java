// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Arrays;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.testing.rules.AnimatorScaleRule;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternView;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.RuleChain;
import org.junit.rules.TestRule;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PairedLayoutInstrumentedTest {
    private static final int WIDTH = 200;
    private static final int HEIGHT = 300;
    private static final int[] FRONT = {300, 180, 540, 240, 300};
    private static final int[] BACK = {300, 600, 120, 480, 300};
    private static final int[] COLORS = {
        Color.RED, Color.GREEN, Color.BLUE, Color.CYAN, Color.YELLOW
    };

    private final AnimatorScaleRule mAnimatorScale = new AnimatorScaleRule(1f);

    private final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Rule public final TestRule mRules = RuleChain.outerRule(mAnimatorScale).around(mActivity);

    @Test
    public void allNineOrderedPairingsDrawTheSameLogicalSceneOnInitialScrollAndReverse() {
        for (final Kind foreground : Kind.values()) {
            for (final Kind background : Kind.values()) {
                mActivity.getScenario().onActivity(new BandTrial(foreground, background));
            }
        }
    }

    @Test
    public void twoDifferentCircularPatternsAgreeAfterAJumpAcrossASparseGroupAndAPartialTail() {
        mActivity.getScenario().onActivity(new SparseCircularTrial());
    }

    @Test
    public void unequalRowsDrawNeighborPixelsAndHoldAShortBackgroundAcrossAnOversizedForeground() {
        mActivity.getScenario().onActivity(new UnequalTrial(false));
    }

    @Test
    public void oneSceneShowsStageFillOnBothSidesAndCutsToTheLaterSceneAtTheMidpoint() {
        mActivity.getScenario().onActivity(new UnequalTrial(true));
    }

    @Test
    public void contentClampsTheFollowerAtBothEndsAndReleasesOnReversal() {
        mActivity.getScenario().onActivity(new EdgeTrial(false));
    }

    @Test
    public void guttersKeepTheFollowerCenteredThroughBothEdgeReversals() {
        mActivity.getScenario().onActivity(new EdgeTrial(true));
    }

    private enum Kind {
        LIST(R.layout.instrumented_surface_list, 1),
        GRID(R.layout.instrumented_surface_grid, 3),
        PATTERN(R.layout.instrumented_surface_pattern, 2);

        private final int mLayout;
        private final int mItems;

        Kind(final int layout, final int items) {
            mLayout = layout;
            mItems = items;
        }

        AbstractAdapterView<BaseAdapter, ?> create(
                final ParallaxView host, final boolean foreground) {
            final AbstractAdapterView<BaseAdapter, ?> plane = inflate(host, mLayout);
            if (plane instanceof GridPatternView) {
                final GridPatternView<?> pattern = (GridPatternView<?>) plane;
                pattern.addGridPatternGroupDefinition(
                        Arrays.asList(
                                new GridPatternItemDefinition(0, 0, 1, 1),
                                new GridPatternItemDefinition(0, 1, 1, 1)));
            }
            plane.setAdapter(new Rows(new int[] {100}, 18 * mItems, mItems, foreground));
            return plane;
        }
    }

    private static AbstractAdapterView<BaseAdapter, ?> inflate(
            final ParallaxView host, final int layout) {
        final View view = LayoutInflater.from(host.getContext()).inflate(layout, host, false);
        return view.findViewById(R.id.parchment_view);
    }

    private static void mount(final HarnessActivity activity, final ParallaxView host) {
        mount(activity, host, WIDTH);
    }

    private static void mount(
            final HarnessActivity activity, final ParallaxView host, final int width) {
        activity.content().removeAllViews();
        activity.content().addView(host, new FrameLayout.LayoutParams(width, HEIGHT));
        host.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(HEIGHT, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, width, HEIGHT);
    }

    private static Bitmap pixels(final ParallaxView host) {
        final Bitmap image = Bitmap.createBitmap(host.getWidth(), HEIGHT, Bitmap.Config.ARGB_8888);
        host.draw(new Canvas(image));
        return image;
    }

    private static boolean systemReducesMotion(final View host) {
        return Settings.Global.getFloat(
                        host.getContext().getContentResolver(),
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f)
                == 0f;
    }

    private static final class BandTrial
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Kind mFront;
        private final Kind mBack;

        BandTrial(final Kind front, final Kind back) {
            mFront = front;
            mBack = back;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final ParallaxView host = new ParallaxView(activity);
            final AbstractAdapterView<BaseAdapter, ?> back = mBack.create(host, false);
            final AbstractAdapterView<BaseAdapter, ?> front = mFront.create(host, true);
            host.addView(back);
            host.addView(front);
            mount(activity, host);
            assertBands(host, 0);
            assertEquals(-130, front.scrollForInput(-130));
            assertBands(host, 130);
            assertEquals(130, front.scrollForInput(130));
            assertBands(host, 0);
            assertEquals(
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                    back.getImportantForAccessibility());
        }

        private void assertBands(final ParallaxView host, final int offset) {
            final Bitmap image = pixels(host);
            assertFalse(
                    "AnimatorScaleRule must keep system animations active",
                    systemReducesMotion(host));
            for (int y = 0; y < HEIGHT; y += 11) {
                final int scene = (y + offset) / 100;
                assertEquals(
                        mFront + "/" + mBack + " at " + y, COLORS[scene], image.getPixel(40, y));
            }
            image.recycle();
        }
    }

    private static final class UnequalTrial
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final boolean mSingle;

        UnequalTrial(final boolean single) {
            mSingle = single;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final ParallaxView host = new ParallaxView(activity);
            host.setBackgroundColor(Color.BLACK);
            if (mSingle)
                host.setOptions(
                        new ParallaxOptions.Builder()
                                .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                                .build());
            final AbstractAdapterView<BaseAdapter, ?> back =
                    inflate(host, R.layout.instrumented_parallax_list);
            final AbstractAdapterView<BaseAdapter, ?> front =
                    inflate(host, R.layout.instrumented_parallax_list);
            final Rows background = new Rows(BACK, BACK.length, 1, false);
            assertFalse(
                    "AnimatorScaleRule must keep system animations active",
                    systemReducesMotion(host));
            final boolean isolated = mSingle;
            back.setAdapter(background);
            front.setAdapter(new Rows(FRONT, FRONT.length, 1, true));
            host.addView(back);
            host.addView(front);
            mount(activity, host);
            assertEquals(-130, front.scrollForInput(-130));
            final Bitmap handoff = pixels(host);
            assertEquals(isolated ? Color.GREEN : Color.RED, handoff.getPixel(50, 0));
            handoff.recycle();
            assertEquals(-390, front.scrollForInput(-390));
            final Bitmap entry = pixels(host);
            assertEquals(isolated ? Color.BLACK : Color.GREEN, entry.getPixel(50, 40));
            assertEquals(Color.BLACK, entry.getPixel(50, 80));
            assertEquals(Color.BLUE, entry.getPixel(50, 90));
            assertEquals(Color.BLUE, entry.getPixel(50, 209));
            assertEquals(Color.BLACK, entry.getPixel(50, 210));
            assertEquals(isolated ? Color.BLACK : Color.CYAN, entry.getPixel(50, 250));
            final int binds = background.mBinds;
            assertEquals(-240, front.scrollForInput(-240));
            final Bitmap exit = pixels(host);
            assertTrue(entry.sameAs(exit));
            assertEquals(binds, background.mBinds);
            assertEquals(240, front.scrollForInput(240));
            final Bitmap reverse = pixels(host);
            assertTrue(entry.sameAs(reverse));
            entry.recycle();
            exit.recycle();
            reverse.recycle();
        }
    }

    private static final class EdgeTrial
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private static final int PAGE = 192;
        private static final int ART = 144;
        private final boolean mGutters;

        EdgeTrial(final boolean gutters) {
            mGutters = gutters;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final ParallaxView host = new ParallaxView(activity);
            host.setBackgroundColor(Color.BLACK);
            if (mGutters) {
                host.setOptions(
                        new ParallaxOptions.Builder().edges(ParallaxOptions.Edges.GUTTERS).build());
            }
            final ListView<BaseAdapter> back =
                    new ListView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
            final ListView<BaseAdapter> front =
                    new ListView<>(activity, Orientation.horizontal, SnapPosition.onScreen);
            back.setAdapter(new Rows(ART, false));
            front.setAdapter(new Rows(PAGE, true));
            host.addView(back);
            host.addView(front);
            mount(activity, host, PAGE);
            assertTrue(host.isAttachedToWindow());
            assertFalse(systemReducesMotion(host));

            // Cross each clamp by one pixel and reverse. The interior repeats 0..4, 96, 192, 96
            // relative to page two so the half-pixel rounding is observable away from both clamps.
            final int[] stops = {
                0, 31, 32, 33, 32, 31, 33, 192, 193, 194, 195, 196, 288, 384, 288, 735, 736, 737,
                768, 737, 736, 735, 736, 735, 384, 288, 196, 195, 194, 193, 192, 33, 32, 31, 0
            };
            final int end = COLORS.length * ART - PAGE;
            int previous = 0;
            for (final int stop : stops) {
                final int delta = stop - previous;
                assertEquals("leader travel to " + stop, delta, front.scrollByPixels(delta));
                previous = stop;
                final int aligned = Math.round((float) stop * ART / PAGE) - (PAGE - ART) / 2;
                final int offset = mGutters ? aligned : Math.max(0, Math.min(end, aligned));
                assertEquals("leader offset", stop, stripOffset(front, PAGE));
                assertEquals("follower at " + stop, offset, stripOffset(back, ART));
                final Bitmap frame = pixels(host);
                try {
                    for (int x = 0; x < PAGE; x++) {
                        final int art = offset + x;
                        final int expected =
                                art < 0 || art >= COLORS.length * ART
                                        ? Color.BLACK
                                        : COLORS[art / ART];
                        assertEquals(
                                "leader " + stop + ", x " + x,
                                expected,
                                frame.getPixel(x, HEIGHT / 2));
                    }
                } finally {
                    frame.recycle();
                }
            }
        }

        private static int stripOffset(final ListView<BaseAdapter> plane, final int extent) {
            assertTrue(plane.getChildCount() > 0);
            final View first = plane.getChildAt(0);
            return plane.getPositionForView(first) * extent - first.getLeft();
        }
    }

    private static final class SparseCircularTrial
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        @Override
        public void perform(final HarnessActivity activity) {
            final ParallaxView host = new ParallaxView(activity);
            final AbstractAdapterView<BaseAdapter, ?> front =
                    inflate(host, R.layout.instrumented_parallax_circular_pattern);
            final AbstractAdapterView<BaseAdapter, ?> back =
                    inflate(host, R.layout.instrumented_surface_pattern);
            ((GridPatternView<?>) front)
                    .addGridPatternGroupDefinition(
                            Arrays.asList(
                                    new GridPatternItemDefinition(0, 0, 2, 1),
                                    new GridPatternItemDefinition(0, 1, 2, 1)));
            ((GridPatternView<?>) back)
                    .addGridPatternGroupDefinition(
                            Arrays.asList(
                                    new GridPatternItemDefinition(0, 0, 1, 1),
                                    new GridPatternItemDefinition(0, 1, 1, 1),
                                    new GridPatternItemDefinition(5, 0, 1, 2)));
            front.setAdapter(new Rows(new int[] {100}, 9, 2, true));
            back.setAdapter(new Rows(new int[] {100}, 14, 3, false));
            host.addView(back);
            host.addView(front);
            host.setBackgroundColor(Color.BLACK);
            mount(activity, host);
            final Bitmap origin = pixels(host);
            assertEquals(-937, front.scrollForInput(-937));
            final Bitmap jump = pixels(host);
            assertEquals(937, front.scrollForInput(937));
            final Bitmap reversed = pixels(host);
            assertTrue("circular reversal restores the origin", origin.sameAs(reversed));
            boolean sawTile = false;
            boolean sawGap = false;
            for (int i = 0; i < 15; i++) {
                assertEquals(-60, front.scrollForInput(-60));
                final Bitmap frame = pixels(host);
                for (int y = 0; y < HEIGHT; y += 17) {
                    if (frame.getPixel(40, y) == Color.BLACK) sawGap = true;
                    else sawTile = true;
                }
                frame.recycle();
            }
            assertEquals(-37, front.scrollForInput(-37));
            final Bitmap gradual = pixels(host);
            assertTrue("destination of sparse circular jump", jump.sameAs(gradual));
            assertTrue("painted tiles", sawTile);
            assertTrue("stage is visible in sparse groups", sawGap);
            origin.recycle();
            jump.recycle();
            reversed.recycle();
            gradual.recycle();
        }
    }

    private static final class Rows extends BaseAdapter implements ItemExtentProvider {
        private final int[] mSizes;
        private final int mCount;
        private final int mItems;
        private final boolean mForeground;
        private boolean mHorizontal;
        private int mBinds;

        Rows(final int pageWidth, final boolean foreground) {
            this(new int[] {pageWidth}, COLORS.length, 1, foreground);
            mHorizontal = true;
        }

        Rows(final int[] sizes, final int count, final int items, final boolean foreground) {
            mSizes = sizes;
            mCount = count;
            mItems = items;
            mForeground = foreground;
        }

        @Override
        public int getCount() {
            return mCount;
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
        public int getItemExtent(
                final int position, final ViewGroup viewport, final boolean vertical) {
            return mSizes[position % mSizes.length];
        }

        @Override
        public View getView(final int position, final View reusable, final ViewGroup parent) {
            mBinds++;
            final View row = reusable == null ? new View(parent.getContext()) : reusable;
            final int size = mSizes[position % mSizes.length];
            final int match = ViewGroup.LayoutParams.MATCH_PARENT;
            row.setLayoutParams(
                    new ViewGroup.LayoutParams(
                            mHorizontal ? size : match, mHorizontal ? match : size));
            if (mHorizontal) row.setMinimumWidth(size);
            else row.setMinimumHeight(size);
            row.setBackgroundColor(
                    mForeground ? Color.TRANSPARENT : COLORS[(position / mItems) % COLORS.length]);
            return row;
        }
    }
}
