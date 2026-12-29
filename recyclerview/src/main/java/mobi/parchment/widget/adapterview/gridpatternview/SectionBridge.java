// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview.gridpatternview;

import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;
import mobi.parchment.recyclerview.internal.MainThreadPoster;
import mobi.parchment.recyclerview.internal.PatternAccessibilityBridge;
import mobi.parchment.recyclerview.internal.PatternGroupUnits;
import mobi.parchment.recyclerview.internal.PatternSectionIndexCache;

/**
 * Isolated package-private adapter bridging {@code :library}'s package-private section policy,
 * decoration painting, pinned-heading elevation, and legacy heading announcement into {@code
 * mobi.parchment.recyclerview.internal}.
 *
 * <p>Non-sectioned chaptered patterns never allocate {@link PatternChapterIndex} or {@link
 * SectionDecorations}.
 */
final class SectionBridge
        implements PatternSectionIndexCache.SectionCompiler,
                PatternAccessibilityBridge.HeadingAnnouncer {
    private final boolean mVertical;
    private final List<GridPatternGroupDefinition> mDefinitions;
    private final PinnedHeadingZ mHeadingZ = new PinnedHeadingZ();
    private final ChapterAccessibility mChapterAnnouncer = new ChapterAccessibility();
    private final RecyclerSectionDrawing mSectionDrawing;
    private PatternChapterIndex.Template mLazyFallbackIndexTemplate;
    private Object mMeasuredDecorationHandle;
    private int mMeasuredBreadth = -1;
    private PatternChapterIndex.Pixels mMeasuredDecorationPixels;

    SectionBridge(
            final boolean vertical,
            final List<GridPatternGroupDefinition> definitions,
            final MainThreadPoster poster) {
        mVertical = vertical;
        mDefinitions = definitions;
        mSectionDrawing = new RecyclerSectionDrawing(poster);
    }

    static PatternViewportEngine.GroupSpec toGroupSpec(
            final GridPatternGroupDefinition snapshot, final boolean vertical) {
        return PatternViewportEngine.GroupSpec.of(vertical, toTileSpecs(snapshot));
    }

    static PatternGroupUnits toGroupUnits(
            final GridPatternGroupDefinition snapshot, final boolean vertical) {
        return PatternGroupUnits.of(vertical, toTileSpecs(snapshot));
    }

    private static List<PatternViewportEngine.TileSpec> toTileSpecs(
            final GridPatternGroupDefinition snapshot) {
        final int count = snapshot.getNumberOfItems();
        final List<PatternViewportEngine.TileSpec> tiles =
                new ArrayList<PatternViewportEngine.TileSpec>(count);
        for (int i = 0; i < count; i++) {
            final GridPatternItemDefinition item = snapshot.itemAt(i);
            tiles.add(
                    new PatternViewportEngine.TileSpec(
                            item.getTop(), item.getLeft(), item.getHeight(), item.getWidth()));
        }
        return tiles;
    }

    @Override
    public PatternSectionIndexCache.CompiledSections compile(
            final int[] counts, final SectionLayout[] layouts) {
        if (counts.length != layouts.length) {
            throw new IllegalArgumentException("Supply one layout per section");
        }
        final IdentityHashMap<SectionLayout, Integer> maxBodyByLayout =
                new IdentityHashMap<SectionLayout, Integer>();
        boolean hasDecorations = false;
        long total = 0L;
        for (int i = 0; i < counts.length; i++) {
            final int count = counts[i];
            total += count;
            if (count < 0 || total > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Invalid combined section item count");
            }
            if (count == 0) continue;
            final SectionLayout layout = layouts[i];
            if (layout == null) continue;
            hasDecorations |= layout.mDecoration != null;
            final int body = layout.bodyCount(count);
            final Integer previous = maxBodyByLayout.get(layout);
            if (previous == null || body > previous.intValue()) {
                maxBodyByLayout.put(layout, Integer.valueOf(body));
            }
        }
        final IdentityHashMap<SectionLayout, ResolvedSpec> resolvedCache =
                new IdentityHashMap<SectionLayout, ResolvedSpec>(maxBodyByLayout.size());
        final PatternViewportEngine.SectionSpec[] specs =
                new PatternViewportEngine.SectionSpec[counts.length];
        final PatternGroupUnits[][] bodyUnits = new PatternGroupUnits[counts.length][];
        for (int i = 0; i < counts.length; i++) {
            final SectionLayout layout = layouts[i];
            if (counts[i] == 0 || layout == null) continue;
            ResolvedSpec resolved = resolvedCache.get(layout);
            if (resolved == null) {
                resolved = resolveSectionLayout(layout, maxBodyByLayout.get(layout).intValue());
                resolvedCache.put(layout, resolved);
            }
            specs[i] = resolved.mSpec;
            bodyUnits[i] = resolved.mUnits;
        }
        final Object decorationHandle =
                hasDecorations
                        ? PatternChapterIndex.sections(fallbackIndexTemplate(), counts, layouts)
                        : null;
        return new PatternSectionIndexCache.CompiledSections(specs, bodyUnits, decorationHandle);
    }

    private PatternChapterIndex.Template fallbackIndexTemplate() {
        if (mLazyFallbackIndexTemplate == null) {
            mLazyFallbackIndexTemplate = new PatternChapterIndex.Template(mVertical, mDefinitions);
        }
        return mLazyFallbackIndexTemplate;
    }

    private ResolvedSpec resolveSectionLayout(final SectionLayout layout, final int maxBody) {
        final int header = layout.mHeaderExtent;
        final boolean pinned = layout.mPinnedHeader;
        final int footer = layout.mFooterExtent;
        if (maxBody <= 0) {
            return new ResolvedSpec(
                    PatternViewportEngine.SectionSpec.grid(1, header, pinned, footer), null);
        }
        final int probeCount = maxBody + (header > 0 ? 1 : 0) + (footer > 0 ? 1 : 0);
        final PatternChapterIndex probe =
                PatternChapterIndex.sections(
                        fallbackIndexTemplate(),
                        new int[] {probeCount},
                        new SectionLayout[] {layout});
        final int bodyStartGroup = header > 0 ? 1 : 0;
        final int bodyEndGroup = probe.groupCount() - (footer > 0 ? 1 : 0);
        final List<GridPatternGroupDefinition> uniqueDefs =
                new ArrayList<GridPatternGroupDefinition>();
        GridPatternGroupDefinition firstDef = null;
        for (int group = bodyStartGroup; group < bodyEndGroup; group++) {
            final GridPatternGroupDefinition def = probe.definition(group);
            if (firstDef == null) {
                firstDef = def;
            } else if (def == firstDef) {
                break;
            }
            uniqueDefs.add(def);
        }
        if (uniqueDefs.size() == 1 && isEqualLaneGrid(uniqueDefs.get(0), mVertical)) {
            final GridPatternGroupDefinition single = uniqueDefs.get(0);
            final int lanes = mVertical ? single.getWidth() : single.getHeight();
            final int occupied = Math.min(lanes, maxBody);
            return new ResolvedSpec(
                    PatternViewportEngine.SectionSpec.grid(lanes, header, pinned, footer),
                    new PatternGroupUnits[] {PatternGroupUnits.equalLanes(mVertical, occupied)});
        }
        final List<PatternViewportEngine.GroupSpec> groupSpecs =
                new ArrayList<PatternViewportEngine.GroupSpec>(uniqueDefs.size());
        final PatternGroupUnits[] units = new PatternGroupUnits[uniqueDefs.size()];
        for (int i = 0; i < uniqueDefs.size(); i++) {
            final GridPatternGroupDefinition def = uniqueDefs.get(i);
            groupSpecs.add(toGroupSpec(def, mVertical));
            units[i] = toGroupUnits(def, mVertical);
        }
        return new ResolvedSpec(
                PatternViewportEngine.SectionSpec.mosaic(groupSpecs, header, pinned, footer),
                units);
    }

    private static boolean isEqualLaneGrid(
            final GridPatternGroupDefinition def, final boolean vertical) {
        final int count = def.getNumberOfItems();
        if (count <= 0) return false;
        final int lanes = vertical ? def.getWidth() : def.getHeight();
        if (lanes < count) return false;
        for (int i = 0; i < count; i++) {
            final GridPatternItemDefinition tile = def.itemAt(i);
            final int expectedTop = vertical ? 0 : i;
            final int expectedLeft = vertical ? i : 0;
            if (tile.getTop() != expectedTop
                    || tile.getLeft() != expectedLeft
                    || tile.getHeight() != 1
                    || tile.getWidth() != 1) {
                return false;
            }
        }
        return true;
    }

    void attach(final RecyclerView host) {
        mSectionDrawing.attach(host);
    }

    void detach(final RecyclerView host) {
        mHeadingZ.clear();
        mSectionDrawing.detach(host);
        mMeasuredDecorationHandle = null;
        mMeasuredDecorationPixels = null;
        mMeasuredBreadth = -1;
    }

    void clearHeadingZ() {
        mHeadingZ.clear();
    }

    void placeHeadingZ(final ViewGroup parent, final View pinned) {
        mHeadingZ.place(parent, pinned);
    }

    void clearDecorations() {
        mSectionDrawing.clear();
    }

    void commitDecorations(
            final PatternSectionIndexCache.Snapshot snapshot,
            final int breadth,
            final int spacing,
            final float ratio,
            final long offset,
            final View pinned,
            final boolean reverseLayout) {
        if (snapshot == null || !snapshot.hasDecorations()) {
            mSectionDrawing.clear();
            return;
        }
        final Object handle = snapshot.decorationHandle();
        if (mMeasuredDecorationHandle != handle || mMeasuredBreadth != breadth) {
            mMeasuredDecorationHandle = handle;
            mMeasuredBreadth = breadth;
            mMeasuredDecorationPixels =
                    ((PatternChapterIndex) handle).measure(breadth, spacing, ratio);
        }
        mSectionDrawing.commit(mMeasuredDecorationPixels, mVertical, offset, pinned, reverseLayout);
    }

    @Override
    public void announceHeadingArrival(final int first, final View heading) {
        mChapterAnnouncer.arrived(first, heading);
    }

    private static final class ResolvedSpec {
        final PatternViewportEngine.SectionSpec mSpec;
        final PatternGroupUnits[] mUnits;

        ResolvedSpec(
                final PatternViewportEngine.SectionSpec spec, final PatternGroupUnits[] units) {
            mSpec = spec;
            mUnits = units;
        }
    }
}
