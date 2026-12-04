// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.ConditionVariable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario.ActivityAction;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class PatternItemAnimatorInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mRule =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void defaultAnimatorFinishesEditsAcrossAnAuthoredTileBoundary() {
        final EditTiles edit = new EditTiles();
        mRule.getScenario().onActivity(edit);
        assertTrue("DefaultItemAnimator did not finish", edit.mFinished.block(5000));
        mRule.getScenario().onActivity(new VerifyTiles(edit.mView));
    }

    private static final class EditTiles
            implements ActivityAction<HarnessActivity>,
                    RecyclerView.ItemAnimator.ItemAnimatorFinishedListener {
        private final ConditionVariable mFinished = new ConditionVariable();
        private RecyclerView mView;

        @Override
        public void perform(final HarnessActivity activity) {
            final Photos photos = new Photos();
            final List<GridPatternItemDefinition> tiles =
                    Arrays.asList(
                            new GridPatternItemDefinition(0, 0, 2, 2),
                            new GridPatternItemDefinition(0, 2, 1, 1),
                            new GridPatternItemDefinition(1, 2, 1, 1));
            mView = new RecyclerView(activity);
            final PatternLayoutManager layout =
                    new PatternLayoutManager(
                            RecyclerView.VERTICAL,
                            0,
                            1f,
                            Collections.singletonList(new GridPatternGroupDefinition(true, tiles)));
            mView.setLayoutManager(layout);
            mView.setAdapter(photos);
            activity.content().addView(mView, 240, 320);
            measure(mView);
            final RecyclerView.ItemAnimator animator = mView.getItemAnimator();
            assertTrue(animator instanceof DefaultItemAnimator);
            assertFalse(layout.supportsPredictiveItemAnimations());
            assertTile(mView, 1, 11, new Rect(160, 0, 240, 80));
            assertTile(mView, 3, 13, new Rect(0, 160, 160, 320));

            photos.mIds.remove(1);
            photos.notifyItemRemoved(1);
            final Integer moved = photos.mIds.remove(2);
            photos.mIds.add(0, moved);
            photos.notifyItemMoved(2, 0);
            photos.mIds.add(3, 99);
            photos.notifyItemInserted(3);
            measure(mView);
            assertTrue("The edit did not schedule any item animations", animator.isRunning(this));
        }

        @Override
        public void onAnimationsFinished() {
            mFinished.open();
        }
    }

    private static final class VerifyTiles implements ActivityAction<HarnessActivity> {
        private final RecyclerView mView;

        VerifyTiles(final RecyclerView view) {
            mView = view;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            assertFalse(mView.getItemAnimator().isRunning());
            assertEquals(6, mView.getChildCount());
            assertNull(mView.findViewHolderForItemId(11));
            assertTile(mView, 0, 13, new Rect(0, 0, 160, 160));
            assertTile(mView, 1, 10, new Rect(160, 0, 240, 80));
            assertTile(mView, 2, 12, new Rect(160, 80, 240, 160));
            assertTile(mView, 3, 99, new Rect(0, 160, 160, 320));
            assertTile(mView, 4, 14, new Rect(160, 160, 240, 240));
            assertTile(mView, 5, 15, new Rect(160, 240, 240, 320));
        }
    }

    private static void assertTile(
            final RecyclerView host, final int position, final int id, final Rect expected) {
        final RecyclerView.ViewHolder holder = host.findViewHolderForAdapterPosition(position);
        assertNotNull(holder);
        assertEquals(id, holder.getItemId());
        final TextView row = (TextView) holder.itemView;
        assertEquals(Integer.toString(id), row.getText().toString());
        final Rect bounds = new Rect();
        row.getHitRect(bounds);
        assertEquals(expected, bounds);
        assertEquals(1f, row.getAlpha(), 0f);
        assertEquals(0f, row.getTranslationX(), 0f);
        assertEquals(0f, row.getTranslationY(), 0f);
    }

    private static void measure(final RecyclerView host) {
        host.measure(
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY));
        host.layout(0, 0, 240, 320);
    }

    private static final class Photo extends RecyclerView.ViewHolder {
        Photo(final TextView label) {
            super(label);
        }
    }

    private static final class Photos extends RecyclerView.Adapter<Photo> {
        private final List<Integer> mIds = new ArrayList<>(Arrays.asList(10, 11, 12, 13, 14, 15));

        Photos() {
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mIds.size();
        }

        @Override
        public long getItemId(final int position) {
            return mIds.get(position);
        }

        @Override
        public Photo onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Photo(new TextView(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Photo photo, final int position) {
            ((TextView) photo.itemView).setText(mIds.get(position).toString());
        }
    }
}
