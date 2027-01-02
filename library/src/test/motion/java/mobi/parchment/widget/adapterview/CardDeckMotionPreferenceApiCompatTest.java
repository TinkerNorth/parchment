// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.advanceControllerAnimations;
import static mobi.parchment.widget.adapterview.SpatialMotion3DTestSupport.dispatchTouch;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.MotionEvent;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {24, 35, 36})
public final class CardDeckMotionPreferenceApiCompatTest {

    private final SpatialMotion3DTestSupport mHost = new SpatialMotion3DTestSupport();

    @Before
    public void setUp() {
        mHost.setUp();
    }

    @After
    public void tearDown() {
        mHost.tearDown();
    }

    @Test
    public void deckReleasesReadCurrentMotionPreferenceWithoutCreatingAnEnvironmentHub() {
        try (final ActivityController<Activity> activity =
                        Robolectric.buildActivity(Activity.class).setup();
                final CardDeckTouchController deck = new CardDeckTouchController()) {
            final AbstractAdapterView<?, ?> host = mHost.mountStackedDeck(activity.get());
            deck.attach(host);
            deck.setDismissVelocityThresholdPxPerSecond(Float.MAX_VALUE);

            final long start = SystemClock.uptimeMillis();
            dispatchTouch(host, MotionEvent.ACTION_DOWN, start, start, 100f, 120f);
            dispatchTouch(host, MotionEvent.ACTION_MOVE, start, start + 100L, 148f, 120f);
            dispatchTouch(host, MotionEvent.ACTION_UP, start, start + 200L, 148f, 120f);
            assertTrue(deck.isAnimating());
            advanceControllerAnimations(deck);
            assertFalse(deck.canUndo());
            assertNull(ReflectionHelpers.getField(host, "mSystemEnvironmentHub"));

            final long next = SystemClock.uptimeMillis();
            dispatchTouch(host, MotionEvent.ACTION_DOWN, next, next, 100f, 120f);
            dispatchTouch(host, MotionEvent.ACTION_MOVE, next, next + 100L, 200f, 120f);
            assertTrue(deck.isDragging());
            Settings.Global.putFloat(
                    mHost.mContext.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE,
                    0f);
            dispatchTouch(host, MotionEvent.ACTION_UP, next, next + 200L, 200f, 120f);
            assertFalse(deck.isAnimating());
            assertEquals(1, deck.getDismissedCount());
            assertNull(ReflectionHelpers.getField(host, "mSystemEnvironmentHub"));
        }
    }
}
