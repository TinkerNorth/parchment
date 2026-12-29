// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import java.util.Collections;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;

/** Retains native group definitions and decorations alongside the shared chapter index. */
final class PatternChapterIndex extends PatternViewportEngine.Chapters {
    private final SectionLayout[] mLayouts;
    private final boolean mHasDecorations;

    PatternChapterIndex(final Template template, final int[] starts, final int itemCount) {
        super(template, starts, itemCount);
        mLayouts = null;
        mHasDecorations = false;
    }

    static PatternChapterIndex sections(
            final Template fallback, final int[] counts, final SectionLayout[] layouts) {
        if (counts.length != layouts.length) {
            throw new IllegalArgumentException("Supply one layout per section");
        }
        return new PatternChapterIndex(fallback, counts, layouts);
    }

    private PatternChapterIndex(
            final Template fallback, final int[] counts, final SectionLayout[] layouts) {
        super(fallback, counts, layouts, ViewSections.INSTANCE);
        mLayouts = new SectionLayout[sectionCount()];
        boolean decorated = false;
        int section = 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == 0) continue;
            final SectionLayout layout = layouts[i];
            mLayouts[section++] = layout;
            decorated |= layout != null && layout.mDecoration != null;
        }
        mHasDecorations = decorated;
    }

    boolean hasDecorations() {
        return mHasDecorations;
    }

    GridPatternGroupDefinition definition(final int group) {
        final int chapter = chapterForGroup(group);
        final Template template = (Template) template(chapter);
        return template.mDefinitions[definitionIndex(chapter, group)];
    }

    // Keep the exact nested return type used by the 3.1.0 RecyclerView bridge.
    static final class PinnedHeader extends PatternViewportEngine.Chapters.PinnedHeader {
        private PinnedHeader(
                final int group,
                final int position,
                final long start,
                final long end,
                final int extent) {
            super(group, position, start, end, extent);
        }
    }

    @Override
    protected PinnedHeader createHeader(
            final int group,
            final int position,
            final long start,
            final long end,
            final int extent) {
        return new PinnedHeader(group, position, start, end, extent);
    }

    private static final class ViewSections implements SectionPolicy<SectionLayout> {
        static final ViewSections INSTANCE = new ViewSections();

        private ViewSections() {}

        @Override
        public int headerExtent(final SectionLayout layout) {
            return layout.mHeaderExtent;
        }

        @Override
        public int footerExtent(final SectionLayout layout) {
            return layout.mFooterExtent;
        }

        @Override
        public boolean pinned(final SectionLayout layout) {
            return layout.mPinnedHeader;
        }

        @Override
        public Template template(
                final SectionLayout layout, final boolean vertical, final int count) {
            return layout.template(vertical, count);
        }

        @Override
        public Template band(final boolean vertical, final int breadth, final int extent) {
            final GridPatternGroupDefinition band =
                    GridPatternGroupDefinition.fullBand(vertical, breadth, extent);
            return new Template(vertical, Collections.singletonList(band));
        }
    }

    private static final class ViewGroups implements GroupShape<GridPatternGroupDefinition> {
        static final ViewGroups INSTANCE = new ViewGroups();

        private ViewGroups() {}

        @Override
        public int count(final GridPatternGroupDefinition definition) {
            return definition.getNumberOfItems();
        }

        @Override
        public int bottom(final GridPatternGroupDefinition definition, final int index) {
            final GridPatternItemDefinition tile = definition.itemAt(index);
            return tile.getTop() + tile.getHeight();
        }

        @Override
        public int right(final GridPatternGroupDefinition definition, final int index) {
            final GridPatternItemDefinition tile = definition.itemAt(index);
            return tile.getLeft() + tile.getWidth();
        }
    }

    static final class Template extends TemplateIndex {
        private final GridPatternGroupDefinition[] mDefinitions;

        Template(final boolean vertical, final List<GridPatternGroupDefinition> definitions) {
            this(vertical, definitions.toArray(new GridPatternGroupDefinition[0]));
        }

        private Template(final boolean vertical, final GridPatternGroupDefinition[] definitions) {
            super(vertical, definitions, ViewGroups.INSTANCE);
            mDefinitions = definitions;
        }

        @Override
        protected PatternGeometry geometry(
                final int group, final int breadth, final int spacing, final float ratio) {
            return mDefinitions[group].geometry(breadth, spacing, ratio);
        }
    }

    /** Occupied extent and adapter items of one nonempty section in a measured snapshot. */
    static final class SectionRange {
        final int mFirstPosition;
        final int mItemCount;
        final long mStart;
        final long mOccupiedEnd;
        final SectionLayout mLayout;

        private SectionRange(
                final int first,
                final int count,
                final long start,
                final long end,
                final SectionLayout layout) {
            mFirstPosition = first;
            mItemCount = count;
            mStart = start;
            mOccupiedEnd = end;
            mLayout = layout;
        }
    }

    Pixels measure(final MeasuredTemplate template) {
        return new Pixels(this, new MeasuredTemplate[] {template});
    }

    Pixels measure(final int breadth, final int spacing, final float ratio) {
        return new Pixels(this, measureTemplates(breadth, spacing, ratio));
    }

    static final class Pixels extends PixelIndex<SectionRange> {
        private final SectionLayout[] mLayouts;

        private Pixels(final PatternChapterIndex index, final MeasuredTemplate[] measured) {
            super(index, measured, new SectionRange[index.sectionCount()]);
            mLayouts = index.mLayouts;
        }

        @Override
        protected SectionRange createRange(
                final int ordinal,
                final int position,
                final int count,
                final long start,
                final long end) {
            final SectionLayout layout = mLayouts == null ? null : mLayouts[ordinal];
            return new SectionRange(position, count, start, end, layout);
        }

        PinnedHeader pinnedHeaderAt(final long leading) {
            return (PinnedHeader) headerAt(leading);
        }

        PatternGeometry geometry(final int group) {
            return (PatternGeometry) groupGeometry(group);
        }
    }
}
