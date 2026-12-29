// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.database.DataSetObserver;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.util.SparseArray;
import android.util.SparseBooleanArray;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListAdapter;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import mobi.parchment.widget.adapterview.listview.FixedItemExtentProvider;
import mobi.parchment.widget.adapterview.listview.ItemExtentProvider;

/** Presents a sequence of platform adapters as one adapter. */
public final class SectionAdapter extends IncrementalAdapter
        implements StableIdLookup, FixedItemExtentProvider, ItemExtentProvider {
    /** Determines how child item IDs identify rows in the composite. */
    public enum StableIdMode {
        /** The composite reports that its IDs are unstable. */
        NONE,
        /** Children provide full-width stable IDs that are unique throughout the composite. */
        SHARED,
        /** Children provide signed 32-bit stable IDs within explicit persistent section keys. */
        ISOLATED
    }

    /** Determines which child adapters can receive each other's recycled rows. */
    public enum ViewTypeMode {
        /** Each installed section owns a separate set of row types. */
        ISOLATED,
        /** Equal local type numbers across sections must describe interchangeable views. */
        SHARED
    }

    /** Determines how rows in a collapsed keyed section are exposed by the composite adapter. */
    public enum CollapseMode {
        /** Hides every row in the section while collapsed. */
        HIDE_ALL,
        /** Keeps the section's first row (local position {@code 0}) visible as a header row. */
        KEEP_FIRST_ROW_HEADER
    }

    /** Returned for an unkeyed child or an adapter outside this composite's immediate sections. */
    public static final int NO_SECTION_KEY = -1;

    private static final String STATE_COLLAPSED_KEYS = "mobi.parchment.section.COLLAPSED_KEYS";

    private final boolean[] mUsedTypes;
    private final StableIdMode mStableIdMode;
    private final SparseArray<Section> mKeyedSections = new SparseArray<>(0);
    private final Map<Adapter, Section> mNamedChildren = new IdentityHashMap<>(0);
    private final ViewTypeMode mViewTypeMode;
    private final List<Section> mSections = new ArrayList<>();
    private final Map<View, Type> mBindings = new WeakHashMap<>();
    private int mObservers;
    private WeakReference<SectionAdapter> mOwner = new WeakReference<>(null);
    private boolean mNeedsFullRefresh;
    private boolean mIndexValid;
    private Topology mTopology = new Topology();
    private long mExtentGeneration;
    private long mIndexedCount;

    /**
     * Reserves the maximum number of active row types. In shared-ID mode, all sections must supply
     * stable IDs that are unique across the entire composite.
     *
     * @param viewTypeCapacity positive maximum number of distinct view types
     * @param sharedStableIds {@code true} for {@link StableIdMode#SHARED}, {@code false} for {@link
     *     StableIdMode#NONE}
     */
    public SectionAdapter(final int viewTypeCapacity, final boolean sharedStableIds) {
        this(
                viewTypeCapacity,
                sharedStableIds ? StableIdMode.SHARED : StableIdMode.NONE,
                ViewTypeMode.ISOLATED);
    }

    /**
     * Reserves a fixed number of row types. Isolated types require the sum of the installed child
     * type counts. Shared types require the largest child type count.
     *
     * @param viewTypeCapacity positive view-type capacity
     * @param stableIdMode policy mapping child item IDs into the composite
     * @param viewTypeMode policy governing view-type isolation or sharing across sections
     */
    public SectionAdapter(
            final int viewTypeCapacity,
            final StableIdMode stableIdMode,
            final ViewTypeMode viewTypeMode) {
        if (viewTypeCapacity < 1) throw new IllegalArgumentException("Empty view type capacity");
        mUsedTypes = new boolean[viewTypeCapacity];
        mStableIdMode = Objects.requireNonNull(stableIdMode);
        mViewTypeMode = Objects.requireNonNull(viewTypeMode);
    }

    /**
     * Returns the number of immediate child adapters, including empty children.
     *
     * @return immediate section count
     */
    public int getSectionCount() {
        return mSections.size();
    }

    /**
     * Returns the immediate child adapter at its current section index.
     *
     * @param index zero-based section index
     * @return immediate child adapter
     */
    public Adapter getSectionAdapter(final int index) {
        return mSections.get(index).mAdapter;
    }

    /**
     * Returns the persistent key for this immediate child, or {@link #NO_SECTION_KEY}.
     *
     * @param child immediate child adapter
     * @return persistent section key, or {@link #NO_SECTION_KEY}
     */
    public int getSectionKey(final Adapter child) {
        final Section section = mNamedChildren.get(child);
        return section == null ? NO_SECTION_KEY : section.mKey;
    }

    /**
     * Expands or collapses an installed keyed section and emits exact incremental range deltas.
     *
     * @param sectionKey persistent key of an installed section
     * @param expanded {@code true} to expand the section, {@code false} to collapse it
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     */
    @MainThread
    public void setSectionExpanded(final int sectionKey, final boolean expanded) {
        final Section section = requireKeyedSection(sectionKey);
        if (section.mExpanded == expanded) return;
        final int offset = offsetOf(section);
        final int previousVisible = section.liveVisibleCount();
        section.mExpanded = expanded;
        final int nextVisible = section.liveVisibleCount();
        if (nextVisible > previousVisible && liveRowCountBefore(null) > Integer.MAX_VALUE) {
            section.mExpanded = !expanded;
            throw new IllegalStateException("Too many combined rows");
        }
        section.mPreviousCount = nextVisible;
        invalidateIndex();
        emitVisibilityDelta(offset, previousVisible, nextVisible);
    }

    /**
     * Returns whether an installed keyed section is currently expanded. Sections default to
     * expanded ({@code true}).
     *
     * @param sectionKey persistent key of an installed section
     * @return {@code true} if expanded, {@code false} if collapsed
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     */
    public boolean isSectionExpanded(final int sectionKey) {
        return requireKeyedSection(sectionKey).mExpanded;
    }

    /**
     * Configures how an installed keyed section behaves while collapsed. Defaults to {@link
     * CollapseMode#HIDE_ALL}. If the section is already collapsed and the visible row count
     * changes, emits an exact range delta.
     *
     * @param sectionKey persistent key of an installed section
     * @param mode non-null collapse visibility mode
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     * @throws NullPointerException if {@code mode} is {@code null}
     */
    @MainThread
    public void setSectionCollapseMode(final int sectionKey, @NonNull final CollapseMode mode) {
        Objects.requireNonNull(mode, "mode");
        final Section section = requireKeyedSection(sectionKey);
        if (section.mCollapseMode == mode) return;
        final CollapseMode previousMode = section.mCollapseMode;
        final int offset = offsetOf(section);
        final int previousVisible = section.liveVisibleCount();
        section.mCollapseMode = mode;
        final int nextVisible = section.liveVisibleCount();
        if (nextVisible > previousVisible && liveRowCountBefore(null) > Integer.MAX_VALUE) {
            section.mCollapseMode = previousMode;
            throw new IllegalStateException("Too many combined rows");
        }
        section.mPreviousCount = nextVisible;
        invalidateIndex();
        emitVisibilityDelta(offset, previousVisible, nextVisible);
    }

    /**
     * Returns the configured collapse mode for an installed keyed section.
     *
     * @param sectionKey persistent key of an installed section
     * @return active {@link CollapseMode}
     * @throws IllegalArgumentException if {@code sectionKey} does not match an installed keyed
     *     section
     */
    @NonNull
    public CollapseMode getSectionCollapseMode(final int sectionKey) {
        return requireKeyedSection(sectionKey).mCollapseMode;
    }

    /**
     * Saves the set of currently collapsed keyed sections into a {@link Bundle} for state
     * restoration across configuration changes.
     *
     * @return newly created {@link Bundle} encoding collapsed section keys
     */
    @NonNull
    public Bundle saveExpandedState() {
        int collapsedCount = 0;
        for (int index = 0; index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            if (section.mKey != NO_SECTION_KEY && !section.mExpanded) {
                collapsedCount++;
            }
        }
        final int[] collapsedKeys = new int[collapsedCount];
        int out = 0;
        for (int index = 0; index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            if (section.mKey != NO_SECTION_KEY && !section.mExpanded) {
                collapsedKeys[out++] = section.mKey;
            }
        }
        final Bundle state = new Bundle();
        state.putIntArray(STATE_COLLAPSED_KEYS, collapsedKeys);
        return state;
    }

    /**
     * Restores expanded and collapsed states for matching installed keyed sections from a bundle
     * previously returned by {@link #saveExpandedState()}.
     *
     * @param state saved state bundle, or {@code null} for a no-op
     */
    @MainThread
    public void restoreExpandedState(@Nullable final Bundle state) {
        if (state == null || !state.containsKey(STATE_COLLAPSED_KEYS)) return;
        final int[] collapsedKeys = state.getIntArray(STATE_COLLAPSED_KEYS);
        final SparseBooleanArray collapsed = new SparseBooleanArray();
        if (collapsedKeys != null) {
            for (int index = 0; index < collapsedKeys.length; index++) {
                collapsed.put(collapsedKeys[index], true);
            }
        }
        for (int index = 0; index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            if (section.mKey == NO_SECTION_KEY) continue;
            final boolean shouldBeExpanded = !collapsed.get(section.mKey, false);
            if (section.mExpanded != shouldBeExpanded) {
                setSectionExpanded(section.mKey, shouldBeExpanded);
            }
        }
    }

    private Section requireKeyedSection(final int sectionKey) {
        final Section section = mKeyedSections.get(sectionKey);
        if (section == null) {
            throw new IllegalArgumentException("Section key is not installed: " + sectionKey);
        }
        return section;
    }

    private void emitVisibilityDelta(
            final int offset, final int previousVisible, final int nextVisible) {
        if (nextVisible == previousVisible) return;
        if (nextVisible < previousVisible) {
            notifyItemRangeRemoved(offset + nextVisible, previousVisible - nextVisible);
        } else {
            notifyItemRangeInserted(offset + previousVisible, nextVisible - previousVisible);
        }
    }

    /**
     * Installs an unkeyed section in NONE or SHARED stable-ID mode.
     *
     * @param index insertion index among immediate sections
     * @param adapter child adapter to insert
     */
    @MainThread
    public void insertSection(final int index, final Adapter adapter) {
        if (mStableIdMode == StableIdMode.ISOLATED)
            throw new IllegalArgumentException("Isolated IDs require a section key");
        installSection(index, adapter, NO_SECTION_KEY);
    }

    /**
     * Installs a named section in any stable-ID mode. Keep the nonnegative key unique across
     * installed sections and stable for this logical section across removal and recreation.
     *
     * @param index insertion index among immediate sections
     * @param adapter child adapter to insert
     * @param sectionKey nonnegative persistent key unique across installed sections
     */
    @MainThread
    public void insertSection(final int index, final Adapter adapter, final int sectionKey) {
        if (sectionKey < 0) throw new IllegalArgumentException("Negative section key");
        if (mKeyedSections.get(sectionKey) != null)
            throw new IllegalArgumentException("Duplicate section key");
        installSection(index, adapter, sectionKey);
    }

    private void installSection(final int index, final Adapter adapter, final int sectionKey) {
        if (index < 0 || index > mSections.size()) throw new IndexOutOfBoundsException();
        final SectionAdapter root = root();
        final Topology topology = root.mTopology;
        final Set<Adapter> installed = Collections.newSetFromMap(new IdentityHashMap<>());
        addTree(root, installed);
        if (!addTree(adapter, installed))
            throw new IllegalArgumentException("Repeated section or cycle");
        if (adapter instanceof SectionAdapter && ((SectionAdapter) adapter).mOwner.get() != null) {
            throw new IllegalArgumentException("Nested composite already has a parent");
        }
        final long total = root.rowCountBefore(null) + rowCount(adapter);
        if (total > Integer.MAX_VALUE) throw new IllegalArgumentException("Too many combined rows");
        if (hasStableIds() && !adapter.hasStableIds()) {
            throw new IllegalArgumentException("Stable IDs require a stable adapter");
        }
        final int typeCount = adapter.getViewTypeCount();
        if (!topology.isCurrent())
            throw new IllegalStateException("Section tree changed during installation");
        final Section section = new Section(this, adapter, allocateTypes(typeCount), sectionKey);
        mSections.add(index, section);
        if (sectionKey != NO_SECTION_KEY) {
            mKeyedSections.put(sectionKey, section);
            mNamedChildren.put(adapter, section);
        }
        if (adapter instanceof SectionAdapter) {
            ((SectionAdapter) adapter).mOwner = new WeakReference<>(this);
        }
        invalidateIndex();
        if (mObservers > 0) section.observe();
        notifyItemRangeInserted(offsetOf(section), adapter.getCount());
    }

    /**
     * Removes the immediate section adapter at {@code index} and notifies observers.
     *
     * @param index zero-based section index to remove
     */
    @MainThread
    public void removeSection(final int index) {
        final Section section = mSections.get(index);
        final long previousTotal = rowCountBefore(null);
        final long start = rowCountBefore(section);
        final long count = section.liveVisibleRowCount();
        if (mObservers > 0) section.mAdapter.unregisterDataSetObserver(section);
        mSections.remove(index);
        if (section.mKey != NO_SECTION_KEY) {
            mKeyedSections.remove(section.mKey);
            mNamedChildren.remove(section.mAdapter);
        }
        invalidateIndex();
        if (section.mAdapter instanceof SectionAdapter) {
            ((SectionAdapter) section.mAdapter).mOwner.clear();
        }
        if (mViewTypeMode == ViewTypeMode.ISOLATED) {
            for (final Type type : section.mTypes) mUsedTypes[type.mIndex] = false;
        }
        if (previousTotal > Integer.MAX_VALUE || mNeedsFullRefresh) {
            mNeedsFullRefresh = previousTotal - count > Integer.MAX_VALUE;
            if (!mNeedsFullRefresh) notifyDataSetChanged();
        } else {
            notifyItemRangeRemoved((int) start, (int) count);
        }
    }

    private SectionAdapter root() {
        SectionAdapter current = this;
        SectionAdapter owner = mOwner.get();
        while (owner != null) {
            current = owner;
            owner = current.mOwner.get();
        }
        return current;
    }

    private static boolean addTree(final Adapter adapter, final Set<Adapter> installed) {
        if (!installed.add(adapter)) return false;
        if (adapter instanceof SectionAdapter) {
            final SectionAdapter composite = (SectionAdapter) adapter;
            for (final Section section : composite.mSections) {
                if (!addTree(section.mAdapter, installed)) return false;
            }
        }
        return true;
    }

    private Type[] allocateTypes(final int count) {
        if (count < 1 || count > mUsedTypes.length)
            throw new IllegalArgumentException("Insufficient view type capacity");
        if (mViewTypeMode == ViewTypeMode.SHARED) return sharedTypes(count);
        return allocateIsolatedTypes(count);
    }

    private static Type[] sharedTypes(final int count) {
        final Type[] types = new Type[count];
        for (int index = 0; index < count; index++) types[index] = new Type(index);
        return types;
    }

    private Type[] allocateIsolatedTypes(final int count) {
        final Type[] types = new Type[count];
        int found = 0;
        for (int index = 0; index < mUsedTypes.length && found < count; index++) {
            if (!mUsedTypes[index]) types[found++] = new Type(index);
        }
        if (found < count) throw new IllegalArgumentException("Insufficient view type capacity");
        for (final Type type : types) mUsedTypes[type.mIndex] = true;
        return types;
    }

    @Override
    public void registerDataSetObserver(final DataSetObserver observer) {
        if (mObservers == 0) prepareObservation();
        super.registerDataSetObserver(observer);
        mObservers++;
        if (mObservers == 1) {
            for (final Section section : mSections) section.observe();
        }
    }

    private void prepareObservation() {
        long start = 0;
        for (final Section section : mSections) {
            section.mStart = start;
            section.mPreviousCount = section.liveVisibleCount();
            start += section.mPreviousCount;
        }
        mIndexedCount = checkedOffset(start);
        mIndexValid = true;
    }

    @Override
    public void unregisterDataSetObserver(final DataSetObserver observer) {
        super.unregisterDataSetObserver(observer);
        mObservers--;
        if (mObservers == 0) {
            invalidateIndex();
            for (final Section section : mSections)
                section.mAdapter.unregisterDataSetObserver(section);
        }
    }

    @Override
    public int getCount() {
        return offsetOf(null);
    }

    @Override
    int countForUpdate() {
        refreshObservedCounts();
        return getCount();
    }

    @Override
    public void notifyDataSetChanged() {
        refreshObservedCounts();
        super.notifyDataSetChanged();
    }

    @Override
    public void notifyDataSetInvalidated() {
        refreshObservedCounts();
        super.notifyDataSetInvalidated();
    }

    private void refreshObservedCounts() {
        if (mObservers == 0) return;
        invalidateIndex();
        for (final Section section : mSections) {
            if (section.mAdapter instanceof SectionAdapter) {
                final SectionAdapter nested = (SectionAdapter) section.mAdapter;
                nested.refreshObservedCounts();
            }
            section.mPreviousCount = section.liveVisibleCount();
        }
    }

    private int offsetOf(final Section target) {
        final long offset = rowCountBefore(target);
        return checkedOffset(offset);
    }

    private static int checkedOffset(final long offset) {
        if (offset > Integer.MAX_VALUE) throw new IllegalStateException("Too many combined rows");
        return (int) offset;
    }

    private static long rowCount(final Adapter adapter) {
        if (adapter instanceof SectionAdapter)
            return ((SectionAdapter) adapter).rowCountBefore(null);
        return adapter.getCount();
    }

    private long rowCountBefore(final Section target) {
        if (mObservers == 0) return liveRowCountBefore(target);
        return indexedRowCountBefore(target);
    }

    private long liveRowCountBefore(final Section target) {
        long offset = 0;
        for (final Section section : mSections) {
            if (section == target) break;
            offset += section.liveVisibleRowCount();
        }
        return offset;
    }

    private long indexedRowCountBefore(final Section target) {
        if (!mIndexValid) rebuildIndex();
        if (target == null) return mIndexedCount;
        return target.mStart;
    }

    private void rebuildIndex() {
        long start = 0;
        for (final Section section : mSections) {
            section.mStart = start;
            start += section.observedCount();
        }
        mIndexedCount = start;
        mIndexValid = true;
    }

    private void invalidateIndex() {
        mTopology.mCurrent = false;
        mTopology = new Topology();
        mExtentGeneration++;
        mIndexValid = false;
        final SectionAdapter owner = mOwner.get();
        if (owner != null) owner.invalidateIndex();
    }

    private boolean consumePendingRefresh() {
        if (rowCountBefore(null) > Integer.MAX_VALUE) {
            mNeedsFullRefresh = true;
            throw new IllegalStateException("Too many combined rows");
        }
        final boolean refresh = mNeedsFullRefresh;
        mNeedsFullRefresh = false;
        return refresh;
    }

    private Section sectionAt(final int position) {
        final Section section = findSection(position);
        if (section == null) throw new IndexOutOfBoundsException();
        return section;
    }

    private Section findSection(final int position) {
        if (position < 0) return null;
        if (mObservers == 0) return liveSectionAt(position);
        return indexedSectionAt(position);
    }

    private Section liveSectionAt(final int position) {
        final Topology topology = mTopology;
        long start = 0;
        for (int index = 0; index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            final int count = section.liveVisibleCount();
            if (!topology.mCurrent) return null;
            final long end = start + count;
            if (position < end) {
                section.mStart = start;
                return section;
            }
            start = end;
        }
        return null;
    }

    boolean isCollapsedHeaderAt(final int position) {
        if (position < 0) return false;
        final Section section = findSection(position);
        return section != null
                && !section.mExpanded
                && section.mCollapseMode == CollapseMode.KEEP_FIRST_ROW_HEADER
                && section.localPosition(position) == 0;
    }

    private Section indexedSectionAt(final int position) {
        final long total = indexedRowCountBefore(null);
        if (position >= total) return null;
        int low = 0;
        int high = mSections.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            final Section section = mSections.get(middle);
            if (section.mStart <= position) low = middle + 1;
            else high = middle;
        }
        return mSections.get(low - 1);
    }

    @Override
    public int getFixedItemExtent(final ViewGroup viewport, final boolean vertical) {
        final Topology topology = mTopology;
        int common = 0;
        for (int index = 0; index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            final int count = section.liveVisibleCount();
            if (!topology.mCurrent) return 0;
            if (count == 0) continue;
            final int extent = section.fixedExtent(viewport, vertical);
            if (!topology.mCurrent || extent <= 0 || (common > 0 && extent != common)) return 0;
            common = extent;
        }
        return common;
    }

    @Override
    public int getItemExtent(final int position, final ViewGroup viewport, final boolean vertical) {
        final Topology topology = mTopology;
        final Section section = findSection(position);
        if (section == null) return 0;
        final int local = section.localPosition(position);
        final int extent = section.itemExtent(local, viewport, vertical);
        return topology.mCurrent ? Math.max(0, extent) : 0;
    }

    @Override
    public long getItemExtentPrefix(
            final int exclusiveEnd, final ViewGroup viewport, final boolean vertical) {
        if (exclusiveEnd < 0) return -1;
        final Topology topology = mTopology;
        int remaining = exclusiveEnd;
        long total = 0;
        for (int index = 0; remaining > 0 && index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            final int count = section.liveVisibleCount();
            if (!topology.isCurrent()) return -1;
            final int included = Math.min(count, remaining);
            if (included == 0) continue;
            final long size = section.extentPrefix(included, viewport, vertical, topology);
            if (!topology.isCurrent()
                    || size < included
                    || size > (long) included * Integer.MAX_VALUE) return -1;
            remaining -= included;
            total += size;
        }
        return remaining == 0 ? total : -1;
    }

    @Override
    public long getItemExtentGeneration() {
        return extentGeneration(null, false);
    }

    @Override
    public long getItemExtentGeneration(final ViewGroup viewport, final boolean vertical) {
        return extentGeneration(viewport, vertical);
    }

    private long extentGeneration(final ViewGroup viewport, final boolean vertical) {
        final Topology topology = mTopology;
        for (int index = 0; index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            if (section.refreshExtentGeneration(viewport, vertical, topology)) mExtentGeneration++;
            if (!topology.mCurrent) break;
        }
        return mExtentGeneration;
    }

    SectionPreparations.Input<?, ?> preparationInput(
            final int position, final int width, final int height) {
        return preparationInput(position, width, height, mTopology);
    }

    static final class Topology {
        private volatile boolean mCurrent = true;

        boolean isCurrent() {
            return mCurrent;
        }
    }

    private SectionPreparations.Input<?, ?> preparationInput(
            final int position, final int width, final int height, final Topology topology) {
        final Section section = findSection(position);
        if (section == null) return null;
        final int local = section.localPosition(position);
        final Adapter adapter = section.mAdapter;
        final SectionPreparations.Input<?, ?> input;
        if (adapter instanceof SectionAdapter) {
            input = ((SectionAdapter) adapter).preparationInput(local, width, height, topology);
        } else if (adapter instanceof ItemContentAdapter) {
            input =
                    SectionPreparations.Input.capture(
                            topology,
                            section,
                            (ItemContentAdapter<?, ?>) adapter,
                            local,
                            width,
                            height);
        } else {
            return null;
        }
        return topology.mCurrent ? input : null;
    }

    View bindPrepared(
            final int position,
            final View view,
            final ViewGroup parent,
            final SectionPreparations.Input<?, ?> input,
            final SectionPreparations.Result<?> result,
            final CancellationSignal cancellation) {
        final Section section = findSection(position);
        if (section == null) return null;
        final int local = section.localPosition(position);
        final Type type = section.typeAt(local);
        final View recycled = recycledFor(type, view, mBindings.get(view));
        if (cancellation.isCanceled() || !input.isCurrent()) return null;
        final View bound;
        if (section.mAdapter instanceof SectionAdapter) {
            bound =
                    ((SectionAdapter) section.mAdapter)
                            .bindPrepared(local, recycled, parent, input, result, cancellation);
        } else if (input.belongsTo(section, local)) {
            bound = result.bind(local, recycled, parent);
        } else {
            return null;
        }
        if (bound != null) mBindings.put(bound, type);
        return bound;
    }

    boolean supportsItemContentPreparation(final int position) {
        final Section section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsItemContentPreparation(local);
        }
        return section.mAdapter instanceof ItemContentAdapter;
    }

    boolean supportsStagedViewCreation(final int position) {
        final Section section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsStagedViewCreation(local);
        }
        return section.mAdapter instanceof TypedViewFactory;
    }

    boolean supportsStagedBind(final int position) {
        final Section section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsStagedBind(local);
        }
        return section.mAdapter instanceof StagedAdapter;
    }

    View createSectionView(final Context context, final ViewGroup parent, final int position) {
        final Topology topology = mTopology;
        final Section section = findSection(position);
        if (section == null || !topology.mCurrent) return null;
        final int local = section.localPosition(position);
        final int localType = section.mAdapter.getItemViewType(local);
        if (localType < 0 || !topology.mCurrent) return null;
        final Type type = section.mTypes[localType];
        final View created;
        if (section.mAdapter instanceof SectionAdapter) {
            created = ((SectionAdapter) section.mAdapter).createSectionView(context, parent, local);
        } else if (section.mAdapter instanceof TypedViewFactory) {
            created =
                    Objects.requireNonNull(
                            ((TypedViewFactory) section.mAdapter)
                                    .createView(context, parent, localType));
        } else {
            return null;
        }
        if (created != null && topology.mCurrent) {
            mBindings.put(created, type);
        }
        return created;
    }

    View bindSectionView(
            final int position,
            final View convert,
            final ViewGroup parent,
            final boolean hasPrepared,
            final Object prepared) {
        final Section section = sectionAt(position);
        final int local = section.localPosition(position);
        final Type type = section.typeAt(local);
        final Type previous = mBindings.get(convert);
        final View recycled = recycledFor(type, convert, previous);
        final Adapter adapter = section.mAdapter;
        final View bound;
        if (adapter instanceof SectionAdapter) {
            bound =
                    ((SectionAdapter) adapter)
                            .bindSectionView(local, recycled, parent, hasPrepared, prepared);
        } else if (adapter instanceof StagedAdapter) {
            final StagedAdapter staged = (StagedAdapter) adapter;
            final View target;
            final boolean createdFresh;
            if (recycled != null) {
                target = recycled;
                createdFresh = false;
            } else {
                final int localType = adapter.getItemViewType(local);
                target =
                        Objects.requireNonNull(
                                staged.createView(parent.getContext(), parent, localType));
                createdFresh = true;
            }
            try {
                if (hasPrepared) {
                    staged.bindView(local, target, parent, prepared);
                } else {
                    staged.bindView(local, target, parent);
                }
            } catch (final RuntimeException | Error failure) {
                if (createdFresh) {
                    SharedRowPool.release(target);
                }
                throw failure;
            }
            bound = target;
        } else {
            bound = Objects.requireNonNull(adapter.getView(local, recycled, parent));
        }
        mBindings.put(bound, type);
        return bound;
    }

    boolean supportsAsyncPreparation(final int position) {
        final Section section = findSection(position);
        if (section == null) return false;
        final int local = section.localPosition(position);
        if (section.mAdapter instanceof SectionAdapter) {
            return ((SectionAdapter) section.mAdapter).supportsAsyncPreparation(local);
        }
        if (section.mAdapter instanceof ItemContentAdapter) {
            return false;
        }
        return section.mAdapter instanceof StagedAdapter
                && ((StagedAdapter) section.mAdapter).supportsAsyncPreparation();
    }

    AsyncPreparation captureAsyncPreparation(final int position) {
        return captureAsyncPreparation(position, mTopology);
    }

    private AsyncPreparation captureAsyncPreparation(final int position, final Topology topology) {
        final Section section = findSection(position);
        if (section == null || !topology.mCurrent) return null;
        final int local = section.localPosition(position);
        final Adapter adapter = section.mAdapter;
        if (adapter instanceof SectionAdapter) {
            return ((SectionAdapter) adapter).captureAsyncPreparation(local, topology);
        }
        if (adapter instanceof ItemContentAdapter || !(adapter instanceof StagedAdapter)) {
            return null;
        }
        final StagedAdapter staged = (StagedAdapter) adapter;
        if (!staged.supportsAsyncPreparation() || !topology.mCurrent) {
            return null;
        }
        return new AsyncPreparation(topology, staged, local);
    }

    static final class AsyncPreparation {
        private final Topology mTopology;
        private final StagedAdapter mAdapter;
        private final int mLocalPosition;

        private AsyncPreparation(
                final Topology topology, final StagedAdapter adapter, final int localPosition) {
            mTopology = topology;
            mAdapter = adapter;
            mLocalPosition = localPosition;
        }

        boolean isCurrent() {
            return mTopology.isCurrent();
        }

        Object prepare() {
            return mAdapter.prepareItem(mLocalPosition);
        }
    }

    @Override
    public Object getItem(final int position) {
        final Section section = sectionAt(position);
        return section.mAdapter.getItem(section.localPosition(position));
    }

    @Override
    public long getItemId(final int position) {
        final Section section = sectionAt(position);
        final long childId = section.mAdapter.getItemId(section.localPosition(position));
        if (mStableIdMode != StableIdMode.ISOLATED) return childId;
        if ((int) childId != childId)
            throw new IllegalArgumentException("Isolated child IDs must fit in a signed int");
        return ((long) section.mKey << Integer.SIZE) | (childId & 0xffffffffL);
    }

    @Override
    public boolean hasStableIds() {
        return mStableIdMode != StableIdMode.NONE;
    }

    @Override
    public int positionForStableId(final long id) {
        if (mStableIdMode == StableIdMode.NONE) return LayoutManager.INVALID_POSITION;
        if (mStableIdMode == StableIdMode.ISOLATED) return isolatedPosition(id);
        return sharedPosition(id);
    }

    private int isolatedPosition(final long id) {
        final int key = (int) (id >>> Integer.SIZE);
        final Section section = mKeyedSections.get(key);
        if (section == null) return LayoutManager.INVALID_POSITION;
        return positionInSection(section, (int) id);
    }

    private int sharedPosition(final long id) {
        final int indexed = searchSections(id, true);
        if (indexed != LayoutManager.INVALID_POSITION) return indexed;
        return searchSections(id, false);
    }

    private int searchSections(final long id, final boolean indexed) {
        for (final Section section : mSections) {
            if ((section.mAdapter instanceof StableIdLookup) != indexed) continue;
            final int position = positionInSection(section, id);
            if (position != LayoutManager.INVALID_POSITION) return position;
        }
        return LayoutManager.INVALID_POSITION;
    }

    private int positionInSection(final Section section, final long childId) {
        final int visibleCount = section.liveVisibleCount();
        if (visibleCount <= 0) return LayoutManager.INVALID_POSITION;
        final Adapter adapter = section.mAdapter;
        final int local = AdapterViewManager.findStableId(adapter, childId, visibleCount);
        if (local == LayoutManager.INVALID_POSITION || local >= visibleCount) {
            return LayoutManager.INVALID_POSITION;
        }
        return checkedOffset(rowCountBefore(section) + local);
    }

    @Override
    public int getViewTypeCount() {
        return mUsedTypes.length;
    }

    @Override
    public int getItemViewType(final int position) {
        final Section section = sectionAt(position);
        final int local = section.localPosition(position);
        final int type = section.mAdapter.getItemViewType(local);
        return type < 0 ? type : section.mTypes[type].mIndex;
    }

    @Override
    public boolean areAllItemsEnabled() {
        for (final Section section : mSections) {
            final Adapter adapter = section.mAdapter;
            if (!(adapter instanceof ListAdapter)) continue;
            final ListAdapter listAdapter = (ListAdapter) adapter;
            if (section.mExpanded) {
                if (!listAdapter.areAllItemsEnabled()) return false;
            } else {
                final int visible = section.liveVisibleCount();
                if (visible > 0 && !listAdapter.isEnabled(0)) return false;
            }
        }
        return true;
    }

    @Override
    public boolean isEnabled(final int position) {
        final Section section = sectionAt(position);
        final Adapter adapter = section.mAdapter;
        if (!(adapter instanceof ListAdapter)) return true;
        return ((ListAdapter) adapter).isEnabled(section.localPosition(position));
    }

    @Override
    public View getView(final int position, final View view, final ViewGroup parent) {
        return getView(position, view, parent, null);
    }

    @Override
    public View getView(
            final int position, final View view, final ViewGroup parent, final Object payload) {
        final Section section = sectionAt(position);
        final int local = section.localPosition(position);
        final Type type = section.typeAt(local);
        final Type previous = mBindings.get(view);
        final View recycled = recycledFor(type, view, previous);
        final Adapter adapter = section.mAdapter;
        final View bound;
        if (payload != null
                && type != null
                && type == previous
                && adapter instanceof IncrementalAdapter) {
            bound = ((IncrementalAdapter) adapter).getView(local, recycled, parent, payload);
        } else {
            bound = adapter.getView(local, recycled, parent);
        }
        mBindings.put(bound, type);
        return bound;
    }

    void registerWarmedDonor(final View view, final int viewType) {
        if (view == null || viewType < 0 || viewType >= mUsedTypes.length) return;
        if (mViewTypeMode == ViewTypeMode.SHARED) {
            mBindings.put(view, new Type(viewType, null));
            for (int index = 0; index < mSections.size(); index++) {
                final Adapter child = mSections.get(index).mAdapter;
                if (child instanceof SectionAdapter
                        && ((SectionAdapter) child).mViewTypeMode == ViewTypeMode.SHARED) {
                    ((SectionAdapter) child).registerWarmedDonor(view, viewType);
                }
            }
            return;
        }
        for (int index = 0; index < mSections.size(); index++) {
            final Section section = mSections.get(index);
            for (int local = 0; local < section.mTypes.length; local++) {
                final Type ownerType = section.mTypes[local];
                if (ownerType.mIndex == viewType) {
                    mBindings.put(view, new Type(viewType, ownerType));
                    if (section.mAdapter instanceof SectionAdapter) {
                        ((SectionAdapter) section.mAdapter).registerWarmedDonor(view, local);
                    }
                    return;
                }
            }
        }
    }

    private View recycledFor(final Type type, final View view, final Type previous) {
        if (type == null || previous == null) return null;
        if (type == previous || previous.mWarmedTarget == type) return view;
        final boolean shared =
                mViewTypeMode == ViewTypeMode.SHARED && type.mIndex == previous.mIndex;
        return shared ? view : null;
    }

    private static final class Type {
        private final int mIndex;
        private final Type mWarmedTarget;

        private Type(final int index) {
            this(index, null);
        }

        private Type(final int index, final Type warmedTarget) {
            mIndex = index;
            mWarmedTarget = warmedTarget;
        }
    }

    private static final class Section extends ItemUpdateObserver {
        private final SectionAdapter mParent;
        private final Adapter mAdapter;
        private final Type[] mTypes;
        private final int mKey;
        private boolean mExpanded = true;
        private CollapseMode mCollapseMode = CollapseMode.HIDE_ALL;
        private int mPreviousCount;
        private long mStart;
        private int mExtentCount;
        private long mChildGeneration;
        private int mFixedExtent;

        private Section(
                final SectionAdapter parent,
                final Adapter adapter,
                final Type[] types,
                final int key) {
            mParent = parent;
            mAdapter = adapter;
            mTypes = types;
            mKey = key;
        }

        private int visibleCountFor(final int rawCount) {
            if (mExpanded || rawCount <= 0) return rawCount;
            return mCollapseMode == CollapseMode.KEEP_FIRST_ROW_HEADER ? 1 : 0;
        }

        private long visibleCountFor(final long rawCount) {
            if (mExpanded || rawCount <= 0L) return rawCount;
            return mCollapseMode == CollapseMode.KEEP_FIRST_ROW_HEADER ? 1L : 0L;
        }

        private int liveVisibleCount() {
            return visibleCountFor(mAdapter.getCount());
        }

        private long liveVisibleRowCount() {
            return visibleCountFor(rowCount(mAdapter));
        }

        private Type typeAt(final int local) {
            final int type = mAdapter.getItemViewType(local);
            return type < 0 ? null : mTypes[type];
        }

        private int fixedExtent(final ViewGroup viewport, final boolean vertical) {
            if (!(mAdapter instanceof FixedItemExtentProvider)) return 0;
            return ((FixedItemExtentProvider) mAdapter).getFixedItemExtent(viewport, vertical);
        }

        private int itemExtent(final int local, final ViewGroup viewport, final boolean vertical) {
            if (mAdapter instanceof ItemExtentProvider) {
                final int extent =
                        ((ItemExtentProvider) mAdapter).getItemExtent(local, viewport, vertical);
                if (extent > 0) return extent;
            }
            return fixedExtent(viewport, vertical);
        }

        private boolean refreshExtentGeneration(
                final ViewGroup viewport, final boolean vertical, final Topology topology) {
            final int count = liveVisibleCount();
            if (!topology.isCurrent()) return false;
            final long generation;
            if (mAdapter instanceof ItemExtentProvider) {
                final ItemExtentProvider child = (ItemExtentProvider) mAdapter;
                generation =
                        viewport == null
                                ? child.getItemExtentGeneration()
                                : child.getItemExtentGeneration(viewport, vertical);
            } else {
                generation = 0;
            }
            if (!topology.isCurrent()) return false;
            final int fixed =
                    viewport == null || count == 0 || mAdapter instanceof SectionAdapter
                            ? mFixedExtent
                            : fixedExtent(viewport, vertical);
            if (!topology.isCurrent()) return false;
            final boolean changed =
                    count != mExtentCount
                            || generation != mChildGeneration
                            || fixed != mFixedExtent;
            mExtentCount = count;
            mChildGeneration = generation;
            mFixedExtent = fixed;
            return changed;
        }

        private long extentPrefix(
                final int end,
                final ViewGroup viewport,
                final boolean vertical,
                final Topology topology) {
            if (mAdapter instanceof ItemExtentProvider) {
                final long prefix =
                        ((ItemExtentProvider) mAdapter)
                                .getItemExtentPrefix(end, viewport, vertical);
                if (!topology.isCurrent() || prefix >= 0) return prefix;
            }
            final int fixed = fixedExtent(viewport, vertical);
            return fixed > 0 ? (long) end * fixed : -1;
        }

        private int localPosition(final int position) {
            return (int) (position - mStart);
        }

        private long observedCount() {
            if (mAdapter instanceof SectionAdapter) return visibleCountFor(rowCount(mAdapter));
            return mPreviousCount;
        }

        private void reconcileCount() {
            final int current = liveVisibleCount();
            if (current == mPreviousCount) return;
            mPreviousCount = current;
            mParent.invalidateIndex();
        }

        private void observe() {
            reconcileCount();
            mAdapter.registerDataSetObserver(this);
        }

        @Override
        public void onChanged() {
            final int previous = mPreviousCount;
            reconcileCount();
            if (!mExpanded && previous == 0 && mPreviousCount == 0) {
                if (mParent.mNeedsFullRefresh && mParent.consumePendingRefresh()) {
                    mParent.notifyDataSetChanged();
                }
                return;
            }
            mParent.consumePendingRefresh();
            mParent.notifyDataSetChanged();
        }

        @Override
        public void onInvalidated() {
            onChanged();
        }

        @Override
        void onItemsUpdated(final AdapterUpdate update) {
            final int previous = mPreviousCount;
            reconcileCount();
            if ((update.changesStructure() || mParent.mNeedsFullRefresh)
                    && mParent.consumePendingRefresh()) {
                mParent.notifyDataSetChanged();
                return;
            }
            if (!mExpanded) {
                final int next = mPreviousCount;
                if (mCollapseMode == CollapseMode.HIDE_ALL || (previous == 0 && next == 0)) {
                    return;
                }
                final int offset = mParent.offsetOf(this);
                if (previous == 0 && next == 1) {
                    mParent.notifyItemRangeInserted(offset, 1);
                    return;
                }
                if (previous == 1 && next == 0) {
                    mParent.notifyItemRangeRemoved(offset, 1);
                    return;
                }
                if (!update.changesStructure()) {
                    if (update.changedStart() == 0 && update.changedEnd() > 0) {
                        mParent.notifyItemRangeChanged(offset, 1, update.payloadAt(0));
                    }
                    return;
                }
                if (update.mapPosition(0) != 0) {
                    mParent.dispatchUpdate(new HeaderReplacedUpdate(offset));
                } else if (update.payloadAt(0) != AdapterUpdate.UNCHANGED) {
                    mParent.notifyItemRangeChanged(offset, 1, update.payloadAt(0));
                }
                return;
            }
            final int offset = mParent.offsetOf(this);
            mParent.dispatchUpdate(new SectionUpdate(offset, previous, mPreviousCount, update));
        }
    }

    private static final class HeaderReplacedUpdate implements AdapterUpdate {
        private final int mOffset;

        private HeaderReplacedUpdate(final int offset) {
            mOffset = offset;
        }

        @Override
        public boolean changesStructure() {
            return true;
        }

        @Override
        public int mapPosition(final int previous) {
            return previous == mOffset ? LayoutManager.INVALID_POSITION : previous;
        }

        @Override
        public int changedStart() {
            return mOffset;
        }

        @Override
        public int changedEnd() {
            return mOffset + 1;
        }

        @Override
        public Object payloadAt(final int position) {
            return UNCHANGED;
        }
    }

    private static final class SectionUpdate implements AdapterUpdate {
        private final int mStart;
        private final int mPrevious;
        private final int mNext;
        private final AdapterUpdate mChild;

        private SectionUpdate(
                final int start, final int previous, final int next, final AdapterUpdate update) {
            mStart = start;
            mPrevious = previous;
            mNext = next;
            mChild = update;
        }

        @Override
        public boolean changesStructure() {
            return mChild.changesStructure();
        }

        @Override
        public int mapPosition(final int previous) {
            final int local = previous - mStart;
            if (local < 0) return previous;
            if (local >= mPrevious) return previous + (mNext - mPrevious);
            final int next = mChild.mapPosition(local);
            return next < 0 ? next : mStart + next;
        }

        @Override
        public int changedStart() {
            return mStart + Math.min(mNext, mChild.changedStart());
        }

        @Override
        public int changedEnd() {
            return mStart + Math.min(mNext, mChild.changedEnd());
        }

        @Override
        public int prependedCount() {
            return mStart == 0 ? mChild.prependedCount() : 0;
        }

        @Override
        public Object payloadAt(final int position) {
            final int local = position - mStart;
            if (local < 0 || local >= mNext) return UNCHANGED;
            return mChild.payloadAt(local);
        }
    }
}
