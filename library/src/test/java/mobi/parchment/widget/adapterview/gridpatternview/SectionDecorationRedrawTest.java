// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import static org.assertj.core.api.Assertions.assertThat;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import java.util.Collections;
import mobi.parchment.widget.adapterview.AdapterViewHandler;
import mobi.parchment.widget.adapterview.AdapterViewManager;
import mobi.parchment.widget.adapterview.Animation;
import mobi.parchment.widget.adapterview.ParallaxView;
import mobi.parchment.widget.adapterview.SectionAdapter;
import mobi.parchment.widget.adapterview.SnapPosition;
import mobi.parchment.widget.adapterview.listview.ListView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public final class SectionDecorationRedrawTest {
    private static final int HOST_SIZE = 200;

    @Test
    public void commitTracksRedrawForVisibleIdenticalScrollPastAndClear() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final PatternChapterIndex.Pixels pixels = twoSectionPixels();
        final SectionDecorations decorations = new SectionDecorations();

        assertThat(decorations.hasVisibleDecorations()).isFalse();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 0L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 0L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 40L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 100L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isFalse();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 150L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isFalse();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 50L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.clear();
        assertThat(decorations.hasVisibleDecorations()).isFalse();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.clear();
        assertThat(decorations.hasVisibleDecorations()).isFalse();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 0L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        decorations.clear();
        decorations.commit(host, pixels, true, 150L, 0L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isFalse();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();
    }

    @Test
    public void circularCommitTracksRedrawAndSkipsIdenticalFrames() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout host = createHost(activity);
        final PatternChapterIndex.Pixels pixels = twoSectionPixels();
        final SectionDecorations decorations = new SectionDecorations();

        decorations.commit(host, pixels, true, 0L, 600L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 0L, 600L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();

        decorations.commit(host, pixels, true, 20L, 600L, 0, HOST_SIZE, false);
        assertThat(decorations.hasVisibleDecorations()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isTrue();
        assertThat(decorations.consumeRedrawNeeded()).isFalse();
    }

    @Test
    public void layoutManagerPropagatesRedrawFlagsAcrossScrollClampAndClearing() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final MinimalAdapterView host = new MinimalAdapterView(activity);
        final int exact = View.MeasureSpec.makeMeasureSpec(HOST_SIZE, View.MeasureSpec.EXACTLY);
        host.measure(exact, exact);
        host.layout(0, 0, HOST_SIZE, HOST_SIZE);

        final SectionAdapter sections = new SectionAdapter(4, false);
        final Rows decoratedSection = new Rows(activity, 2);
        final Rows plainSection = new Rows(activity, 12);
        sections.insertSection(0, decoratedSection);
        sections.insertSection(1, plainSection);
        host.setAdapter(sections);

        final AdapterViewManager adapterViewManager = new AdapterViewManager();
        adapterViewManager.setAdapter(sections);
        final GridPatternLayoutManagerAttributes attributes =
                new GridPatternLayoutManagerAttributes(
                        false,
                        false,
                        false,
                        0,
                        SnapPosition.start,
                        true,
                        0,
                        false,
                        false,
                        true,
                        1f);
        final GridPatternLayoutManager manager =
                new GridPatternLayoutManager(host, null, adapterViewManager, attributes);

        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        final SectionLayoutLookup<Adapter> lookup =
                child ->
                        child == decoratedSection
                                ? SectionLayout.grid(2).withDecoration(new NoOpDecoration())
                                : SectionLayout.grid(2);
        manager.setSectionLayoutLookup(lookup);
        manager.measure(host, exact, exact);

        final TestAnimation animation = new TestAnimation();
        animation.step(0);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        animation.step(40);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        animation.step(-40);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        animation.step(-100);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        animation.step(-60);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        animation.step(200);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        manager.setSectionLayoutLookup(null);
        manager.measure(host, exact, exact);
        animation.step(0);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        animation.step(0);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        manager.setSectionLayoutLookup(lookup);
        manager.measure(host, exact, exact);
        animation.step(0);
        manager.layout(host, animation, 0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();

        host.setAdapter(null);
        manager.replaceAdapter(null);
        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();
    }

    @Test
    public void passiveClearSceneAndDeactivationClearSectionDecorations() {
        final Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        final FrameLayout container = new FrameLayout(activity);
        activity.setContentView(container);

        final ParallaxView stage = new ParallaxView(activity);
        final InspectablePatternView background = new InspectablePatternView(activity);
        final ListView<Adapter> foreground = new ListView<>(activity);

        final SectionAdapter sections = new SectionAdapter(4, false);
        final Rows decoratedSection = new Rows(activity, 2);
        final Rows plainSection = new Rows(activity, 4);
        sections.insertSection(0, decoratedSection);
        sections.insertSection(1, plainSection);
        background.setSectionLayoutLookup(child ->
                child == decoratedSection
                        ? SectionLayout.grid(2).withDecoration(new NoOpDecoration())
                        : SectionLayout.grid(2));
        background.setAdapter(sections);
        foreground.setAdapter(new FixedExtentRows(activity, 3, HOST_SIZE, 100));

        stage.addView(background, new FrameLayout.LayoutParams(HOST_SIZE, HOST_SIZE));
        stage.addView(foreground, new FrameLayout.LayoutParams(HOST_SIZE, HOST_SIZE));
        container.addView(stage, new FrameLayout.LayoutParams(HOST_SIZE, HOST_SIZE));

        final int exact = View.MeasureSpec.makeMeasureSpec(HOST_SIZE, View.MeasureSpec.EXACTLY);
        background.mInvalidates = 0;
        stage.measure(exact, exact);
        stage.layout(0, 0, HOST_SIZE, HOST_SIZE);

        final GridPatternLayoutManager manager = background.layoutManager();
        assertThat(manager.hasVisibleSectionDecorations()).isTrue();
        assertThat(background.mInvalidates).isPositive();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        foreground.setVisibility(View.GONE);
        background.mInvalidates = 0;
        stage.forceLayout();
        stage.measure(exact, exact);
        stage.layout(0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(background.mInvalidates).isPositive();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        foreground.setVisibility(View.VISIBLE);
        background.mInvalidates = 0;
        stage.forceLayout();
        stage.measure(exact, exact);
        stage.layout(0, 0, HOST_SIZE, HOST_SIZE);
        assertThat(manager.hasVisibleSectionDecorations()).isTrue();
        assertThat(background.mInvalidates).isPositive();
        assertThat(manager.consumeSectionDecorationRedraw()).isFalse();

        stage.removeView(background);
        assertThat(manager.hasVisibleSectionDecorations()).isFalse();
        assertThat(manager.consumeSectionDecorationRedraw()).isTrue();
    }

    private static FrameLayout createHost(final Activity activity) {
        final FrameLayout host = new FrameLayout(activity);
        host.layout(0, 0, HOST_SIZE, HOST_SIZE);
        return host;
    }

    private static PatternChapterIndex.Pixels twoSectionPixels() {
        final GridPatternGroupDefinition fallbackGroup =
                new GridPatternGroupDefinition(
                        true, Collections.singletonList(new GridPatternItemDefinition(0, 0, 1, 1)));
        final PatternChapterIndex.Template template =
                new PatternChapterIndex.Template(true, Collections.singletonList(fallbackGroup));
        final SectionLayout decorated = SectionLayout.grid(2).withDecoration(new NoOpDecoration());
        final SectionLayout undecorated = SectionLayout.grid(2);
        final PatternChapterIndex index =
                PatternChapterIndex.sections(
                        template, new int[] {2, 10}, new SectionLayout[] {decorated, undecorated});
        return index.measure(HOST_SIZE, 0, 1f);
    }

    private static final class NoOpDecoration implements SectionDecoration {
        @Override
        public void drawBackground(final Canvas canvas, final SectionDrawBounds bounds) {}

        @Override
        public void drawOverlay(final Canvas canvas, final SectionDrawBounds bounds) {}
    }

    private static final class TestAnimation extends Animation {
        void step(final int displacement) {
            newAnimation();
            setDisplacement(displacement);
        }
    }

    private static final class MinimalAdapterView extends AdapterView<Adapter>
            implements AdapterViewHandler {
        private Adapter mAdapter;

        MinimalAdapterView(final Context context) {
            super(context);
        }

        @Override
        public Adapter getAdapter() {
            return mAdapter;
        }

        @Override
        public void setAdapter(final Adapter adapter) {
            mAdapter = adapter;
        }

        @Override
        public View getSelectedView() {
            return null;
        }

        @Override
        public void setSelection(final int position) {}

        @Override
        protected void onMeasure(final int widthMeasureSpec, final int heightMeasureSpec) {
            setMeasuredDimension(
                    MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec));
        }

        @Override
        public boolean addViewInAdapterView(
                final View view, final int index, final ViewGroup.LayoutParams layoutParams) {
            final ViewGroup.LayoutParams params =
                    layoutParams != null
                            ? layoutParams
                            : new ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT);
            return addViewInLayout(view, Math.min(index, getChildCount()), params, true);
        }

        @Override
        public void removeViewInAdapterView(final View view) {
            removeViewInLayout(view);
        }
    }

    private static final class InspectablePatternView extends GridPatternView<Adapter> {
        private int mInvalidates;

        private InspectablePatternView(final Context context) {
            super(context);
        }

        @Override
        public void invalidate() {
            mInvalidates++;
            super.invalidate();
        }

        GridPatternLayoutManager layoutManager() {
            return (GridPatternLayoutManager) sceneLayout();
        }
    }

    private static final class FixedExtentRows extends BaseAdapter {
        private final Context mContext;
        private final int mCount;
        private final int mWidth;
        private final int mHeight;

        private FixedExtentRows(
                final Context context, final int count, final int width, final int height) {
            mContext = context;
            mCount = count;
            mWidth = width;
            mHeight = height;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            view.setLayoutParams(new ViewGroup.LayoutParams(mWidth, mHeight));
            return view;
        }
    }

    private static final class Rows extends BaseAdapter {
        private final Context mContext;
        private final int mCount;

        Rows(final Context context, final int count) {
            mContext = context;
            mCount = count;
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
        public View getView(final int position, final View convertView, final ViewGroup parent) {
            final View view = convertView != null ? convertView : new View(mContext);
            if (convertView == null) {
                view.setLayoutParams(
                        new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT));
            }
            return view;
        }
    }
}
