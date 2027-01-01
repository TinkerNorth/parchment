// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import mobi.parchment.widget.adapterview.OnViewportChangedListener;
import mobi.parchment.widget.adapterview.ScrollCompletion;
import mobi.parchment.widget.adapterview.ViewportState;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayout;
import mobi.parchment.widget.adapterview.gridpatternview.SectionLayoutLookup;
import org.robolectric.Robolectric;

/** Shared Robolectric harness and test doubles for {@link PatternLayoutManager} feature suites. */
final class PatternLayoutTestFixture {
    final Activity mActivity = Robolectric.buildActivity(Activity.class).setup().get();
    final Rows mRows = new Rows();
    final RecyclerView mView = new RecyclerView(mActivity);
    PatternLayoutManager mLayout;

    void setup(final boolean vertical) {
        mLayout = manager(vertical);
        mount(vertical);
    }

    void mount(final boolean vertical) {
        mount(vertical, mRows);
    }

    void mount(final boolean vertical, final RecyclerView.Adapter<?> adapter) {
        mActivity.setContentView(mView);
        mView.setPadding(5, 3, 7, 9);
        mView.setItemAnimator(null);
        mView.setLayoutManager(mLayout);
        mView.setAdapter(adapter);
        layout(vertical);
    }

    void mountPinned(
            final boolean vertical,
            final RecyclerView.Adapter<?> adapter,
            final RecordingLookup lookup) {
        final AccessibilityManager accessibility =
                (AccessibilityManager) mActivity.getSystemService(Activity.ACCESSIBILITY_SERVICE);
        shadowOf(accessibility).setEnabled(true);
        final GridPatternGroupDefinition group =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        mLayout =
                new PatternLayoutManager(
                        vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                        8,
                        1f,
                        Collections.singletonList(group));
        mLayout.setSectionLayoutLookup(lookup);
        final int width = vertical ? 196 : 172;
        final int height = vertical ? 172 : 196;
        mActivity.setContentView(mView, new ViewGroup.LayoutParams(width, height));
        mView.setItemAnimator(null);
        mView.setLayoutManager(mLayout);
        mView.setAdapter(adapter);
        mView.setPadding(9, 7, 11, 13);
        layout(width, height);
    }

    void layout(final boolean vertical) {
        layout(vertical ? 112 : 212, vertical ? 212 : 112);
    }

    void layout(final int width, final int height) {
        mView.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        mView.layout(0, 0, width, height);
    }

    void scrollAlong(final boolean vertical, final int delta) {
        mView.scrollBy(vertical ? 0 : delta, vertical ? delta : 0);
    }

    void assertBounds(
            final int position, final int left, final int top, final int right, final int bottom) {
        final View child = mLayout.findViewByPosition(position);
        assertThat(child).isNotNull();
        assertThat(child.getLeft()).isEqualTo(left);
        assertThat(child.getTop()).isEqualTo(top);
        assertThat(child.getRight()).isEqualTo(right);
        assertThat(child.getBottom()).isEqualTo(bottom);
    }

    void assertHeader(final View header, final boolean vertical, final int leading) {
        assertThat(mLayout.findViewByPosition(0)).isSameAs(header).isNotNull();
        assertThat(vertical ? header.getTop() : header.getLeft()).isEqualTo(leading);
        assertThat(vertical ? header.getHeight() : header.getWidth()).isEqualTo(48);
        assertThat(vertical ? header.getWidth() : header.getHeight()).isEqualTo(176);
    }

    void assertCaption(final int global, final int local) {
        final RecyclerView.ViewHolder holder = mView.findViewHolderForAdapterPosition(global);
        assertThat(holder).isInstanceOf(Caption.class);
        assertThat(holder.getBindingAdapterPosition()).isEqualTo(local);
        assertThat(((TextView) holder.itemView).getText().toString()).isEqualTo("Caption " + local);
    }

    boolean advertises(final int id) {
        final AccessibilityNodeInfo node = mView.createAccessibilityNodeInfo();
        for (final AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
            if (action.getId() == id) return true;
        }
        return false;
    }

    void requestCompletion(final int position, final List<String> receipts, final String name) {
        assertThat(mLayout.smoothScrollToPosition(position, new Receipt(receipts, name))).isTrue();
    }

