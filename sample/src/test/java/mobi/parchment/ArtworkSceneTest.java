// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import android.graphics.Bitmap;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.util.Size;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import java.util.HashSet;
import java.util.Set;
import mobi.parchment.data.AtlasPair;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.CellSpacingOption;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.RatioOption;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.ParallaxOptions;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h600dp-port-xhdpi")
public final class ArtworkSceneTest {
    private ActivityController<ParallaxGalleryActivity> mController;
    private AbstractAdapterView<?, ?> mFront;
    private AbstractAdapterView<?, ?> mBack;

    @Before
    public void startCold() {
        Glide.tearDown();
    }

    @After
    public void close() {
        if (mController != null) mController.pause().stop().destroy();
        Glide.tearDown();
    }

    @Test
    public void highDensityContactSheetsShareOnePrintAcrossThreeFramingsInBothDirections() {
        open(SampleDestination.atlas(AtlasWalk.CONTACT_SHEETS));
        roundTrip(new int[] {0, 3, 6, 9, 12, 15}, false);
    }

    @Test
    public void listOverMagazineDisplaysEveryCloseupThroughACutAndBack() {
        open(pair(ViewKind.listView, ViewKind.gridPatternView, ParallaxOptions.Seam.CUT));
        roundTrip(new int[] {0, 1, 6, 11, 12, 17}, true);
    }

    @Test
    public void magazineOverGridDisplaysTheRightPrintOnBothSidesOfAHeldSeam() {
        open(pair(ViewKind.gridPatternView, ViewKind.gridView, ParallaxOptions.Seam.HOLD));
        roundTrip(new int[] {0, 2, 4, 6, 8, 10}, true);
    }

    @Test
    public void gridOverListRebindsTheFullPrintThroughTheWrapInBothDirections() {
        open(pair(ViewKind.gridView, ViewKind.listView, ParallaxOptions.Seam.WRAP));
        roundTrip(new int[] {0, 1, 2, 3, 4, 5}, true);
    }

    private static SampleDestination pair(
            final ViewKind front, final ViewKind back, final ParallaxOptions.Seam seam) {
        return SampleDestination.atlas(
                new AtlasPair(
                        plane(front, true),
                        plane(back, seam == ParallaxOptions.Seam.WRAP),
                        ParallaxOptions.Presentation.ONE_SCENE,
                        ParallaxOptions.Alignment.START,
                        ParallaxOptions.Curve.LINEAR,
                        ParallaxOptions.Edges.CONTENT,
                        ParallaxOptions.Interior.PAN,
                        ParallaxOptions.Gravity.CENTER,
                        seam,
                        0.5,
                        ParallaxOptions.Fallback.MEASURE));
    }

    private static PlaygroundOptions plane(final ViewKind kind, final boolean circular) {
        return new PlaygroundOptions.Builder()
                .viewKind(kind)
                .orientation(OrientationOption.vertical)
                .ratio(RatioOption.square)
                .pattern(PatternOption.magazine)
                .cellSpacing(CellSpacingOption.none)
                .isCircularScroll(circular)
                .build();
    }

    private void open(final SampleDestination destination) {
        mController =
                Robolectric.buildActivity(
                                ParallaxGalleryActivity.class,
                                SampleNavigator.intent(
                                        ApplicationProvider.getApplicationContext(), destination))
                        .setup();
        mFront = mController.get().findViewById(R.id.atlas_foreground);
        mBack = mController.get().findViewById(R.id.atlas_background);
    }

