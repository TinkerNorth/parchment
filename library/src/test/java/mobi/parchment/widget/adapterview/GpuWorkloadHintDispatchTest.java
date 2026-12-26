// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.assertj.core.api.ThrowableAssert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {35, 36})
public final class GpuWorkloadHintDispatchTest {

    private Activity mActivity;
    private FrameLayout mRoot;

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
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void defaultWorkloadHintSinkMethodPreserves310CompatibilityAndValidatesDuration() {
        final Legacy310Sink legacy = new Legacy310Sink();

        assertThatThrownBy(new LegacyGpuCall(legacy, true, -1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(legacy.mEvents).isEmpty();

        legacy.notifyGpuWorkloadIncrease(false, 16_000_000L);
        assertThat(legacy.mEvents).isEmpty();

        legacy.notifyGpuWorkloadIncrease(true, 16_000_000L);
        assertThat(legacy.mEvents).hasSize(1);
        final HintEvent event = legacy.mEvents.get(0);
        assertThat(event.mCpu).isFalse();
        assertThat(event.mGpu).isTrue();
        assertThat(event.mReason).isEqualTo(WorkloadHintSink.Reason.PROGRAMMATIC_JUMP);
    }

    @Test
    public void gpuHintsDefaultOffAndOptInForwardsGpuFlagOnScrollAndExplicitBurst() {
        final ListView<SimpleRows> list = new ListView<>(mActivity);
        mountWithVisibleWindow(list, 300, 300, 25);
        final RecordingGpuSink sink = new RecordingGpuSink();
        list.setWorkloadHintSink(sink);

        assertThat(list.isGpuWorkloadHintsEnabled()).isFalse();

        // Disabled by default: explicit GPU burst is a no-op, negative duration still throws.
        assertThatThrownBy(new ViewGpuCall(list, -5L)).isInstanceOf(IllegalArgumentException.class);
        list.notifyGpuWorkloadIncrease(16_000_000L);
        assertThat(sink.mGpuDirectCount).isZero();
        assertThat(sink.mEvents).isEmpty();

        // Touch-down burst while disabled emits CPU-only (cpu=true, gpu=false).
        tapView(list);
        assertThat(sink.mEvents).hasSize(1);
        assertThat(sink.mEvents.get(0).mCpu).isTrue();
        assertThat(sink.mEvents.get(0).mGpu).isFalse();
        assertThat(sink.mEvents.get(0).mReason).isEqualTo(WorkloadHintSink.Reason.TOUCH_DOWN);

        // Advance past cooldown and enable optional GPU workload hints.
        ShadowSystemClock.advanceBy(Duration.ofMillis(400));
        list.setGpuWorkloadHintsEnabled(true);
        assertThat(list.isGpuWorkloadHintsEnabled()).isTrue();

        tapView(list);
        assertThat(sink.mEvents).hasSize(2);
        assertThat(sink.mEvents.get(1).mCpu).isTrue();
        assertThat(sink.mEvents.get(1).mGpu).isTrue();

        // Inside cooldown, explicit GPU burst is coalesced/suppressed.
        list.notifyGpuWorkloadIncrease(8_000_000L);
        assertThat(sink.mGpuDirectCount).isZero();

        // After cooldown, explicit GPU burst dispatches with exact duration.
        ShadowSystemClock.advanceBy(Duration.ofMillis(400));
        list.notifyGpuWorkloadIncrease(8_333_333L);
        assertThat(sink.mGpuDirectCount).isEqualTo(1);
        assertThat(sink.mLastGpuDurationNanos).isEqualTo(8_333_333L);

        // Visibility and disabled gates suppress GPU bursts cleanly.
        ShadowSystemClock.advanceBy(Duration.ofMillis(400));
        list.setEnabled(false);
        list.notifyGpuWorkloadIncrease(8_333_333L);
        assertThat(sink.mGpuDirectCount).isEqualTo(1);

        list.setEnabled(true);
        list.setVisibility(View.INVISIBLE);
        list.notifyGpuWorkloadIncrease(8_333_333L);
        assertThat(sink.mGpuDirectCount).isEqualTo(1);
    }

    @Test
    public void maskedCarouselAndParallaxStageGateGpuHintsProperly() {
        final MaskedCarouselView<SimpleRows> carousel = new MaskedCarouselView<>(mActivity);
        carousel.setCardCornerRadius(24f);
        mountWithVisibleWindow(carousel, 320, 200, 10);
        final RecordingGpuSink carouselSink = new RecordingGpuSink();
        carousel.setWorkloadHintSink(carouselSink);
        carousel.setGpuWorkloadHintsEnabled(true);

        carousel.notifyGpuWorkloadIncrease(12_000_000L);
        assertThat(carouselSink.mGpuDirectCount).isEqualTo(1);
        assertThat(carouselSink.mLastGpuDurationNanos).isEqualTo(12_000_000L);

        // Passive background collection in ParallaxView never emits GPU hints.
        mRoot.removeAllViews();
        final ListView<SimpleRows> front = new ListView<>(mActivity);
        final ListView<SimpleRows> back = new ListView<>(mActivity);
        front.setAdapter(new SimpleRows(20, 300, 100));
        back.setAdapter(new SimpleRows(20, 300, 100));
        final ParallaxView stage = new ParallaxView(mActivity);
        stage.setOptions(ParallaxOptions.DEFAULT);
        stage.addView(back, new FrameLayout.LayoutParams(300, 300));
        stage.addView(front, new FrameLayout.LayoutParams(300, 300));
        mRoot.addView(stage, new FrameLayout.LayoutParams(300, 300));
        stage.measure(
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        stage.layout(0, 0, 300, 300);
        markWindowVisible(front);
        markWindowVisible(back);

        final RecordingGpuSink backSink = new RecordingGpuSink();
        final RecordingGpuSink frontSink = new RecordingGpuSink();
        back.setWorkloadHintSink(backSink);
        back.setGpuWorkloadHintsEnabled(true);
        front.setWorkloadHintSink(frontSink);
        front.setGpuWorkloadHintsEnabled(true);

        back.notifyGpuWorkloadIncrease(10_000_000L);
        front.notifyGpuWorkloadIncrease(10_000_000L);
        assertThat(backSink.mGpuDirectCount).isZero();
        assertThat(frontSink.mGpuDirectCount).isEqualTo(1);
    }

    private void mountWithVisibleWindow(
            final AbstractAdapterView<SimpleRows, ?> view,
            final int width,
            final int height,
            final int count) {
        view.setAdapter(new SimpleRows(count, width, 100));
        mRoot.addView(view, new FrameLayout.LayoutParams(width, height));
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        markWindowVisible(view);
    }

    private static void markWindowVisible(final View view) {
        final Object attachInfo = ReflectionHelpers.getField(view, "mAttachInfo");
        if (attachInfo != null) {
            ReflectionHelpers.setField(attachInfo, "mWindowVisibility", View.VISIBLE);
        }
    }

    private static void tapView(final View view) {
        final long now = SystemClock.uptimeMillis();
        final MotionEvent down =
                MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 150f, 150f, 0);
        final MotionEvent up = MotionEvent.obtain(now, now, MotionEvent.ACTION_UP, 150f, 150f, 0);
        try {
            view.dispatchTouchEvent(down);
            view.dispatchTouchEvent(up);
        } finally {
            down.recycle();
            up.recycle();
        }
    }

    private static final class HintEvent {
        final boolean mCpu;
        final boolean mGpu;
        final WorkloadHintSink.Reason mReason;

        HintEvent(final boolean cpu, final boolean gpu, final WorkloadHintSink.Reason reason) {
            mCpu = cpu;
            mGpu = gpu;
            mReason = reason;
        }
    }

    private static final class Legacy310Sink implements WorkloadHintSink {
        final List<HintEvent> mEvents = new ArrayList<>();

        @Override
        public void notifyWorkloadIncrease(
                final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
            mEvents.add(new HintEvent(cpu, gpu, reason));
        }
    }

    private static final class RecordingGpuSink implements WorkloadHintSink {
        final List<HintEvent> mEvents = new ArrayList<>();
        int mGpuDirectCount;
        long mLastGpuDurationNanos = -1L;

        @Override
        public void notifyWorkloadIncrease(
                final boolean cpu, final boolean gpu, @NonNull final Reason reason) {
            mEvents.add(new HintEvent(cpu, gpu, reason));
        }

        @Override
        public void notifyGpuWorkloadIncrease(final boolean gpu, final long durationNanos) {
            if (durationNanos < 0L) {
                throw new IllegalArgumentException("Negative duration");
            }
            if (!gpu) {
                return;
            }
            mGpuDirectCount++;
            mLastGpuDurationNanos = durationNanos;
        }
    }

    private static final class SimpleRows extends BaseAdapter {
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        SimpleRows(final int count, final int width, final int height) {
            mCount = count;
            mWidth = width;
            mHeight = height;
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
            row.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return row;
        }
    }

    private static final class LegacyGpuCall implements ThrowableAssert.ThrowingCallable {
        private final WorkloadHintSink mSink;
        private final boolean mGpu;
        private final long mDurationNanos;

        LegacyGpuCall(final WorkloadHintSink sink, final boolean gpu, final long durationNanos) {
            mSink = sink;
            mGpu = gpu;
            mDurationNanos = durationNanos;
        }

        @Override
        public void call() {
            mSink.notifyGpuWorkloadIncrease(mGpu, mDurationNanos);
        }
    }

    private static final class ViewGpuCall implements ThrowableAssert.ThrowingCallable {
        private final AbstractAdapterView<?, ?> mView;
        private final long mDurationNanos;

        ViewGpuCall(final AbstractAdapterView<?, ?> view, final long durationNanos) {
            mView = view;
            mDurationNanos = durationNanos;
        }

        @Override
        public void call() {
            mView.notifyGpuWorkloadIncrease(mDurationNanos);
        }
    }
}
