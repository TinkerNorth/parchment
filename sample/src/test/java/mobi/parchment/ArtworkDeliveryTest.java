// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.util.Size;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ApplicationProvider;
import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.engine.cache.LruResourceCache;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.PreloadTarget;
import com.bumptech.glide.request.target.Target;
import java.util.HashMap;
import java.util.Map;
import mobi.parchment.data.ArtworkSource;
import mobi.parchment.data.CoastalCatalog;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.playground.OrientationOption;
import mobi.parchment.playground.PatternOption;
import mobi.parchment.playground.PlaygroundOptions;
import mobi.parchment.playground.Preset;
import mobi.parchment.playground.ViewKind;
import mobi.parchment.sample.R;
import mobi.parchment.ui.feature.demo.UpcomingPrints;
import mobi.parchment.ui.widget.CoastAdapter;
import mobi.parchment.ui.widget.CoastImage;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import mobi.parchment.widget.adapterview.MediaForecastSubscription;
import mobi.parchment.widget.adapterview.MediaTarget;
import mobi.parchment.widget.adapterview.OnUpcomingMediaListener;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowPausedLooper;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w320dp-h600dp-port-mdpi")
public final class ArtworkDeliveryTest implements OnUpcomingMediaListener {
    // Keep cache capacity independent of the test VM's emulated display and memory class.
    private static final int CACHE_BYTES = 16 * 1024 * 1024;
    private final Map<Integer, MediaTarget> mTargets = new HashMap<>();
    private final Deliveries mDeliveries = new Deliveries();
    private ActivityController<DemoActivity> mController;
    private AbstractAdapterView<?, ?> mHost;
    private UpcomingPrints mPrints;
    private MediaForecastSubscription mObserver;

    @Before
    public void startWithBundledImages() {
        Glide.tearDown();
        final Context app = ApplicationProvider.getApplicationContext();
        Glide.init(app, new GlideBuilder().setMemoryCache(new LruResourceCache(CACHE_BYTES)));
        Glide.with(app).addDefaultRequestListener(mDeliveries);
    }

    @After
    public void close() {
        if (mObserver != null) mObserver.close();
        if (mPrints != null) mPrints.close();
        if (mController != null) mController.pause().stop().destroy();
        Glide.tearDown();
    }

    @Test
    public void justifiedRowsUseBothPreloadedPrintsOnAdmissionAndAfterReversal() {
        open(SampleDestination.demo(Preset.justifiedPrints), false);
        admit(50, 4, 5);
        admit(160, 7, 8);
        admit(390, 9, 10);
        move(-60);
        admit(-300, 2, 3);
        admit(-240, 0, 1);
    }

    @Test
    public void mosaicPreloadsBothTileShapesAndReversesByPhysicalEdge() {
        open(SampleDestination.demo(Preset.gridPatternView), true);
        admit(400, 6, 7);
        admit(200, 11, 12);
        move(-60);
        admit(-300, 4, 5);
        admit(-240, 0, 1);
    }

    @Test
    public void magazinePreloadsTheNearestPairEvenWhenTheirPositionsAreNotAdjacent() {
        final PlaygroundOptions options =
                new PlaygroundOptions.Builder()
                        .viewKind(ViewKind.gridPatternView)
                        .orientation(OrientationOption.vertical)
                        .pattern(PatternOption.magazine)
                        .build();
        open(SampleDestination.demo(options), true);
        admit(400, 1, 2);
        admit(200, 3, 5);
    }

    @Test
    public void horizontalListWithoutMeasuredTargetsLoadsTheEnteringPrintInEitherDirection() {
        open(SampleDestination.demo(Preset.listView), true);
        assertUnknownSize(1, 2);
        move(600);
        checkPrint(2);
        move(-60);
        assertUnknownSize(0);
        move(-540);
        checkPrint(0);
    }

    @Test
    public void circularListShowsTheRightPrintAcrossBothSidesOfTheSeam() {
        open(SampleDestination.demo(Preset.circularScroll), true);
        final int last = mHost.getCount() - 1;
        final int step = tile(1).getLeft() - tile(0).getLeft();
        move(-step);
        checkPrint(last);
        move(step);
        checkPrint(0);
        move(step);
        checkPrint(1);
        move(-step);
        checkPrint(0);
        assertUnknownSize(last - 1, last - 2);
    }

    private void checkPrint(final int position) {
        final View row = tile(position);
        assertThat(row).as("print at %s", position).isNotNull();
        final CoastImage image = row.findViewById(R.id.demo_artwork);
        final Bitmap bitmap = CoastImageTest.awaitBitmap(image);
        final Size size = CoastalCatalog.sourceSize(CoastalCatalog.artwork(position));
        assertThat(bitmap.getWidth()).isEqualTo(size.getWidth());
        assertThat(bitmap.getHeight()).isEqualTo(size.getHeight());
        final TextView caption = row.findViewById(R.id.demo_caption);
        assertThat(caption.getText().toString()).isEqualTo(mHost.getAdapter().getItem(position));
    }

