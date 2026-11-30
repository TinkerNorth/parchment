// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;

import android.view.View;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ItemTransitionsInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void removedRowCanFadeWhileTheAdapterRebindsAndDisableReleasesIt() {
        mRule.getScenario().onActivity(new RemoveRow());
    }

    private static final class RemoveRow implements ActivityAction<HarnessActivity> {
        @Override
        public void perform(final HarnessActivity activity) {
            final View root =
                    activity.getLayoutInflater()
                            .inflate(R.layout.instrumented_surface_list, activity.content(), false);
            final ListView<Rows> view = root.findViewById(R.id.parchment_view);
            final Rows rows = new Rows();
            view.setAdapter(rows);
            activity.content().addView(view, 300, 300);
            measure(view);
            final View removed = view.getChildAt(1);
            view.setItemAnimationsEnabled(true);
            rows.mCount--;
            rows.notifyItemRangeRemoved(1, 1);
            assertNotNull(removed.getParent());
            assertNotSame(view, removed.getParent());
            measure(view);
            assertNotSame(removed, view.getChildAt(1));
            view.setItemAnimationsEnabled(false);
            assertNull(removed.getParent());
            assertEquals(Rows.ALPHA, removed.getAlpha(), 0.001f);
            assertEquals(0f, view.getChildAt(1).getTranslationY(), 0.001f);
        }
    }

    private static void measure(final View view) {
        final int spec = View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY);
        view.measure(spec, spec);
        view.layout(0, 0, 300, 300);
    }

    private static final class Rows extends IncrementalAdapter {
        static final float ALPHA = 0.65f;
        int mCount = 8;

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
        public View getView(final int position, final View recycled, final ViewGroup parent) {
            final View row = recycled == null ? new View(parent.getContext()) : recycled;
            row.setLayoutParams(new ViewGroup.LayoutParams(300, 100));
            row.setAlpha(ALPHA);
            return row;
        }
    }
}
