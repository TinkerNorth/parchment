// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.os.ConditionVariable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

/** A window listener registered first may unsubscribe before the host sees the same transition. */
@RunWith(AndroidJUnit4.class)
public final class TileWindowInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void closingDuringWindowAttachLeavesTheSecondObserverActive() {
        exercise(true);
    }

    @Test
    public void closingDuringWindowDetachPreventsDeliveryAfterReattachment() {
        exercise(false);
    }

    private void exercise(final boolean closeOnAttach) {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mRule.getScenario(), R.layout.instrumented_surface_list, 120, 120);
        harness.setAdapter(
                new FixedSizeAdapter(ApplicationProvider.getApplicationContext(), 10, 120, 100));
        final Visit closing = new Visit();
        final Visit live = new Visit();
        harness.apply(list -> {
            final ViewGroup parent = (ViewGroup) list.getParent();
            assertTrue(list.isAttachedToWindow());
            if (closeOnAttach) parent.removeView(list);
            list.addOnAttachStateChangeListener(closing);
            closing.mSubscription = list.observeTileExposure(.5, 0, closing);
            live.mSubscription = list.observeTileExposure(.5, 0, live);
            if (!closeOnAttach) parent.removeView(list);
            parent.addView(list);
        });
        assertTrue("live visit after the window change", live.mEntered.block(5_000));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        harness.apply(list -> {
            assertTrue(list.isAttachedToWindow());
            assertEquals(closeOnAttach ? 1 : 0, closing.mAttachCalls);
            assertEquals(closeOnAttach ? 0 : 1, closing.mDetachCalls);
            assertEquals(0, closing.mEntries);
            assertEquals(0, closing.mExits);
            assertEquals(1, live.mEntries);
            assertEquals(0, live.mExits);
            live.mSubscription.close();
        });
    }

    private static final class Visit
            implements OnTileExposureListener, View.OnAttachStateChangeListener {
        private final ConditionVariable mEntered = new ConditionVariable();
        private TileExposureSubscription mSubscription;
        private int mAttachCalls;
        private int mDetachCalls;
        private int mEntries;
        private int mExits;

        @Override
        public void onViewAttachedToWindow(final View view) {
            mAttachCalls++;
            close(view);
        }

        @Override
        public void onViewDetachedFromWindow(final View view) {
            mDetachCalls++;
            close(view);
        }

        private void close(final View view) {
            view.removeOnAttachStateChangeListener(this);
            mSubscription.close();
        }

        @Override
        public void onTileEntered(final TileExposure tile) {
            mEntries++;
            mEntered.open();
        }

        @Override
        public void onTileExited(final TileExposure tile) {
            mExits++;
        }
    }
}
