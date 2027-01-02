// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.os.CancellationSignal;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.ScrollCaptureSession;
import android.view.Surface;
import android.view.View;
import android.widget.Adapter;
import android.widget.FrameLayout;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import mobi.parchment.widget.adapterview.SharedTestAdapters.FixedRows;
import mobi.parchment.widget.adapterview.SharedTestViews.VerticalListView;
import mobi.parchment.widget.adapterview.listview.ListLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "mdpi")
public final class CollectionScrollCaptureTest {
    private static final int VIEWPORT_W = 200;
    private static final int VIEWPORT_H = 300;
    private static final int ROW_H = 100;

    private ActivityController<Activity> mController;
    private Activity mActivity;
    private FrameLayout mRoot;

    @Before
    public void setUp() {
        mController = Robolectric.buildActivity(Activity.class).setup();
        mActivity = mController.get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        ParchmentViewTestFixtures.closeActivity(mController);
    }

    @Test
    public void searchHandlesCanceledCircularNonScrollablePaddingAndClipBounds() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        CollectionScrollCapture.install(list);
        list.setAdapter(FixedRows.stable(20, VIEWPORT_W, ROW_H).withContext(mActivity));
        mount(list, VIEWPORT_W, VIEWPORT_H);

        final CollectionScrollCapture capture = new CollectionScrollCapture(list);

        // Canceled signal invokes nothing.
        final CancellationSignal canceled = new CancellationSignal();
        canceled.cancel();
        final AtomicReference<Rect> result = new AtomicReference<>();
        capture.onScrollCaptureSearch(canceled, result::set);
        assertThat(result.get()).isNull();

        // Normal vertically scrollable list returns padded bounds.
        list.setPadding(10, 20, 10, 20);
        ParchmentViewTestFixtures.layoutExactly(list, VIEWPORT_W, VIEWPORT_H);
        capture.onScrollCaptureSearch(new CancellationSignal(), result::set);
        assertThat(result.get()).isEqualTo(new Rect(10, 20, 190, 280));

        // Clip bounds intersecting visible area narrow the returned rect.
        list.setClipBounds(new Rect(30, 40, 150, 200));
        capture.onScrollCaptureSearch(new CancellationSignal(), result::set);
        assertThat(result.get()).isEqualTo(new Rect(30, 40, 150, 200));

        // Disjoint clip bounds yield an empty rect.
        list.setClipBounds(new Rect(500, 500, 600, 600));
        capture.onScrollCaptureSearch(new CancellationSignal(), result::set);
        assertThat(result.get().isEmpty()).isTrue();
        list.setClipBounds(null);

        // Padding consuming the entire viewport yields an empty rect.
        list.setPadding(VIEWPORT_W, 0, 0, 0);
        ParchmentViewTestFixtures.layoutExactly(list, VIEWPORT_W, VIEWPORT_H);
        capture.onScrollCaptureSearch(new CancellationSignal(), result::set);
        assertThat(result.get().isEmpty()).isTrue();
        list.setPadding(0, 0, 0, 0);
        ParchmentViewTestFixtures.layoutExactly(list, VIEWPORT_W, VIEWPORT_H);

        // Non-scrollable short list yields an empty rect.
        list.setAdapter(FixedRows.stable(1, VIEWPORT_W, ROW_H).withContext(mActivity));
        ParchmentViewTestFixtures.layoutExactly(list, VIEWPORT_W, VIEWPORT_H);
        capture.onScrollCaptureSearch(new CancellationSignal(), result::set);
        assertThat(result.get().isEmpty()).isTrue();

