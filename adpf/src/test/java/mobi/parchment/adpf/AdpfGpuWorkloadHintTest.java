// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.adpf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.MaskedCarouselView;
import mobi.parchment.widget.adapterview.WorkloadHintSink;
import org.assertj.core.api.ThrowableAssert;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
public final class AdpfGpuWorkloadHintTest {

    @Before
    public void setUp() {
        AdpfNativeBridge.resetNativeLoadStateForTest();
    }

    @After
    public void tearDown() {
        AdpfNativeBridge.resetNativeLoadStateForTest();
    }

    @Test
    @Config(sdk = 35)
    public void belowApi36_gpuBurstHintIsSafeNoOpNeverLoadsNativeAndRejectsNegativeDuration() {
        final AdpfWorkloadHintSink sink = AdpfWorkloadHintSink.create();
        try {
            assertThat(sink.isActive()).isFalse();
            assertThat(sink.getGpuDispatchedHintCount()).isZero();
            assertThat(sink.getGpuAcceptedHintCount()).isZero();

            assertThatThrownBy(new GpuHintCall(sink, true, -1L))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isFalse();

            sink.notifyGpuWorkloadIncrease(false, 0L);
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            assertThat(sink.getDispatchedHintCount()).isZero();
            assertThat(sink.getGpuDispatchedHintCount()).isZero();
            assertThat(sink.getGpuAcceptedHintCount()).isZero();
            assertThat(AdpfNativeBridge.wasNativeLibraryLoadAttemptedForTest()).isFalse();
        } finally {
            sink.close();
        }
    }

    @Test
    @Config(sdk = 36)
    public void api36_gpuBurstHintDispatchesReasonGpuBurstTracksCountersAndHonorsClose() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x55AA1234L;

