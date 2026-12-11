// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.util.Collections;
import mobi.parchment.harness.FixedSizeAdapter;
import mobi.parchment.harness.HarnessActivity;
import mobi.parchment.harness.ParchmentViewHarness;
import mobi.parchment.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public final class ViewportObserversInstrumentedTest {
    @Rule
    public final ActivityScenarioRule<HarnessActivity> mActivity =
            new ActivityScenarioRule<>(HarnessActivity.class);

    @Test
    public void removingTheToolbarLeavesTheIndependentViewportObserverAndMotionActive() {
        final ParchmentViewHarness<ListView<BaseAdapter>> harness =
                ParchmentViewHarness.attach(
                        mActivity.getScenario(),
                        R.layout.instrumented_orientation_horizontal,
                        420,
                        320);
        final Context context = ApplicationProvider.getApplicationContext();
        harness.setAdapter(new FixedSizeAdapter(context, 80, 100, 100));
        final Watch toolbar = new Watch();
        final Watch media = new Watch();
        harness.apply(new Observe(toolbar, media));
        assertSame(toolbar.mLast, media.mLast);
        assertEquals(420, toolbar.mLast.getWidthPixels());
        final int count = toolbar.mCalls;
        harness.apply(new Move(toolbar));
        assertEquals(count, toolbar.mCalls);
        assertEquals(1, media.mLast.getFirstVisiblePosition());
        assertEquals(-7, media.mLast.getFirstVisibleEdgePixels());
        assertTrue(media.mCalls > count);
    }

    @Test
    public void aPatternResizeIsPublishedWithoutScrollingAndTheRemovedReaderStaysFrozen() {
        final PatternFixture fixture = new PatternFixture();
        mActivity.getScenario().onActivity(fixture);
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        final int calls = fixture.mToolbar.mCalls;
        assertSame(fixture.mToolbar.mLast, fixture.mMedia.mLast);
        assertEquals(300, fixture.mToolbar.mLast.getWidthPixels());
        mActivity.getScenario().onActivity(new ResizePattern(fixture));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        assertEquals(calls, fixture.mToolbar.mCalls);
        assertEquals(268, fixture.mMedia.mLast.getWidthPixels());
        assertEquals(0, fixture.mMedia.mLast.getScrollOffsetPixels());
    }

    private static final class PatternFixture
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final Watch mToolbar = new Watch();
        private final Watch mMedia = new Watch();
        private RecyclerView mList;
        private PatternLayoutManager mLayout;

        @Override
        public void perform(final HarnessActivity activity) {
            final GridPatternItemDefinition tile = new GridPatternItemDefinition(0, 0, 1, 1);
            final GridPatternGroupDefinition group =
                    new GridPatternGroupDefinition(true, Collections.singletonList(tile));
            mLayout =
                    new PatternLayoutManager(
                            RecyclerView.VERTICAL, 0, 1f, Collections.singletonList(group));
            mLayout.addOnViewportChangedListener(mToolbar);
            mLayout.addOnViewportChangedListener(mMedia);
            mList = new RecyclerView(activity);
            mList.setLayoutManager(mLayout);
            mList.setAdapter(new Rows());
            activity.content().addView(mList, new FrameLayout.LayoutParams(300, 300));
        }
    }

    private static final class ResizePattern
            implements ActivityScenario.ActivityAction<HarnessActivity> {
        private final PatternFixture mFixture;

        ResizePattern(final PatternFixture fixture) {
            mFixture = fixture;
        }

        @Override
        public void perform(final HarnessActivity activity) {
            mFixture.mLayout.removeOnViewportChangedListener(mFixture.mToolbar);
            mFixture.mList.setPadding(7, 0, 25, 0);
        }
    }

    private static final class Rows extends RecyclerView.Adapter<Holder> {
        @Override
        public int getItemCount() {
            return 80;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Holder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {}
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View view) {
            super(view);
        }
    }

    private static final class Watch implements OnViewportChangedListener {
        private ViewportState mLast;
        private int mCalls;

        @Override
        public void onViewportChanged(final View host, final ViewportState state) {
            mLast = state;
            mCalls++;
        }
    }

    private static final class Observe
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Watch mFirst;
        private final Watch mSecond;

        Observe(final Watch first, final Watch second) {
            mFirst = first;
            mSecond = second;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> host) {
            host.addOnViewportChangedListener(mFirst);
            host.addOnViewportChangedListener(mSecond);
        }
    }

    private static final class Move
            implements ParchmentViewHarness.ViewSetup<ListView<BaseAdapter>> {
        private final Watch mRemoved;

        Move(final Watch removed) {
            mRemoved = removed;
        }

        @Override
        public void setUp(final ListView<BaseAdapter> host) {
            host.removeOnViewportChangedListener(mRemoved);
            assertEquals(107, host.scrollByPixels(107));
        }
    }
}
