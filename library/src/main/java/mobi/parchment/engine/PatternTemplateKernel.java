// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

/** Adapts engine group and section specifications to the shared chapter index. */
final class PatternTemplateKernel extends PatternChapterKernel.TemplateIndex {
    private final PatternGroupKernel[] mGroups;

    PatternTemplateKernel(final boolean vertical, final PatternGroupKernel[] groups) {
        super(vertical, groups, EngineGroups.INSTANCE);
        mGroups = groups;
    }

    @Override
    protected PatternIntervalKernel geometry(
            final int group, final int breadth, final int spacing, final float ratio) {
        return mGroups[group].geometry(breadth, spacing, ratio);
    }

    private static final class EngineGroups
            implements PatternChapterKernel.GroupShape<PatternGroupKernel> {
        static final EngineGroups INSTANCE = new EngineGroups();

        private EngineGroups() {}

        @Override
        public int count(final PatternGroupKernel group) {
            return group.itemCount();
        }

        @Override
        public int bottom(final PatternGroupKernel group, final int index) {
            return group.tileTop(index) + group.tileHeight(index);
        }

        @Override
        public int right(final PatternGroupKernel group, final int index) {
            return group.tileLeft(index) + group.tileWidth(index);
        }
    }

    private static final class EngineSections
            implements PatternChapterKernel.SectionPolicy<PatternViewportEngine.SectionSpec> {
        static final EngineSections INSTANCE = new EngineSections();

        private EngineSections() {}

        @Override
        public int headerExtent(final PatternViewportEngine.SectionSpec spec) {
            return spec.headerExtentPx();
        }

        @Override
        public int footerExtent(final PatternViewportEngine.SectionSpec spec) {
            return spec.footerExtentPx();
        }

        @Override
        public boolean pinned(final PatternViewportEngine.SectionSpec spec) {
            return spec.isPinnedHeader();
        }

        @Override
        public PatternChapterKernel.TemplateIndex template(
                final PatternViewportEngine.SectionSpec spec,
                final boolean vertical,
                final int count) {
            return spec.template(vertical, count);
        }

        @Override
        public PatternChapterKernel.TemplateIndex band(
                final boolean vertical, final int breadth, final int extent) {
            final PatternGroupKernel band = PatternGroupKernel.fullBand(vertical, breadth, extent);
            return new PatternTemplateKernel(vertical, new PatternGroupKernel[] {band});
        }
    }

    static PatternChapterKernel sections(
            final PatternChapterKernel.TemplateIndex fallback,
            final int[] counts,
            final PatternViewportEngine.SectionSpec[] specs) {
        if (counts.length != specs.length) {
            throw new IllegalArgumentException("Supply one section spec per section");
        }
        return new PatternChapterKernel(fallback, counts, specs, EngineSections.INSTANCE);
    }
}
