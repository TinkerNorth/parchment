// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.sample;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.util.Size;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.BitSet;
import mobi.parchment.ParallaxGalleryActivity;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ArtworkSceneInstrumentedTest {
    @Test
    public void contactSheetsDisplaysTheCorrectPrintAndLabelsAfterBothEdgeJumps() {
        final Intent intent =
                SampleNavigator.intent(
                        ApplicationProvider.getApplicationContext(),
                        SampleDestination.atlas(AtlasWalk.CONTACT_SHEETS));
        try (ActivityScenario<ParallaxGalleryActivity> scene = ActivityScenario.launch(intent)) {
            awaitPrint(scene, 0);
            scene.onActivity(new Jump(1));
            awaitPrint(scene, 1);
            scene.onActivity(new Jump(8));
            awaitPrint(scene, CoastalCatalog.SCENE_COUNT - 1);
            scene.onActivity(new Jump(-8));
            awaitPrint(scene, 0);
        }
    }

    private static void awaitPrint(
            final ActivityScenario<ParallaxGalleryActivity> scene, final int expected) {
        final ReadSheet read = new ReadSheet(expected);
        final long deadline = SystemClock.uptimeMillis() + 5000;
        do {
            scene.onActivity(read);
            if (read.mLoaded) return;
            SystemClock.sleep(30);
        } while (SystemClock.uptimeMillis() < deadline);
        throw new AssertionError(
                "No visible print for scene " + expected + " at position " + read.mPosition);
    }

    private static final class Jump
            implements ActivityScenario.ActivityAction<ParallaxGalleryActivity> {
        private final int mViewports;

        Jump(final int viewports) {
            mViewports = viewports;
        }

        @Override
        public void perform(final ParallaxGalleryActivity activity) {
            final AbstractAdapterView<?, ?> front = activity.findViewById(R.id.atlas_foreground);
            final int consumed = front.scrollByPixels(mViewports * front.getHeight());
            assertTrue(mViewports * consumed > 0);
        }
    }

    private static final class ReadSheet
            implements ActivityScenario.ActivityAction<ParallaxGalleryActivity> {
        private final int mExpected;
        private boolean mLoaded;
        private int mPosition = -1;

        ReadSheet(final int expected) {
            mExpected = expected;
        }

        @Override
        public void perform(final ParallaxGalleryActivity activity) {
            final AbstractAdapterView<?, ?> back = activity.findViewById(R.id.atlas_background);
            final Size size = CoastalCatalog.sourceSize(CoastalCatalog.artwork(mExpected));
            final String[] names = activity.getResources().getStringArray(R.array.atlas_places);
            final String[] details = activity.getResources().getStringArray(R.array.atlas_details);
            final BitSet visible = new BitSet(CoastalCatalog.TILES);
            final Rect bounds = new Rect();
            for (int index = 0; index < back.getChildCount(); index++) {
                final ViewGroup row = (ViewGroup) back.getChildAt(index);
                final CoastImage image = (CoastImage) row.getChildAt(0);
                if (!row.getGlobalVisibleRect(bounds)) continue;
                if (!image.isShown() || !image.getGlobalVisibleRect(bounds)) return;
                mPosition = back.getPositionForView(row);
                if (mPosition < 0
                        || mPosition / CoastalCatalog.TILES != mExpected
                        || !(image.getDrawable() instanceof BitmapDrawable)) return;
                final Bitmap bitmap = ((BitmapDrawable) image.getDrawable()).getBitmap();
                // The first and last prints differ by just one pixel at half resolution.
                // Allow decoder rounding only when the sampled width is fractional.
                final long scaledWidth = (long) size.getWidth() * bitmap.getHeight();
                assertEquals(
                        "print aspect at " + mPosition,
                        (double) scaledWidth / size.getHeight(),
                        bitmap.getWidth(),
                        scaledWidth % size.getHeight() == 0 ? 0.0 : 1.0);
                final int member = mPosition % CoastalCatalog.TILES;
                final String label =
                        member == 0
                                ? names[mExpected]
                                : details[
                                        mExpected * CoastalCatalog.DETAILS_PER_SCENE + member - 1];
                final TextView mark = (TextView) row.getChildAt(1);
                assertTrue(mark.isShown());
                assertEquals(label, mark.getText().toString());
                assertFalse("Duplicate tile " + mPosition, visible.get(member));
                visible.set(member);
            }
            // The sheet is four columns by five rows. Narrow viewports can show all three
            // tiles together. A short landscape viewport can clip an entire row.
            final boolean fits = back.getHeight() * 4 >= back.getWidth() * 5;
            mLoaded = fits ? visible.cardinality() == CoastalCatalog.TILES : !visible.isEmpty();
        }
    }
}
