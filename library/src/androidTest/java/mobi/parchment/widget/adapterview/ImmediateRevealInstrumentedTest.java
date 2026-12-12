// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.ViewGroup;
import android.widget.BaseAdapter;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.LaidOutChildren;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ImmediateRevealInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void immediateReplacesAnimatedSeekAndKeepsTheExistingSelection() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = open();
        harness.setSelection(3);
        harness.smoothScrollToPosition(85);
        harness.apply(new Reveal(32));
        assertEquals(32, harness.children().topOfAdapterPosition(32));
        assertEquals(32, harness.settle().topOfAdapterPosition(32));
        assertEquals(3, harness.selectedItemPosition());
    }

    @Test
    public void clippedThenFullyVisibleRowMovesOnlyOnce() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness = open();
        harness.apply(new Reveal(40));
        final LaidOutChildren before = harness.children();
        final int clipped = 42;
        final int end = before.viewHeight() - 54;
        assertTrue(before.bottom(before.indexOfAdapterPosition(clipped)) > end);
        harness.apply(new Reveal(clipped));
        final LaidOutChildren revealed = harness.children();
        assertEquals(end, revealed.bottom(revealed.indexOfAdapterPosition(clipped)));
        harness.apply(new Reveal(clipped));
        assertTrue(revealed.sameGeometryAs(harness.children()));
    }

    private ParchmentViewHarness<ListView<BaseAdapter>> open() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(),
                        R.layout.instrumented_settle_list_center,
                        420,
                        320);
        harness.apply(new Insets());
        harness.setAdapter(
                new FixedSizeAdapter(
                        ApplicationProvider.getApplicationContext(),
                        100,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        100));
        return harness;
    }

    private static final class Insets
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.setPadding(0, 32, 0, 54);
        }
    }

    private static final class Reveal
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final int mPosition;

        Reveal(final int position) {
            mPosition = position;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> view) {
            view.scrollToPosition(mPosition);
        }
    }
}