    static PatternLayoutManager manager(final boolean vertical) {
        final GridPatternItemDefinition square = new GridPatternItemDefinition(0, 0, 1, 1);
        final GridPatternItemDefinition second =
                new GridPatternItemDefinition(vertical ? 0 : 1, vertical ? 1 : 0, 1, 1);
        final GridPatternItemDefinition wide =
                new GridPatternItemDefinition(0, 0, vertical ? 2 : 1, vertical ? 1 : 2);
        final GridPatternGroupDefinition pair =
                new GridPatternGroupDefinition(vertical, Arrays.asList(square, second));
        final GridPatternGroupDefinition large =
                new GridPatternGroupDefinition(vertical, Collections.singletonList(wide));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                4,
                1f,
                Arrays.asList(pair, large));
    }

    static PatternLayoutManager single(final boolean vertical) {
        final GridPatternGroupDefinition row =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                0,
                1,
                Collections.singletonList(row));
    }

    static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View row) {
            super(row);
        }
    }

    static class Rows extends RecyclerView.Adapter<Holder> {
        int mCount = 3000;
        int mBinds;
        int mCreates;
        int mMargin;

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            mCreates++;
            final View row = new View(parent.getContext());
            row.setFocusable(true);
            final RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-2, -2);
            params.setMargins(mMargin, mMargin, mMargin, mMargin);
            row.setLayoutParams(params);
            return new Holder(row);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            mBinds++;
        }
    }

    static class HeadingRows extends Rows {
        int mHeaderBinds;
        String mLabel = "More";

        HeadingRows(final int count) {
            mCount = count;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public int getItemViewType(final int position) {
            return position == 0 ? 1 : 0;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int type) {
            if (type == 0) return super.onCreateViewHolder(parent, type);
            final FrameLayout header = new FrameLayout(parent.getContext());
            final Button button = new Button(parent.getContext());
            button.setId(android.R.id.button1);
            button.setFocusableInTouchMode(true);
            header.addView(button);
            return new Holder(header);
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {
            super.onBindViewHolder(holder, position);
            if (position == 0) {
                mHeaderBinds++;
                final Button button = holder.itemView.findViewById(android.R.id.button1);
                button.setText(mLabel);
            }
        }
    }

    static final class FocusRows extends HeadingRows {
        FocusRows() {
            super(50);
        }

        @Override
        public int getItemViewType(final int position) {
            return 1;
        }
    }

    static final class StableRows extends Rows {
        int mLeading;

        StableRows() {
            setHasStableIds(true);
        }

        @Override
        public long getItemId(final int position) {
            return position - (long) mLeading;
        }
    }

    static final class MediaRows extends Rows {
        MediaRows() {
            setHasStableIds(true);
        }

        @Override
        public long getItemId(final int position) {
            return Long.MIN_VALUE + position;
        }

        int binds() {
            return mBinds;
        }
    }

    static final class Caption extends RecyclerView.ViewHolder {
        Caption(final TextView label) {
            super(label);
        }
    }

    static final class Captions extends RecyclerView.Adapter<Caption> {
        @Override
        public int getItemCount() {
            return 8;
        }

        @Override
        public Caption onCreateViewHolder(final ViewGroup parent, final int type) {
            return new Caption(new TextView(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Caption caption, final int position) {
            ((TextView) caption.itemView).setText("Caption " + position);
        }
    }

    static final class RecordingLookup implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        final List<RecyclerView.Adapter<?>> mCalls = new ArrayList<>();
        final IdentityHashMap<RecyclerView.Adapter<?>, SectionLayout> mLayouts =
                new IdentityHashMap<>();
        final SectionLayout mFallback;

        RecordingLookup(final SectionLayout fallback) {
            mFallback = fallback;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            mCalls.add(child);
            return mLayouts.containsKey(child) ? mLayouts.get(child) : mFallback;
        }
    }

    static final class GridLookup implements SectionLayoutLookup<RecyclerView.Adapter<?>> {
        int mLanes;

        GridLookup(final int lanes) {
            mLanes = lanes;
        }

        @Override
        public SectionLayout layoutFor(final RecyclerView.Adapter<?> child) {
            return SectionLayout.grid(mLanes);
        }
    }

    static final class Registry implements RecyclerView.LayoutManager.LayoutPrefetchRegistry {
        final List<Integer> mPositions = new ArrayList<>();
        final List<Integer> mDistances = new ArrayList<>();

        @Override
        public void addPosition(final int position, final int distance) {
            mPositions.add(position);
            mDistances.add(distance);
        }

        void clear() {
            mPositions.clear();
            mDistances.clear();
        }
    }

    static final class ItemState extends RecyclerView.State {
        final int mCount;
        boolean mPreLayout;

        ItemState(final int count) {
            mCount = count;
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public boolean isPreLayout() {
            return mPreLayout;
        }
    }

    static final class Insets extends RecyclerView.ItemDecoration {
        @Override
        public void getItemOffsets(
                final Rect rect,
                final View view,
                final RecyclerView parent,
                final RecyclerView.State state) {
            rect.set(3, 4, 5, 6);
        }
    }

    static final class Receipt implements ScrollCompletion {
        private final List<String> mReceipts;
        private final String mName;

        Receipt(final List<String> receipts, final String name) {
            mReceipts = receipts;
            mName = name;
        }

        @Override
        public void onFinished(final Outcome outcome) {
            mReceipts.add(mName + " " + outcome.name());
        }
    }

    static final class Viewports implements OnViewportChangedListener {
        final List<View> mHosts = new ArrayList<>();
        final List<ViewportState> mValues = new ArrayList<>();

        @Override
        public void onViewportChanged(final View host, final ViewportState value) {
            mHosts.add(host);
            mValues.add(value);
        }

        ViewportState latest() {
            return mValues.get(mValues.size() - 1);
        }
    }

    static final class Clicks implements View.OnClickListener {
        int mCount;

        @Override
        public void onClick(final View view) {
            mCount++;
        }
    }
}