    private void roundTrip(final int[] starts, final boolean circular) {
        final int step = mFront.getHeight() / 6;
        assertThat(step).isPositive();
        int current = 0;
        int distance = 0;
        final Set<Integer> visited = new HashSet<>();
        assertThat(scene(starts, visited)).isZero();
        for (int i = 0; i < 100; i++) {
            final int moved = mFront.scrollByPixels(step);
            if (moved == 0) break;
            distance += moved;
            final int next = scene(starts, visited);
            if (next != current) {
                assertThat(next).isEqualTo((current + 1) % CoastalCatalog.SCENE_COUNT);
                current = next;
                if (current == 0) break;
            }
        }
        assertThat(current).isEqualTo(circular ? 0 : CoastalCatalog.SCENE_COUNT - 1);
        assertThat(visited).hasSize(starts[CoastalCatalog.SCENE_COUNT]);
        visited.clear();
        assertThat(scene(starts, visited)).isEqualTo(current);
        while (distance > 0) {
            final int move = Math.min(distance, step);
            assertThat(mFront.scrollByPixels(-move)).isEqualTo(-move);
            distance -= move;
            final int next = scene(starts, visited);
            if (next != current)
                assertThat(next)
                        .isEqualTo(
                                (current + CoastalCatalog.SCENE_COUNT - 1)
                                        % CoastalCatalog.SCENE_COUNT);
            current = next;
        }
        assertThat(current).isZero();
        assertThat(visited).hasSize(starts[CoastalCatalog.SCENE_COUNT]);
    }

    private int scene(final int[] starts, final Set<Integer> visited) {
        assertThat(mBack.getChildCount()).isPositive();
        final int first = mBack.getPositionForView(mBack.getChildAt(0));
        assertThat(first).isBetween(0, mBack.getCount() - 1);
        int scene = 0;
        while (first >= starts[scene + 1]) scene++;
        final Size source = CoastalCatalog.sourceSize(CoastalCatalog.artwork(scene));
        Bitmap firstPrint = null;
        for (int i = 0; i < mBack.getChildCount(); i++) {
            final ViewGroup tile = (ViewGroup) mBack.getChildAt(i);
            final int position = mBack.getPositionForView(tile);
            assertThat(position).isBetween(starts[scene], starts[scene + 1] - 1);
            final CoastImage image = (CoastImage) tile.getChildAt(0);
            final Bitmap bitmap = CoastImageTest.awaitBitmap(image);
            assertThat(bitmap.getWidth())
                    .as("scene %s position %s", scene, position)
                    .isEqualTo(source.getWidth());
            assertThat(bitmap.getHeight()).isEqualTo(source.getHeight());
            if (firstPrint == null) firstPrint = bitmap;
            assertThat(bitmap).isSameAs(firstPrint);
            assertFraming(image, scene, position - starts[scene]);
            if (starts[scene + 1] - starts[scene] > 1) {
                TextView label = (TextView) tile.getChildAt(1);
                assertThat(label.getText().toString())
                        .isEqualTo(mBack.getAdapter().getItem(position));
            }
            visited.add(position);
        }
        return scene;
    }

    private static void assertFraming(final CoastImage image, final int scene, final int member) {
        final CoastalCatalog.Framing framing = CoastalCatalog.framing(scene, member);
        final int width = image.getDrawable().getIntrinsicWidth();
        final int height = image.getDrawable().getIntrinsicHeight();
        final Matrix matrix = image.getImageMatrix();
        final RectF print = new RectF(0, 0, width, height);
        assertThat(matrix.mapRect(print)).isTrue();

        // One axis just covers the tile before zoom. Both axes must use the same scale.
        final float zoom =
                Math.min(print.width() / image.getWidth(), print.height() / image.getHeight());
        assertThat(zoom)
                .as("zoom for scene %s member %s", scene, member)
                .isCloseTo(framing.mZoom, within(0.0001f));
        assertThat(print.width() / width).isCloseTo(print.height() / height, within(0.0001f));

        // The labeled detail stays at the same fractional position in the print and the tile.
        final float[] detail = {framing.mAcross * width, framing.mDown * height};
        matrix.mapPoints(detail);
        assertThat(detail[0])
                .as("horizontal crop for scene %s member %s", scene, member)
                .isCloseTo(framing.mAcross * image.getWidth(), within(0.01f));
        assertThat(detail[1])
                .as("vertical crop for scene %s member %s", scene, member)
                .isCloseTo(framing.mDown * image.getHeight(), within(0.01f));
    }
}
