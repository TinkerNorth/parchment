// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class SharedShelfPoolInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void twoMountedShelvesTransferOnlyCompatibleRowsAndRemeasureForTheNewHost() {
        mActivity.getScenario().onActivity(new Siblings(false));
        mActivity.getScenario().onActivity(new Siblings(true));
    }

    private static final class Siblings implements ActivityAction<HarnessActivity> {
        private final boolean mShare;

        Siblings(final boolean share) {
            mShare = share;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            final FrameLayout root = activity.content();
            root.removeAllViews();
            final SharedRowPool pool = new SharedRowPool(8);
            final ListView<BaseAdapter> first = shelf(root, 0);
            final ListView<BaseAdapter> second = shelf(root, 225);
            final Cards left = new Cards(pool, 100);
            final Cards right = new Cards(mShare ? pool : new SharedRowPool(8), 200);
            first.setAdapter(left);
            layout(first, 120);
            final Set<View> original = Collections.newSetFromMap(new IdentityHashMap<>());
            for (int i = 0; i < first.getChildCount(); i++) original.add(first.getChildAt(i));
            assertTrue(original.size() >= 3);
            first.setAdapter(null);
            second.setAdapter(right);
            layout(second, 180);
            int reused = 0;
            for (int i = 0; i < second.getChildCount(); i++) {
                final TextView row = (TextView) second.getChildAt(i);
                if (original.contains(row)) reused++;
                assertSame(second, row.getParent());
                assertEquals(180, row.getMeasuredWidth());
                assertEquals(
                        Integer.toString(200 + second.getPositionForView(row)),
                        row.getText().toString());
            }
            assertEquals(mShare ? second.getChildCount() : 0, reused);
            assertEquals(second.getChildCount() - reused, right.mCreates);
            right.mPool.close();
            pool.close();
        }

        private static ListView<BaseAdapter> shelf(final FrameLayout parent, final int top) {
            final View inflated =
                    LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.instrumented_surface_list, parent, false);
            final ListView<BaseAdapter> list = inflated.findViewById(R.id.parchment_view);
            final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(180, 192);
            params.topMargin = top;
            parent.addView(list, params);
            return list;
        }

        private static void layout(final View view, final int width) {
            view.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(192, View.MeasureSpec.EXACTLY));
            view.layout(0, 0, width, 192);
        }
    }

    private static final class Cards extends BaseAdapter implements SharedRowPoolProvider {
        private final SharedRowPool mPool;
        private final int mBase;
        private int mCreates;

        Cards(final SharedRowPool pool, final int base) {
            mPool = pool;
            mBase = base;
        }

        @Override
        public SharedRowPool getSharedRowPool(final int type) {
            return type == 0 ? mPool : null;
        }

        @Override
        public int getCount() {
            return 40;
        }

        @Override
        public String getItem(final int position) {
            return Integer.toString(mBase + position);
        }

        @Override
        public long getItemId(final int position) {
            return mBase + position;
        }

        @Override
        public View getView(final int position, final View convert, final ViewGroup parent) {
            final TextView row;
            if (convert == null) {
                mCreates++;
                row = new TextView(parent.getContext());
                row.setLayoutParams(
                        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 48));
            } else row = (TextView) convert;
            row.setText(getItem(position));
            return row;
        }
    }
}
