// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.Nullable;

/** Adapts engine group and section specifications to the shared chapter index. */
final class PatternTemplateKernel extends PatternChapterKernel.TemplateIndex {
    static final PatternChapterKernel.SectionPolicy<SectionDescriptor> SECTION_POLICY =
            EngineSections.INSTANCE;

    /** Package-private base section descriptor extended by the public section spec holder. */
    static class SectionDescriptor {
        final int mLanes;
        @Nullable final PatternGroupKernel[] mGroups;
        final int mHeaderExtentPx;
        final boolean mPinnedHeader;
        final int mFooterExtentPx;
        private volatile PatternTemplateKernel mVerticalTemplate;
        private volatile PatternTemplateKernel mHorizontalTemplate;

        SectionDescriptor(
                final int lanes,
                @Nullable final PatternGroupKernel[] groups,
                final int headerExtentPx,
                final boolean pinnedHeader,
                final int footerExtentPx) {
            mLanes = lanes;
            mGroups = groups;
            mHeaderExtentPx = headerExtentPx;
            mPinnedHeader = pinnedHeader;
            mFooterExtentPx = footerExtentPx;
        }

        final PatternTemplateKernel template(final boolean vertical, final int count) {
            final PatternTemplateKernel previous =
                    vertical ? mVerticalTemplate : mHorizontalTemplate;
            final int occupied = Math.min(mLanes, count);
            if (previous != null && (mGroups != null || previous.firstGroupSize() >= occupied)) {
                return previous;
            }
            final PatternTemplateKernel resolved;
            if (mGroups == null) {
                resolved =
                        new PatternTemplateKernel(
                                vertical,
                                new PatternGroupKernel[] {
                                    PatternGroupKernel.equalLanes(vertical, mLanes, occupied)
                                });
            } else {
                final PatternGroupKernel[] oriented = new PatternGroupKernel[mGroups.length];
                for (int i = 0; i < mGroups.length; i++) {
                    oriented[i] = mGroups[i].forAxis(vertical);
                }
                resolved = new PatternTemplateKernel(vertical, oriented);
            }
            if (vertical) {
                mVerticalTemplate = resolved;
            } else {
                mHorizontalTemplate = resolved;
            }
            return resolved;
        }
    }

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
            return group.mTops.length;
        }

        @Override
        public int bottom(final PatternGroupKernel group, final int index) {
            return group.mTops[index] + group.mHeights[index];
        }

        @Override
        public int right(final PatternGroupKernel group, final int index) {
            return group.mLefts[index] + group.mWidths[index];
        }
    }

    private static final class EngineSections
            implements PatternChapterKernel.SectionPolicy<SectionDescriptor> {
        static final EngineSections INSTANCE = new EngineSections();

        private EngineSections() {}

        @Override
        public int headerExtent(final SectionDescriptor spec) {
            return spec.mHeaderExtentPx;
        }

        @Override
        public int footerExtent(final SectionDescriptor spec) {
            return spec.mFooterExtentPx;
        }

        @Override
        public boolean pinned(final SectionDescriptor spec) {
            return spec.mPinnedHeader;
        }

        @Override
        public PatternChapterKernel.TemplateIndex template(
                final SectionDescriptor spec, final boolean vertical, final int count) {
            return spec.template(vertical, count);
        }

        @Override
        public PatternChapterKernel.TemplateIndex band(
                final boolean vertical, final int breadth, final int extent) {
            final PatternGroupKernel band = PatternGroupKernel.fullBand(vertical, breadth, extent);
            return new PatternTemplateKernel(vertical, new PatternGroupKernel[] {band});
        }
    }
}
