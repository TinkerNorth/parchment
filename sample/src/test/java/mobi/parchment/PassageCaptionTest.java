// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.os.Looper;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import androidx.test.core.app.ApplicationProvider;
import java.time.Duration;
import mobi.parchment.data.AtlasWalk;
import mobi.parchment.data.SampleDestination;
import mobi.parchment.host.SampleNavigator;
import mobi.parchment.sample.R;
import mobi.parchment.widget.adapterview.AbstractAdapterView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class)
public final class PassageCaptionTest {
    @Test
    public void spareNotesAreBuiltAfterOpeningAndReusedThroughoutTheStrip() {
        final Context app = ApplicationProvider.getApplicationContext();
        final ActivityController<ParallaxGalleryActivity> controller =
                Robolectric.buildActivity(
                        ParallaxGalleryActivity.class,
                        SampleNavigator.intent(app, SampleDestination.atlas(AtlasWalk.PASSAGE)));
        final Inflations inflations = new Inflations();
        controller.get().getLayoutInflater().setFactory2(inflations);
        controller.create();
        final AbstractAdapterView<?, ?> front =
                controller.get().findViewById(R.id.atlas_foreground);
        front.getViewTreeObserver().addOnPreDrawListener(inflations);
        controller.start().resume().visible();
        assertThat(front.getChildCount()).isOne();
        assertThat(inflations.mAtFirstDraw).as("opening composition").isOne();
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80));
        assertThat(inflations.mNotes).as("opening note and two spares").isEqualTo(3);
        assertThat(inflations.mLastCreated).isGreaterThan(inflations.mPreviousCreated);
        final int start = front.getWidth() / 2;
        touch(front, MotionEvent.ACTION_DOWN, start);
        for (int i = 1; i <= 160; i++) touch(front, MotionEvent.ACTION_MOVE, start - i * 20);
        assertThat(front.getLastVisiblePosition()).isEqualTo(front.getCount() - 1);
        for (int i = 159; i >= 0; i--) touch(front, MotionEvent.ACTION_MOVE, start - i * 20);
        assertThat(front.getFirstVisiblePosition()).isZero();
        assertThat(inflations.mNotes).as("full forward and reverse drag").isEqualTo(3);
        touch(front, MotionEvent.ACTION_CANCEL, start);
        controller.pause().stop().destroy();
    }

    private static void touch(final View view, final int action, final int x) {
        final MotionEvent event =
                MotionEvent.obtain(
                        0,
                        android.os.SystemClock.uptimeMillis(),
                        action,
                        x,
                        view.getHeight() / 2f,
                        0);
        try {
            view.dispatchTouchEvent(event);
        } finally {
            event.recycle();
        }
    }

    private static final class Inflations
            implements LayoutInflater.Factory2, ViewTreeObserver.OnPreDrawListener {
        private int mNotes;
        private int mAtFirstDraw = -1;
        private long mPreviousCreated;
        private long mLastCreated;

        @Override
        public boolean onPreDraw() {
            if (mAtFirstDraw < 0) mAtFirstDraw = mNotes;
            return true;
        }

        @Override
        public View onCreateView(
                final View parent,
                final String name,
                final Context context,
                final AttributeSet attrs) {
            if (attrs.getAttributeResourceValue(
                            "http://schemas.android.com/apk/res/android", "id", 0)
                    == R.id.atlas_station) {
                mNotes++;
                mPreviousCreated = mLastCreated;
                mLastCreated = android.os.SystemClock.uptimeMillis();
            }
            return null;
        }

        @Override
        public View onCreateView(
                final String name, final Context context, final AttributeSet attrs) {
            return onCreateView(null, name, context, attrs);
        }
    }
}