    private void assertUnknownSize(final Integer... positions) {
        assertThat(mTargets.keySet()).containsExactlyInAnyOrder(positions);
        for (final MediaTarget target : mTargets.values()) {
            assertThat(target.getWidthPixels()).isEqualTo(MediaTarget.UNKNOWN_SIZE);
            assertThat(target.getHeightPixels()).isEqualTo(MediaTarget.UNKNOWN_SIZE);
        }
        assertThat(mDeliveries.mPreloads).isEmpty();
    }

    // Only Justified prints installs its own preloader. Other demos use the same optional observer
    // here.
    private void open(final SampleDestination destination, final boolean installForecast) {
        final Context app = ApplicationProvider.getApplicationContext();
        mController =
                Robolectric.buildActivity(
                                DemoActivity.class, SampleNavigator.intent(app, destination))
                        .setup();
        mHost = mController.get().findViewById(R.id.parchment_view);
        if (installForecast) {
            mPrints =
                    new UpcomingPrints(
                            mHost,
                            (CoastAdapter) mHost.getAdapter(),
                            new TextView(mController.get()));
        }
        mObserver = mHost.observeUpcomingMedia(this);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void move(final int pixels) {
        assertThat(mHost.scrollByPixels(pixels)).isEqualTo(pixels);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void admit(final int pixels, final int first, final int second) {
        assertThat(mTargets.keySet()).containsExactlyInAnyOrder(first, second);
        final MediaTarget a = mTargets.get(first);
        final MediaTarget b = mTargets.get(second);
        final Bitmap aPrint = mDeliveries.await(first);
        final Bitmap bPrint = mDeliveries.await(second);
        mDeliveries.mPreloads.clear();
        assertThat(tile(first)).isNull();
        assertThat(tile(second)).isNull();
        assertThat(mHost.scrollByPixels(pixels)).isEqualTo(pixels);
        // Check before the next event loop turn, while a fresh decode would still have a
        // placeholder.
        check(a, aPrint);
        check(b, bPrint);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private View tile(final int position) {
        for (int i = 0; i < mHost.getChildCount(); i++) {
            final View view = mHost.getChildAt(i);
            if (mHost.getPositionForView(view) == position) return view;
        }
        return null;
    }

    private void check(final MediaTarget target, final Bitmap expected) {
        final View row = tile(target.getPosition());
        assertThat(row).as("admitted position %s", target.getPosition()).isNotNull();
        final CoastImage image = row.findViewById(R.id.demo_artwork);
        assertThat(image.getWidth()).isEqualTo(target.getWidthPixels());
        assertThat(image.getHeight()).isEqualTo(target.getHeightPixels());
        assertThat(image.getDrawable()).isInstanceOf(BitmapDrawable.class);
        assertThat(((BitmapDrawable) image.getDrawable()).getBitmap()).isSameAs(expected);
    }

    @Override
    public void onMediaRequested(final MediaTarget target) {
        assertThat(target.getItemId()).isEqualTo(target.getPosition());
        assertThat(mTargets.put(target.getPosition(), target)).isNull();
    }

    @Override
    public void onMediaCancelled(final MediaTarget target) {
        assertThat(mTargets.remove(target.getPosition())).isSameAs(target);
    }

    private static final class Deliveries implements RequestListener<Object> {
        private final Map<Object, Bitmap> mPreloads = new HashMap<>();

        @Override
        public boolean onResourceReady(
                final Object bitmap,
                final Object model,
                final Target<Object> target,
                final DataSource dataSource,
                final boolean first) {
            if (target instanceof PreloadTarget<?>) mPreloads.put(model, (Bitmap) bitmap);
            return false;
        }

        @Override
        public boolean onLoadFailed(
                final GlideException e,
                final Object model,
                final Target<Object> target,
                final boolean first) {
            return false;
        }

        Bitmap await(final int position) {
            final Object model =
                    ArtworkSource.model(
                            ApplicationProvider.getApplicationContext(),
                            CoastalCatalog.artwork(position));
            final ShadowPausedLooper main = (ShadowPausedLooper) shadowOf(Looper.getMainLooper());
            for (int attempt = 0; attempt < 100 && !mPreloads.containsKey(model); attempt++) {
                main.poll(50);
                main.idle();
            }
            final Bitmap bitmap = mPreloads.remove(model);
            assertThat(bitmap).as("speculative delivery of print %s", position).isNotNull();
            return bitmap;
        }
    }
}
