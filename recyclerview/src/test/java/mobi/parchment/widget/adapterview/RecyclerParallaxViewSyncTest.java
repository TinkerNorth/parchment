// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import androidx.recyclerview.widget.RecyclerView;
import java.util.Collections;
import mobi.parchment.recyclerview.test.R;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternGroupDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.GridPatternItemDefinition;
import mobi.parchment.widget.adapterview.gridpatternview.PatternLayoutManager;
import mobi.parchment.widget.adapterview.gridpatternview.PatternSnapHelper;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class RecyclerParallaxViewSyncTest {

    @Test
    public void validationConstructorsHardwareToggleAndAxisMismatchBehaveCorrectly() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        // Exercise 2-arg and 3-arg constructors and hardware plane accessors.
        final RecyclerParallaxView twoArg = new RecyclerParallaxView(activity, null);
        final RecyclerParallaxView stage = new RecyclerParallaxView(activity, null, 0);
        assertThat(twoArg.getOptions()).isNotNull();
        assertThat(stage.isHardwareBackgroundPlaneEnabled()).isFalse();
        assertThat(stage.isHardwareBackgroundPlaneActive()).isFalse();
        stage.setHardwareBackgroundPlaneEnabled(true);
        assertThat(stage.isHardwareBackgroundPlaneEnabled()).isTrue();
        stage.setHardwareBackgroundPlaneEnabled(false);

        final ListView<Scenes> bg = background(activity, true);
        final RecyclerView fg = new RecyclerView(activity);

        // Foreground without LayoutManager is accepted when paired with background.
        stage.setPlanes(bg, fg);
        assertThat(stage.getChildCount()).isEqualTo(2);
        // Re-installing the exact same planes is a safe idempotent no-op.
        stage.setPlanes(bg, fg);
        assertThat(stage.getChildCount()).isEqualTo(2);

        // Plane already attached to another parent is rejected.
        final FrameLayout other = new FrameLayout(activity);
        final RecyclerView adopted = new RecyclerView(activity);
        other.addView(adopted);
        assertThatThrownBy(() -> stage.setPlanes(bg, adopted))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already belongs to a parent");

        // Axis mismatch (vertical background + horizontal PatternLayoutManager) is rejected.
        final RecyclerView horizFg = new RecyclerView(activity);
        horizFg.setLayoutManager(singlePattern(false));
        assertThatThrownBy(() -> stage.setPlanes(bg, horizFg))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("same scroll axis");

        // Non-RecyclerView foreground fails validateForeground.
        assertThatThrownBy(() -> stage.validateForeground(bg, new View(activity)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RecyclerView");
        assertThat(stage.acceptsLoneForeground(new View(activity))).isFalse();
        assertThat(stage.acceptsLoneForeground(fg)).isTrue();
    }

    @Test
    public void scenesFrontIsAtGenerationAlignmentAndObserverMutationsCoverSyncPaths() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout root = new FrameLayout(activity);
        activity.setContentView(root);

        // Attach stage with no foreground first to cover onAttachedToWindow/onLayout null paths.
        final RecyclerParallaxView stage = new RecyclerParallaxView(activity);
        root.addView(stage, new FrameLayout.LayoutParams(120, 240));
        layout(stage, 120, 240);
        assertThat(stage.scenes(null)).isNull();
        stage.syncForegroundBeforePreDraw();

        final ListView<Scenes> bg = background(activity, true);
        final RecyclerView fg = new RecyclerView(activity);
        final PatternLayoutManager layout1 = singlePattern(true);
        final Cards cards = new Cards(20);
        fg.setLayoutManager(layout1);
        fg.setItemAnimator(null);
        fg.setAdapter(cards);
        stage.setPlanes(bg, fg);
        layout(stage, 120, 240);

        final ParallaxStage.Source front = stage.scenes(fg);
        assertThat(front).isNotNull();
        assertThat(front.circular()).isFalse();
        assertThat(front.alignment()).isEqualTo(SnapPosition.center);
        assertThat(front.isAt(front.anchor(), front.anchorStart())).isTrue();
        assertThat(front.isAt(front.anchor() + 1, front.anchorStart())).isFalse();
        assertThat(front.isAt(front.anchor(), front.anchorStart() + 1)).isFalse();
        assertThat(front.generation() & 1L).isZero();

        // Invisible foreground makes Front.isAt return false.
        fg.setVisibility(View.INVISIBLE);
        assertThat(front.isAt(front.anchor(), front.anchorStart())).isFalse();
        fg.setVisibility(View.VISIBLE);

        // Attaching PatternSnapHelper switches alignment to start.
        new PatternSnapHelper().attachToRecyclerView(fg);
        assertThat(front.alignment()).isEqualTo(SnapPosition.start);

        // Background visibility change triggers syncForeground re-projection.
        bg.setVisibility(View.INVISIBLE);
        stage.getViewTreeObserver().dispatchOnPreDraw();
        bg.setVisibility(View.VISIBLE);
        stage.getViewTreeObserver().dispatchOnPreDraw();

        // Adapter data observer notifications increment revision via Events.changed().
        cards.mCount++;
        cards.notifyItemInserted(1);
        cards.mCount--;
        cards.notifyItemRemoved(1);
        cards.notifyItemMoved(1, 2);
        cards.notifyItemRangeChanged(0, 1, "payload");
        cards.notifyDataSetChanged();
        layout(stage, 120, 240);

        // Replacing PatternLayoutManager with another compatible instance updates mFront and
        // marks the previous Front stale (odd generation bit & isAt == false).
        final PatternLayoutManager layout2 = singlePattern(true);
        fg.setLayoutManager(layout2);
        layout(stage, 120, 240);
        final ParallaxStage.Source front2 = stage.scenes(fg);
        assertThat(front2).isNotNull().isNotSameAs(front);
        assertThat(front.generation() & 1L).isEqualTo(1L);
        assertThat(front.isAt(front.anchor(), front.anchorStart())).isFalse();

        // Incompatible axis after install suspends scenes().
        fg.setLayoutManager(singlePattern(false));
        layout(stage, 120, 240);
        assertThat(stage.scenes(fg)).isNull();

        // Restoring compatible manager then disconnecting foreground makes Front.alignment center.
        fg.setLayoutManager(layout2);
        layout(stage, 120, 240);
        final ParallaxStage.Source front3 = stage.scenes(fg);
        assertThat(front3).isNotNull();
        stage.setPlanes(bg, null);
        assertThat(front3.alignment()).isEqualTo(SnapPosition.center);
        assertThat(front3.generation() & 1L).isEqualTo(1L);

        // Sync while detached or with lone foreground (null background) returns cleanly.
        stage.setPlanes(null, fg);
        stage.syncForegroundBeforePreDraw();
        root.removeView(stage);
        stage.syncForegroundBeforePreDraw();
        assertThat(stage.scenes(fg)).isNull();
    }

    private static ListView<Scenes> background(final Activity activity, final boolean vertical) {
        final int res =
                vertical
                        ? R.layout.external_parallax_vertical
                        : R.layout.external_parallax_horizontal;
        final ListView<Scenes> list =
                View.inflate(activity, res, null).findViewById(R.id.external_scene_background);
        list.setAdapter(new Scenes(20, vertical));
        return list;
    }

    private static PatternLayoutManager singlePattern(final boolean vertical) {
        final GridPatternGroupDefinition single =
                new GridPatternGroupDefinition(
                        vertical,
                        Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        return new PatternLayoutManager(
                vertical ? RecyclerView.VERTICAL : RecyclerView.HORIZONTAL,
                4,
                1f,
                Collections.singletonList(single));
    }

    private static void layout(final View view, final int width, final int height) {
        view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        Holder(final View view) {
            super(view);
        }
    }

    private static final class Cards extends RecyclerView.Adapter<Holder> {
        int mCount;

        Cards(final int count) {
            mCount = count;
            setHasStableIds(true);
        }

        @Override
        public int getItemCount() {
            return mCount;
        }

        @Override
        public long getItemId(final int position) {
            return position;
        }

        @Override
        public Holder onCreateViewHolder(final ViewGroup parent, final int viewType) {
            return new Holder(new View(parent.getContext()));
        }

        @Override
        public void onBindViewHolder(final Holder holder, final int position) {}
    }

    private static final class Scenes extends IncrementalAdapter
            implements FixedItemExtentProvider {
        private final int mCount;
        private final boolean mVertical;

        Scenes(final int count, final boolean vertical) {
            mCount = count;
            mVertical = vertical;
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
        public int getFixedItemExtent(final ViewGroup host, final boolean vertical) {
            return 80;
        }

        @Override
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(parent.getContext());
            view.setLayoutParams(
                    new ViewGroup.LayoutParams(mVertical ? -1 : 80, mVertical ? 80 : -1));
            return view;
        }
    }
}