        // Circular list yields an empty rect even when vertically scrollable.
        final CircularVerticalList circular = new CircularVerticalList(mActivity);
        circular.setAdapter(FixedRows.stable(20, VIEWPORT_W, ROW_H).withContext(mActivity));
        mount(circular, VIEWPORT_W, VIEWPORT_H);
        new CollectionScrollCapture(circular)
                .onScrollCaptureSearch(new CancellationSignal(), result::set);
        assertThat(result.get().isEmpty()).isTrue();
    }

    @Test
    public void imageRequestScrollsCapturesTilesAndRestoresOriginalPositionOnEnd() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final FixedRows adapter = FixedRows.stable(30, VIEWPORT_W, ROW_H).withContext(mActivity);
        list.setAdapter(adapter);
        final ShelfStateStore store = new ShelfStateStore();
        store.bind(1L, list, adapter);
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(200);
        final int initialFirst = list.getFirstVisiblePosition();
        assertThat(initialFirst).isEqualTo(2);

        final SurfaceTexture texture = new SurfaceTexture(1);
        final DrawingSurface surface = new DrawingSurface(texture);
        try {
            final ScrollCaptureSession session =
                    new ScrollCaptureSession(
                            surface, new Rect(0, 0, VIEWPORT_W, VIEWPORT_H), new Point(0, 0));
            final CollectionScrollCapture capture = new CollectionScrollCapture(list);

            // Canceled start does nothing.
            final CancellationSignal canceled = new CancellationSignal();
            canceled.cancel();
            final AtomicBoolean started = new AtomicBoolean();
            capture.onScrollCaptureStart(session, canceled, () -> started.set(true));
            assertThat(started.get()).isFalse();

            // Normal start captures anchor.
            final CancellationSignal signal = new CancellationSignal();
            capture.onScrollCaptureStart(session, signal, () -> started.set(true));
            assertThat(started.get()).isTrue();

            // Request below viewport scrolls forward and draws into valid surface.
            final AtomicReference<Rect> tile = new AtomicReference<>();
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 300, VIEWPORT_W, 500), tile::set);
            assertThat(tile.get()).isEqualTo(new Rect(0, 300, VIEWPORT_W, 500));
            assertThat(surface.mUnlockCount).isEqualTo(1);
            assertThat(list.getFirstVisiblePosition()).isGreaterThan(initialFirst);

            // Out-of-bounds horizontal request produces empty captured rect without drawing.
            capture.onScrollCaptureImageRequest(
                    session,
                    signal,
                    new Rect(VIEWPORT_W + 10, 300, VIEWPORT_W + 50, 400),
                    tile::set);
            assertThat(tile.get().isEmpty()).isTrue();

            // Far-below unreachable request produces top >= bottom -> empty rect.
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 10_000, VIEWPORT_W, 10_300), tile::set);
            assertThat(tile.get().isEmpty()).isTrue();

            // Request back toward top exercises negative displacement and restores on end.
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 0, VIEWPORT_W, 100), tile::set);
            assertThat(tile.get().isEmpty()).isFalse();

            final AtomicBoolean ended = new AtomicBoolean();
            capture.onScrollCaptureEnd(() -> ended.set(true));
            assertThat(ended.get()).isTrue();
            assertThat(list.getFirstVisiblePosition()).isEqualTo(initialFirst);

            // Repeated end after session cleared is a safe no-op.
            ended.set(false);
            capture.onScrollCaptureEnd(() -> ended.set(true));
            assertThat(ended.get()).isTrue();
        } finally {
            surface.release();
            texture.release();
        }
    }

    @Test
    public void inPlaceNotifyDataSetChangedStopsImageRequestsAndRestoresOriginalItemById() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final FixedRows adapter =
                FixedRows.stable(30, VIEWPORT_W, ROW_H).withFirstId(100L).withContext(mActivity);
        list.setAdapter(adapter);
        mount(list, VIEWPORT_W, VIEWPORT_H);
        list.scrollByPixels(200);
        assertThat(list.getFirstVisiblePosition()).isEqualTo(2);
        final long originalId = adapter.getItemId(2);
        assertThat(originalId).isEqualTo(102L);

        final SurfaceTexture texture = new SurfaceTexture(2);
        final DrawingSurface surface = new DrawingSurface(texture);
        try {
            final ScrollCaptureSession session =
                    new ScrollCaptureSession(
                            surface, new Rect(0, 0, VIEWPORT_W, VIEWPORT_H), new Point(0, 0));
            final CollectionScrollCapture capture = new CollectionScrollCapture(list);
            final CancellationSignal signal = new CancellationSignal();
            capture.onScrollCaptureStart(session, signal, () -> {});

            // Move the viewport via scroll capture so mMoved becomes true.
            final AtomicReference<Rect> tile = new AtomicReference<>();
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 400, VIEWPORT_W, 600), tile::set);
            assertThat(tile.get().isEmpty()).isFalse();
            assertThat(list.getFirstVisiblePosition()).isGreaterThan(2);

            // Prepend one item on the SAME stable-ID adapter (originalId 102 moves from pos 2 to
            // pos 3) and notifyDataSetChanged() so bindingGeneration advances.
            adapter.mFirstId = 99L;
            adapter.mCount = 31;
            adapter.notifyDataSetChanged();
            ParchmentViewTestFixtures.layoutExactly(list, VIEWPORT_W, VIEWPORT_H);

            // Further image requests stop because bindingGeneration changed.
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 0, VIEWPORT_W, 100), tile::set);
            assertThat(tile.get().isEmpty()).isTrue();

            // Ending scroll capture intentionally restores the user to the original item by stable
            // ID (now at position 3) as long as the same adapter remains attached.
            final AtomicBoolean ended = new AtomicBoolean();
            capture.onScrollCaptureEnd(() -> ended.set(true));
            assertThat(ended.get()).isTrue();
            assertThat(adapter.getItemId(3)).isEqualTo(originalId);
            assertThat(list.getFirstVisiblePosition()).isEqualTo(3);
        } finally {
            surface.release();
            texture.release();
        }
    }

    @Test
    public void imageRequestGuardsCanceledWrongSessionDetachedEmptyNullCanvasAndAdapterSwap() {
        final VerticalListView<Adapter> list = new VerticalListView<>(mActivity);
        final FixedRows adapterA = FixedRows.stable(30, VIEWPORT_W, ROW_H).withContext(mActivity);
        list.setAdapter(adapterA);
        mount(list, VIEWPORT_W, VIEWPORT_H);

        final SurfaceTexture texture = new SurfaceTexture(3);
        final DrawingSurface surface = new DrawingSurface(texture);
        final DrawingSurface otherSurface = new DrawingSurface(texture);
        final DrawingSurface nullCanvasSurface = new DrawingSurface(texture);
        nullCanvasSurface.mReturnNullCanvas = true;
        try {
            final ScrollCaptureSession session =
                    new ScrollCaptureSession(
                            surface, new Rect(0, 0, VIEWPORT_W, VIEWPORT_H), new Point(0, 0));
            final ScrollCaptureSession otherSession =
                    new ScrollCaptureSession(
                            otherSurface, new Rect(0, 0, VIEWPORT_W, VIEWPORT_H), new Point(0, 0));
            final ScrollCaptureSession nullCanvasSession =
                    new ScrollCaptureSession(
                            nullCanvasSurface,
                            new Rect(0, 0, VIEWPORT_W, VIEWPORT_H),
                            new Point(0, 0));

            final CollectionScrollCapture capture = new CollectionScrollCapture(list);
            final AtomicReference<Rect> result = new AtomicReference<>();

            // Canceled image request does not invoke complete.
            final CancellationSignal canceled = new CancellationSignal();
            canceled.cancel();
            capture.onScrollCaptureImageRequest(
                    session, canceled, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            assertThat(result.get()).isNull();

            // Before start (mSession == null) returns empty.
            final CancellationSignal signal = new CancellationSignal();
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            assertThat(result.get().isEmpty()).isTrue();

            // Wrong session, null session, empty request, invalid surface all return empty.
            capture.onScrollCaptureStart(session, signal, () -> {});
            capture.onScrollCaptureImageRequest(
                    otherSession, signal, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            assertThat(result.get().isEmpty()).isTrue();
            capture.onScrollCaptureImageRequest(
                    null, signal, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            assertThat(result.get().isEmpty()).isTrue();
            capture.onScrollCaptureImageRequest(session, signal, new Rect(), result::set);
            assertThat(result.get().isEmpty()).isTrue();

            // Surface returning null canvas yields empty rect.
            final CollectionScrollCapture nullCapture = new CollectionScrollCapture(list);
            nullCapture.onScrollCaptureStart(nullCanvasSession, signal, () -> {});
            nullCapture.onScrollCaptureImageRequest(
                    nullCanvasSession, signal, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            assertThat(result.get().isEmpty()).isTrue();
            nullCapture.onScrollCaptureEnd(() -> {});

            // Move once, then swap adapter while still attached: end skips restore cleanly.
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 400, VIEWPORT_W, 500), result::set);
            list.setAdapter(FixedRows.stable(10, VIEWPORT_W, ROW_H).withContext(mActivity));
            ParchmentViewTestFixtures.layoutExactly(list, VIEWPORT_W, VIEWPORT_H);
            list.scrollToPosition(5);
            ParchmentViewTestFixtures.layoutExactly(list, VIEWPORT_W, VIEWPORT_H);
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            assertThat(result.get().isEmpty()).isTrue();
            capture.onScrollCaptureEnd(() -> {});
            assertThat(list.getFirstVisiblePosition()).isEqualTo(5);

            // Detached host also skips restore on end.
            capture.onScrollCaptureStart(session, signal, () -> {});
            capture.onScrollCaptureImageRequest(
                    session, signal, new Rect(0, 0, VIEWPORT_W, 100), result::set);
            mRoot.removeView(list);
            capture.onScrollCaptureEnd(() -> {});
        } finally {
            nullCanvasSurface.release();
            otherSurface.release();
            surface.release();
            texture.release();
        }
    }

    private void mount(final View view, final int width, final int height) {
        ParchmentViewTestFixtures.mountAndLayout(mRoot, view, width, height);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static final class DrawingSurface extends Surface {
        final Canvas mCanvas = new Canvas();
        boolean mReturnNullCanvas;
        int mUnlockCount;

        DrawingSurface(final SurfaceTexture surfaceTexture) {
            super(surfaceTexture);
        }

        @Override
        public boolean isValid() {
            return true;
        }

        @Override
        public Canvas lockHardwareCanvas() {
            return mReturnNullCanvas ? null : mCanvas;
        }

        @Override
        public void unlockCanvasAndPost(final Canvas canvas) {
            mUnlockCount++;
        }
    }

    private static final class CircularVerticalList extends ListView<Adapter> {
        CircularVerticalList(final Context context) {
            super(context);
        }

        @Override
        protected AdapterViewInitializer<View> getAdapterViewInitializer(
                final Context context, final AttributeSet attributes) {
            final AdapterViewManager recycler = new AdapterViewManager();
            final LayoutManagerAttributes layoutAttributes =
                    new LayoutManagerAttributes(
                            true,
                            false,
                            false,
                            0,
                            SnapPosition.onScreen,
                            false,
                            0,
                            false,
                            false,
                            true);
            final ListLayoutManager layout =
                    new ListLayoutManager(this, this, recycler, layoutAttributes);
            return createAdapterViewInitializer(context, false, recycler, layout, true, null, 0);
        }
    }
}
