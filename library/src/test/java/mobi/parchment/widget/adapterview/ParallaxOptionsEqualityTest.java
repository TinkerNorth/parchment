// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Objects;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class ParallaxOptionsEqualityTest {
    private static final int VIEWPORT_SIZE = 200;
    private static final int ROW_HEIGHT = 100;
    private static final int ITEM_COUNT = 6;

    private Activity mActivity;
    private FrameLayout mRoot;
    private CountingParallaxStage mStage;

    @Before
    public void setUp() {
        mActivity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        mRoot = new FrameLayout(mActivity);
        mActivity.setContentView(mRoot);
    }

    @After
    public void tearDown() {
        if (mStage != null) {
            mStage.setHardwareBackgroundPlaneEnabled(false);
            if (mStage.getParent() instanceof ViewGroup) {
                ((ViewGroup) mStage.getParent()).removeView(mStage);
            }
            mStage = null;
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void parallaxSceneMap_keyMaps_equalRegardlessOfOrderAndDifferOnMismatch() {
        final ParallaxSceneMap first =
                new ParallaxSceneMap(new long[] {10L, 20L, 30L}, new long[] {100L, 200L, 300L});
        final ParallaxSceneMap reordered =
                new ParallaxSceneMap(new long[] {30L, 10L, 20L}, new long[] {300L, 100L, 200L});
        final ParallaxSceneMap differentTarget =
                new ParallaxSceneMap(new long[] {10L, 20L, 30L}, new long[] {100L, 999L, 300L});
        final ParallaxSceneMap shorter =
                new ParallaxSceneMap(new long[] {10L, 20L}, new long[] {100L, 200L});
        final ParallaxSceneMap emptyKeys = new ParallaxSceneMap(new long[0], new long[0]);
        final ParallaxSceneMap emptyPositions = ParallaxSceneMap.byPosition(new int[0]);

        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(reordered);
        assertThat(first.hashCode()).isEqualTo(reordered.hashCode());
        assertThat(first).isNotEqualTo(differentTarget);
        assertThat(first).isNotEqualTo(shorter);
        assertThat(emptyKeys).isNotEqualTo(emptyPositions);
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("not a map");
    }

    @Test
    public void parallaxSceneMap_positionalMaps_equalOnSameOrdinalsAndDifferOnMismatch() {
        final int[] raw = new int[] {0, -1, 2};
        final ParallaxSceneMap first = ParallaxSceneMap.byPosition(raw);
        raw[1] = 1;
        final ParallaxSceneMap rebuilt = ParallaxSceneMap.byPosition(new int[] {0, -1, 2});
        final ParallaxSceneMap modified = ParallaxSceneMap.byPosition(new int[] {0, 1, 2});
        final ParallaxSceneMap shorter = ParallaxSceneMap.byPosition(new int[] {0, -1});

        assertThat(first).isEqualTo(rebuilt);
        assertThat(first.hashCode()).isEqualTo(rebuilt.hashCode());
        assertThat(first).isNotEqualTo(modified);
        assertThat(first).isNotEqualTo(shorter);
    }

    @Test
    public void parallaxOptions_allTenFieldsContributeToValueEqualityAndHashCode() {
        final ParallaxOptions rebuiltDefault = new ParallaxOptions.Builder().build();
        assertThat(rebuiltDefault).isEqualTo(ParallaxOptions.DEFAULT);
        assertThat(rebuiltDefault.hashCode()).isEqualTo(ParallaxOptions.DEFAULT.hashCode());

        final ParallaxOptions first = customizedBuilder().build();
        final ParallaxOptions identical = customizedBuilder().build();
        assertThat(first).isEqualTo(first);
        assertThat(first).isEqualTo(identical);
        assertThat(first.hashCode()).isEqualTo(identical.hashCode());
        assertThat(first).isNotEqualTo(null);
        assertThat(first).isNotEqualTo("not options");

        assertThat(first)
                .isNotEqualTo(
                        customizedBuilder()
                                .presentation(ParallaxOptions.Presentation.STRIP)
                                .build());
        assertThat(first)
                .isNotEqualTo(
                        customizedBuilder().alignment(ParallaxOptions.Alignment.START).build());
        assertThat(first)
                .isNotEqualTo(
                        customizedBuilder().edges(ParallaxOptions.Edges.ENDS_TOGETHER).build());
        assertThat(first)
                .isNotEqualTo(customizedBuilder().underfill(ParallaxOptions.Gravity.END).build());
        assertThat(first)
                .isNotEqualTo(customizedBuilder().fallback(ParallaxOptions.Fallback.LOCAL).build());
        assertThat(first).isNotEqualTo(customizedBuilder().seam(ParallaxOptions.Seam.HOLD).build());
        assertThat(first)
                .isNotEqualTo(customizedBuilder().interior(ParallaxOptions.Interior.PAN).build());
        assertThat(first)
                .isNotEqualTo(customizedBuilder().curve(ParallaxOptions.Curve.LINEAR).build());
        assertThat(first).isNotEqualTo(customizedBuilder().handoff(0.75).build());
        assertThat(first)
                .isNotEqualTo(
                        customizedBuilder()
                                .sceneMap(ParallaxSceneMap.byPosition(new int[] {1, 0}))
                                .build());
        assertThat(first).isNotEqualTo(customizedBuilder().sceneMap(null).build());
    }

    @Test
    public void parallaxOptions_handoffNormalizesNegativeZeroToPositiveZero() {
        final ParallaxOptions negativeZero = new ParallaxOptions.Builder().handoff(-0.0).build();
        final ParallaxOptions positiveZero = new ParallaxOptions.Builder().handoff(0.0).build();

        assertThat(negativeZero).isEqualTo(positiveZero);
        assertThat(negativeZero.hashCode()).isEqualTo(positiveZero.hashCode());
        assertThat(Double.doubleToRawLongBits(negativeZero.mHandoff))
                .isEqualTo(Double.doubleToRawLongBits(0.0));
    }

    @Test
    public void parallaxStage_valueEqualSetOptions_preservesIdentityAndSkipsDirtyResetAndLayout() {
        mStage = new CountingParallaxStage(mActivity);
        final ListView<RowsAdapter> background = inflateVerticalList();
        final ListView<RowsAdapter> foreground = inflateVerticalList();
        background.setAdapter(new RowsAdapter(ITEM_COUNT));
        foreground.setAdapter(new RowsAdapter(ITEM_COUNT));
        mStage.addView(background);
        mStage.addView(foreground);
        mRoot.addView(mStage, VIEWPORT_SIZE, VIEWPORT_SIZE);
        mStage.installHardwareParallaxBackendForTest(new StubHardwareBackend());
        mStage.setHardwareBackgroundPlaneEnabled(true);

        final ParallaxOptions initial = customizedBuilder().build();
        mStage.setOptions(initial);
        layoutStage(mStage);

        final HardwareParallaxPlane plane = mStage.hardwareParallaxPlaneForTest();
        assertThat(plane).isNotNull();
        final long configGenBefore = readConfigurationGeneration(mStage);
        final long contentGenBefore = readContentGeneration(plane);
        mStage.mRequestLayoutCalls = 0;

        final ParallaxOptions rebuilt = customizedBuilder().build();
        assertThat(rebuilt).isNotSameAs(initial);
        assertThat(rebuilt).isEqualTo(initial);

        mStage.setOptions(rebuilt);

        assertThat(mStage.getOptions()).isSameAs(rebuilt);
        assertThat(mStage.mRequestLayoutCalls).isZero();
        assertThat(mStage.isLayoutRequested()).isFalse();
        assertThat(readConfigurationGeneration(mStage)).isEqualTo(configGenBefore);
        assertThat(readContentGeneration(plane)).isEqualTo(contentGenBefore);

        final ParallaxOptions changed = customizedBuilder().handoff(0.75).build();
        mStage.setOptions(changed);

        assertThat(mStage.getOptions()).isSameAs(changed);
        assertThat(mStage.mRequestLayoutCalls).isGreaterThan(0);
        assertThat(readConfigurationGeneration(mStage)).isGreaterThan(configGenBefore);
        assertThat(readContentGeneration(plane)).isGreaterThan(contentGenBefore);

        assertThatThrownBy(new NullOptionsCall(mStage))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("options");
    }

    private static ParallaxOptions.Builder customizedBuilder() {
        return new ParallaxOptions.Builder()
                .presentation(ParallaxOptions.Presentation.ONE_SCENE)
                .alignment(ParallaxOptions.Alignment.CENTER)
                .edges(ParallaxOptions.Edges.GUTTERS)
                .underfill(ParallaxOptions.Gravity.START)
                .fallback(ParallaxOptions.Fallback.MEASURE)
                .seam(ParallaxOptions.Seam.CUT)
                .interior(ParallaxOptions.Interior.LANDMARK)
                .curve(ParallaxOptions.Curve.SMOOTHSTEP)
                .handoff(0.25)
                .sceneMap(ParallaxSceneMap.byPosition(new int[] {0, 1}));
    }

    @SuppressWarnings("unchecked") // Test helper inflating typed vertical ListView layout.
    private ListView<RowsAdapter> inflateVerticalList() {
        final ViewGroup inflated =
                (ViewGroup)
                        View.inflate(mActivity, R.layout.attribute_parsing_snap_positions, null);
        final ListView<RowsAdapter> list = inflated.findViewById(R.id.snap_position_on_screen);
        inflated.removeView(list);
        return list;
    }

    private static void layoutStage(final View view) {
        final int spec = View.MeasureSpec.makeMeasureSpec(VIEWPORT_SIZE, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec);
        view.layout(0, 0, VIEWPORT_SIZE, VIEWPORT_SIZE);
    }

    private static long readConfigurationGeneration(final ParallaxStage stage) {
        final Long generation = ReflectionHelpers.getField(stage, "mConfigurationGeneration");
        return Objects.requireNonNull(generation);
    }

    private static long readContentGeneration(final HardwareParallaxPlane plane) {
        final Long generation = ReflectionHelpers.getField(plane, "mContentGen");
        return Objects.requireNonNull(generation);
    }

    private static final class NullOptionsCall
            implements org.assertj.core.api.ThrowableAssert.ThrowingCallable {
        private final ParallaxStage mStage;

        private NullOptionsCall(final ParallaxStage stage) {
            mStage = stage;
        }

        @Override
        public void call() {
            mStage.setOptions(null);
        }
    }

    private static final class CountingParallaxStage extends ParallaxStage {
        private int mRequestLayoutCalls;

        private CountingParallaxStage(final Context context) {
            super(context);
        }

        @Override
        public void requestLayout() {
            mRequestLayoutCalls++;
            super.requestLayout();
        }
    }

    private static final class RowsAdapter extends BaseAdapter {
        private final int mCount;

        private RowsAdapter(final int count) {
            mCount = count;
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
        public boolean hasStableIds() {
            return true;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View row = convertView != null ? convertView : new View(parent.getContext());
            row.setLayoutParams(new ViewGroup.LayoutParams(VIEWPORT_SIZE, ROW_HEIGHT));
            return row;
        }
    }

    private static final class StubHardwareBackend implements HardwareParallaxPlane.Backend {
        @Override
        public boolean isBufferSupported(final int width, final int height) {
            return false;
        }

        @Override
        public boolean isHostReady(
                final ParallaxStage stage, final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            return false;
        }

        @Override
        public HardwareParallaxPlane.PlaneSurface createPlaneSurface(
                final HardwareParallaxPlane.ParallaxSurfaceHost host) {
            return null;
        }

        @Override
        public HardwareParallaxPlane.FrameTransaction createTransaction() {
            return new StubTransaction();
        }

        @Override
        public boolean applyTransactionOnDraw(
                final ParallaxStage stage,
                final HardwareParallaxPlane.FrameTransaction transaction) {
            return false;
        }

        @Override
        public HardwareParallaxPlane.BufferSlotBackend createBufferSlot(
                final int width, final int height) {
            return null;
        }

        @Override
        public void executeOnMainThread(final Runnable action) {
            action.run();
        }
    }

    private static final class StubTransaction implements HardwareParallaxPlane.FrameTransaction {
        @Override
        public void setBuffer(
                final HardwareParallaxPlane.PlaneSurface surface,
                final HardwareParallaxPlane.BufferSlotBackend slot,
                final HardwareParallaxPlane.FenceHandle acquireFence,
                final HardwareParallaxPlane.ReleaseCallback releaseCallback) {}

        @Override
        public void clearBuffer(final HardwareParallaxPlane.PlaneSurface surface) {}

        @Override
        public void setPosition(
                final HardwareParallaxPlane.PlaneSurface surface, final float x, final float y) {}

        @Override
        public void setCrop(final HardwareParallaxPlane.PlaneSurface surface, final Rect crop) {}

        @Override
        public void setVisibility(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean visible) {}

        @Override
        public void setOpaque(
                final HardwareParallaxPlane.PlaneSurface surface, final boolean opaque) {}

        @Override
        public void setDataSpaceSrgb(final HardwareParallaxPlane.PlaneSurface surface) {}

        @Override
        public void reparentNull(final HardwareParallaxPlane.PlaneSurface surface) {}

        @Override
        public void apply() {}

        @Override
        public void close() {}
    }
}