        final AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK);
        assertThat(sink.isActive()).isTrue();

        assertThatThrownBy(new GpuHintCall(sink, true, -100L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(ops.mDispatches).isEmpty();

        // gpu=false is a no-op.
        sink.notifyGpuWorkloadIncrease(false, 8_000_000L);
        assertThat(ops.mDispatches).isEmpty();

        // CPU-only hint does not increment GPU counters.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isZero();
        assertThat(sink.getGpuAcceptedHintCount()).isZero();

        // Direct GPU burst dispatches (cpu=false, gpu=true, REASON_GPU_BURST).
        sink.notifyGpuWorkloadIncrease(true, 16_666_667L);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuAcceptedHintCount()).isEqualTo(1);
        assertDispatch(
                ops.mDispatches.get(1),
                0x55AA1234L,
                false,
                true,
                AdpfNativeBridge.REASON_GPU_BURST);

        // Permission-denied GPU burst is non-terminal and leaves GPU enabled for later bursts.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED;
        sink.notifyGpuWorkloadIncrease(true, 8_000_000L);
        assertThat(sink.isActive()).isTrue();
        assertThat(sink.getDispatchedHintCount()).isEqualTo(3);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(2);
        assertThat(sink.getGpuAcceptedHintCount()).isEqualTo(1);
        assertThat(sink.getLastResultCode())
                .isEqualTo(AdpfWorkloadHintSink.RESULT_PERMISSION_DENIED);

        // Rate-limited combined CPU+GPU hint increments GPU dispatched but not GPU accepted.
        ops.mNextResult = AdpfWorkloadHintSink.RESULT_RATE_LIMITED;
        sink.notifyWorkloadIncrease(true, true, WorkloadHintSink.Reason.FLING_START);
        assertThat(sink.getDispatchedHintCount()).isEqualTo(4);
        assertThat(sink.getAcceptedHintCount()).isEqualTo(2);
        assertThat(sink.getRateLimitedHintCount()).isEqualTo(1);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(3);
        assertThat(sink.getGpuAcceptedHintCount()).isEqualTo(1);
        assertDispatch(
                ops.mDispatches.get(3),
                0x55AA1234L,
                true,
                true,
                AdpfNativeBridge.REASON_FLING_START);

        // Post-close GPU hints are no-ops.
        sink.close();
        sink.notifyGpuWorkloadIncrease(true, 8_000_000L);
        assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(3);
        assertThat(ops.mDispatches).hasSize(4);
        assertThat(ops.mClosedHandles).containsExactly(0x55AA1234L);
    }

    @Test
    @Config(sdk = 36)
    public void api36_gpuNotSupportedDowngradesToCpuOnlyWhileCpuNotSupportedClosesSession() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 0x55AA5678L;

        try (AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK)) {
            ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            assertThat(sink.isActive()).isTrue();
            assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
            assertThat(ops.mClosedHandles).isEmpty();

            // GPU-only hints are now skipped in CPU_ONLY state.
            ops.mNextResult = AdpfWorkloadHintSink.RESULT_OK;
            sink.notifyGpuWorkloadIncrease(true, 16_000_000L);
            assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
            assertThat(sink.getDispatchedHintCount()).isEqualTo(1);

            // CPU hints still dispatch and close immediately if HAL rejects CPU too.
            ops.mNextResult = AdpfWorkloadHintSink.RESULT_NOT_SUPPORTED;
            sink.notifyWorkloadIncrease(true, false, WorkloadHintSink.Reason.TOUCH_DOWN);
            assertThat(sink.isActive()).isFalse();
            assertThat(sink.getDispatchedHintCount()).isEqualTo(2);
            assertThat(ops.mClosedHandles).containsExactly(0x55AA5678L);
        }
    }

    @Test
    @Config(sdk = 36)
    public void api36_endToEndMaskedCarouselRoutesGpuBurstToAdpfSink() {
        final FakeOps ops = new FakeOps();
        ops.mNextHandle = 99L;

        final Activity activity =
                Robolectric.buildActivity(Activity.class)
                        .setup()
                        .visible()
                        .windowFocusChanged(true)
                        .get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        final MaskedCarouselView<CardRows> carousel = new MaskedCarouselView<>(activity);
        carousel.setCardCornerRadius(16f);
        carousel.setAdapter(new CardRows(12));
        root.addView(carousel, new FrameLayout.LayoutParams(320, 200));
        carousel.measure(
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY));
        carousel.layout(0, 0, 320, 200);
        final Object attachInfo = ReflectionHelpers.getField(carousel, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }

        try (AdpfWorkloadHintSink sink =
                AdpfWorkloadHintSink.create(
                        Build.VERSION.SDK_INT, ops, AdpfWorkloadHintSink.SYSTEM_CLOCK)) {
            carousel.setWorkloadHintSink(sink);
            // Disabled by default: no GPU dispatch.
            carousel.notifyGpuWorkloadIncrease(12_000_000L);
            assertThat(sink.getGpuDispatchedHintCount()).isZero();

            carousel.setGpuWorkloadHintsEnabled(true);
            carousel.notifyGpuWorkloadIncrease(12_000_000L);
            assertThat(sink.getGpuDispatchedHintCount()).isEqualTo(1);
            assertThat(sink.getGpuAcceptedHintCount()).isEqualTo(1);
            assertDispatch(
                    ops.mDispatches.get(0), 99L, false, true, AdpfNativeBridge.REASON_GPU_BURST);
            carousel.setWorkloadHintSink(null);
        }
        assertThat(ops.mClosedHandles).containsExactly(99L);
    }

    private static void assertDispatch(
            final DispatchRecord record,
            final long handle,
            final boolean cpu,
            final boolean gpu,
            final int reasonCode) {
        assertThat(record.mHandle).isEqualTo(handle);
        assertThat(record.mCpu).isEqualTo(cpu);
        assertThat(record.mGpu).isEqualTo(gpu);
        assertThat(record.mReasonCode).isEqualTo(reasonCode);
    }

    private static final class GpuHintCall implements ThrowableAssert.ThrowingCallable {
        private final AdpfWorkloadHintSink mSink;
        private final boolean mGpu;
        private final long mDurationNanos;

        GpuHintCall(final AdpfWorkloadHintSink sink, final boolean gpu, final long durationNanos) {
            mSink = sink;
            mGpu = gpu;
            mDurationNanos = durationNanos;
        }

        @Override
        public void call() {
            mSink.notifyGpuWorkloadIncrease(mGpu, mDurationNanos);
        }
    }

    private static final class DispatchRecord {
        final long mHandle;
        final boolean mCpu;
        final boolean mGpu;
        final int mReasonCode;

        DispatchRecord(
                final long handle, final boolean cpu, final boolean gpu, final int reasonCode) {
            mHandle = handle;
            mCpu = cpu;
            mGpu = gpu;
            mReasonCode = reasonCode;
        }
    }

    private static final class FakeOps implements AdpfNativeBridge.Ops {
        long mNextHandle = 1L;
        int mNextResult = AdpfWorkloadHintSink.RESULT_OK;
        final List<DispatchRecord> mDispatches = new ArrayList<>();
        final List<Long> mClosedHandles = new ArrayList<>();

        @Override
        public boolean isSupported() {
            return true;
        }

        @Override
        public long createSessionForCurrentThread(final long initialTargetWorkDurationNanos) {
            return mNextHandle;
        }

        @Override
        public int notifyWorkloadIncrease(
                final long sessionHandle,
                final boolean cpu,
                final boolean gpu,
                final int reasonCode) {
            mDispatches.add(new DispatchRecord(sessionHandle, cpu, gpu, reasonCode));
            return mNextResult;
        }

        @Override
        public void closeSession(final long sessionHandle) {
            mClosedHandles.add(sessionHandle);
        }
    }

    private static final class CardRows extends BaseAdapter {
        private final int mCount;

        CardRows(final int count) {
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
            row.setLayoutParams(new ViewGroup.LayoutParams(200, 200));
            return row;
        }
    }
}
