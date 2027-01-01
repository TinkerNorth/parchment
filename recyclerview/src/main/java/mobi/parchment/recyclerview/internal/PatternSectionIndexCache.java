// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.recyclerview.internal;

import androidx.annotation.RestrictTo;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import mobi.parchment.engine.PatternViewportEngine;

/**
 * Caches measured {@link PatternViewportEngine} snapshots, {@link ConcatAdapter} section
 * assignments, per-group grid-unit metadata, and re-entrant retry scheduling.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class PatternSectionIndexCache {
    private static final int SECTION_READ_ATTEMPTS = 2;
    private static final int[] EMPTY_INTS = new int[0];

    /** Cancellation signal polled across re-entrant adapter and section lookup callbacks. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface CancellationCheck {
        /**
         * Returns whether the active section read has been invalidated by a re-entrant mutation.
         *
         * @return {@code true} if cancelled
         */
        boolean isCancelled();
    }

    /**
     * Bridge resolving per-child section policies into pure-JVM {@link
     * PatternViewportEngine.SectionSpec} entries and optional decoration handles.
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface SectionCompiler {
        /**
         * Returns whether a section-layout lookup is currently installed.
         *
         * @return {@code true} when sectioned mode is active
         */
        boolean hasLookup();

        /**
         * Reads item counts and section policies for {@code children} while respecting {@code
         * cancellation}, then compiles them into pure-JVM specs and group-unit tables.
         *
         * @param children ordered immediate child adapters
         * @param counts output array receiving each child's item count
         * @param starts output prefix-sum array of length {@code children.size() + 1}
         * @param expectedCount expected combined item count
         * @param cancellation cancellation check polled before each lookup callback
         * @return compiled section plan, or {@code null} when cancelled or mismatched
         */
        CompiledSections readAndCompile(
                List<? extends RecyclerView.Adapter<?>> children,
                int[] counts,
                int[] starts,
                int expectedCount,
                CancellationCheck cancellation);
    }

    /** Callback scheduling deferred retry passes and querying live adapter identity. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface RetryHost {
        /**
         * Returns the host's current live adapter, which may change re-entrantly during a section
         * lookup callback.
         *
         * @return current live adapter, or {@code null}
         */
        RecyclerView.Adapter<?> currentAdapter();

        /**
         * Schedules {@code retry} to run on the next animation frame.
         *
         * @param retry retry runnable
         */
        void scheduleRetry(Runnable retry);

        /**
         * Cancels any queued {@code retry} runnable.
         *
         * @param retry retry runnable
         */
        void cancelRetry(Runnable retry);

        /** Requests a layout pass on the owning layout manager. */
        void requestRetryLayout();
    }

    /** Immutable result of compiling per-section layout rules. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class CompiledSections {
        private final PatternViewportEngine.SectionSpec[] mSpecs;
        private final PatternGroupUnits[][] mSectionBodyUnits;
        private final Object mDecorationHandle;

        /**
         * Creates a compiled sections bundle.
         *
         * @param specs pure-JVM section specs matching section counts
         * @param sectionBodyUnits per-section body group-unit arrays (may contain {@code null} for
         *     fallback template)
         * @param decorationHandle opaque decoration index handle when any section has a decoration,
         *     or {@code null}
         */
        public CompiledSections(
                final PatternViewportEngine.SectionSpec[] specs,
                final PatternGroupUnits[][] sectionBodyUnits,
                final Object decorationHandle) {
            mSpecs = specs;
            mSectionBodyUnits = sectionBodyUnits;
            mDecorationHandle = decorationHandle;
        }

        PatternViewportEngine.SectionSpec[] specs() {
            return mSpecs;
        }

        PatternGroupUnits[][] bodyUnits() {
            return mSectionBodyUnits;
        }

        /**
         * Returns the opaque decoration index handle, or {@code null} when no section paints
         * decorations.
         *
         * @return decoration handle, or {@code null}
         */
        public Object decorationHandle() {
            return mDecorationHandle;
        }
    }

    /** Immutable snapshot combining a measured {@link PatternViewportEngine} and its metadata. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class Snapshot implements PatternPrefetchPlanner.GroupUnitsProvider {
        private final PatternViewportEngine mEngine;
        private final SectionSnapshot mSections;
        private final int[] mRunFirstGroups;
        private final PatternGroupUnits[][] mRunUnits;
        private final Object mDecorationHandle;

        Snapshot(
                final PatternViewportEngine engine,
                final SectionSnapshot sections,
                final int[] runFirstGroups,
                final PatternGroupUnits[][] runUnits,
                final Object decorationHandle) {
            mEngine = engine;
            mSections = sections;
            mRunFirstGroups = runFirstGroups;
            mRunUnits = runUnits;
            mDecorationHandle = decorationHandle;
        }

        /**
         * Returns the pure-JVM {@link PatternViewportEngine} backing this snapshot.
         *
         * @return viewport engine
         */
        public PatternViewportEngine engine() {
            return mEngine;
        }

        /**
         * Returns whether this snapshot has section decorations requiring canvas painting.
         *
         * @return {@code true} if decorated
         */
        public boolean hasDecorations() {
            return mDecorationHandle != null;
        }

        /**
         * Returns the opaque decoration index handle, or {@code null}.
         *
         * @return decoration handle, or {@code null}
         */
        public Object decorationHandle() {
            return mDecorationHandle;
        }

        SectionSnapshot sections() {
            return mSections;
        }

        @Override
        public PatternGroupUnits unitsForGroup(final int group) {
            final int run = atOrBefore(mRunFirstGroups, group);
            final PatternGroupUnits[] defs = mRunUnits[run];
            return defs[(group - mRunFirstGroups[run]) % defs.length];
        }
    }

    private final boolean mVertical;
    private final int mSpacing;
    private final float mRatio;
    private final PatternViewportEngine.Template mTemplate;
    private final PatternGroupUnits[] mTemplateUnits;
    private final SectionCompiler mCompiler;
    private final RetryHost mRetryHost;
    private final Watch mSectionWatch = new Watch();
    private final RetryRunnable mRetryRunnable = new RetryRunnable(this);

    private int[] mChapterStarts = EMPTY_INTS;
    private long mLayoutVersion = -1L;
    private long mRequestedVersion;
    private int mBreadth = -1;
    private SectionRead mSectionRead;
    private Snapshot mRequestedSnapshot;
    private Snapshot mLayoutSnapshot;

    private int mAnchorSection;
    private long mAnchorId = RecyclerView.NO_ID;
    private int mAnchorLocal;
    private boolean mRecoverSectionAnchor;

    /**
     * Creates a pattern/section index cache backed by {@link PatternViewportEngine}.
     *
     * @param vertical {@code true} for vertical scrolling
     * @param spacing inter-tile spacing in pixels
     * @param ratio scroll-axis aspect ratio multiplier
     * @param template fallback repeating template
     * @param templateUnits fallback template group-unit metadata
     * @param compiler section-layout compiler bridge
     * @param retryHost retry scheduler callbacks
     */
    public PatternSectionIndexCache(
            final boolean vertical,
            final int spacing,
            final float ratio,
            final PatternViewportEngine.Template template,
            final PatternGroupUnits[] templateUnits,
            final SectionCompiler compiler,
            final RetryHost retryHost) {
        mVertical = vertical;
        mSpacing = spacing;
        mRatio = ratio;
        mTemplate = template;
        mTemplateUnits = templateUnits;
        mCompiler = compiler;
        mRetryHost = retryHost;
    }

    /**
     * Validates and replaces chapter restart positions via {@link
     * PatternViewportEngine#copyChapterStarts(int...)}.
     *
     * @param starts strictly increasing nonnegative chapter starts
     * @return {@code true} if active layout geometry changed and requires relayout
     */
    public boolean setChapterStarts(final int... starts) {
        final int[] snapshot = PatternViewportEngine.copyChapterStarts(starts);
        if (Arrays.equals(mChapterStarts, snapshot)) return false;
        mChapterStarts = snapshot;
        if (!hasLookup()) {
            invalidate();
            return true;
        }
        return false;
    }

    /**
     * Updates observation and invalidates cached snapshots after the section lookup changes.
     *
     * @param hasLookup {@code true} when a lookup is now installed, {@code false} when cleared
     */
    public void onLookupChanged(final boolean hasLookup) {
        if (!hasLookup) mSectionWatch.observe(null);
        invalidate();
    }

    /**
     * Returns whether a section-layout lookup is currently installed.
     *
     * @return {@code true} when sectioned mode is active
     */
    public boolean hasLookup() {
        return mCompiler.hasLookup();
    }

    /** Marks the requested index version dirty and cancels any in-flight section read. */
    public void invalidate() {
        if (mSectionRead != null) mSectionRead.mCancelled = true;
        mRequestedVersion++;
        mRequestedSnapshot = null;
    }

    /**
     * Bumps the requested version without discarding cached snapshots (used for logical direction
     * changes).
     */
    public void bumpRequestedVersion() {
        mRequestedVersion++;
    }

    /**
     * Returns whether the last committed layout matches the latest requested configuration version.
     *
     * @return {@code true} when committed and up to date
     */
    public boolean isCommittedVersionCurrent() {
        return mLayoutVersion == mRequestedVersion;
    }

    /**
     * Returns the latest committed layout version token.
     *
     * @return committed version token
     */
    public long layoutVersion() {
        return mLayoutVersion;
    }

    /**
     * Returns the last committed snapshot, or {@code null} when empty or unmeasured.
     *
     * @return committed snapshot, or {@code null}
     */
    public Snapshot layoutSnapshot() {
        return mLayoutSnapshot;
    }

    /**
     * Returns whether section anchor recovery is pending on the next layout pass.
     *
     * @return {@code true} if recovery is pending
     */
    public boolean isRecoveringSectionAnchor() {
        return mRecoverSectionAnchor;
    }

    /**
     * Sets whether section anchor recovery should run on the next layout pass.
     *
     * @param recover {@code true} to enable recovery
     */
    public void setRecoverSectionAnchor(final boolean recover) {
        mRecoverSectionAnchor = recover;
    }

    /** Clears all cached snapshots after an empty layout pass. */
    public void clearForEmpty() {
        mLayoutSnapshot = null;
        mRequestedSnapshot = null;
        mRecoverSectionAnchor = false;
    }

    /** Stops section observation and cancels any queued retry callback on detach. */
    public void onDetachedFromWindow() {
        mRetryHost.cancelRetry(mRetryRunnable);
        mSectionWatch.observe(null);
    }

    /** Resets section observation when the host adapter changes. */
    public void onAdapterReplaced() {
        mSectionWatch.observe(null);
        if (hasLookup()) {
            invalidate();
            mRecoverSectionAnchor = true;
        }
    }

    /**
     * Handles item-removal section-anchor invalidation when an entire anchored section was removed.
     *
     * @param anchor current anchor position before removal adjustment
     * @param position first removed index
     * @param count removed count
     */
    public void onItemsRemoved(final int anchor, final int position, final int count) {
        final SectionSnapshot sections =
                mLayoutSnapshot != null ? mLayoutSnapshot.sections() : null;
        if (sections != null
                && position <= anchor - mAnchorLocal
                && (long) position + count
                        >= (long) anchor - mAnchorLocal + sections.count(mAnchorSection)) {
            mRecoverSectionAnchor = true;
        }
    }

    /**
     * Records the current section-local anchor identity after layout or scroll.
     *
     * @param anchor first adapter position of the current anchor group
     */
    public void rememberSectionAnchor(final int anchor) {
        final SectionSnapshot sections =
                mLayoutSnapshot != null ? mLayoutSnapshot.sections() : null;
        if (sections == null) return;
        mAnchorSection = sections.sectionAt(anchor);
        mAnchorLocal = anchor - sections.start(mAnchorSection);
        final RecyclerView.Adapter<?> child = sections.child(mAnchorSection);
        mAnchorId =
                child != null && child.hasStableIds()
                        ? child.getItemId(mAnchorLocal)
                        : RecyclerView.NO_ID;
    }

    /**
     * Returns whether section data may have mutated since the last observed snapshot.
     *
     * @param attached whether the layout manager is attached to a window
     * @param host attached RecyclerView, or {@code null}
     * @param adapter active adapter, or {@code null}
     * @return {@code true} when section data is pending
     */
    public boolean isSectionDataPending(
            final boolean attached,
            final RecyclerView host,
            final RecyclerView.Adapter<?> adapter) {
        if (attached) return !mSectionWatch.observes(adapter);
        return host == null || host.hasPendingAdapterUpdates();
    }

    /**
     * Resolves a snapshot suitable for pre-layout queries (accessibility, initial prefetch) without
     * committing it as {@link #layoutSnapshot()}.
     *
     * @param count item count
     * @param attached whether layout manager is attached
     * @param host host RecyclerView, or {@code null}
     * @param adapter active adapter, or {@code null}
     * @param allowUnfinishedReturn {@code true} to return a temporary fallback snapshot when a
     *     section read cannot complete, {@code false} to return {@code null} in that case
     * @return resolved snapshot, or {@code null}
     */
    public Snapshot resolveRequested(
            final int count,
            final boolean attached,
            final RecyclerView host,
            final RecyclerView.Adapter<?> adapter,
            final boolean allowUnfinishedReturn) {
        final int breadth = Math.max(0, mBreadth);
        final Snapshot resolved = requestedSnapshot(count, breadth, attached, host, adapter);
        if (!allowUnfinishedReturn && resolved != mRequestedSnapshot) {
            return null;
        }
        return resolved;
    }

    /**
     * Resolves an accessibility snapshot matching {@code count}, preferring the committed layout
     * snapshot when item counts match.
     *
     * @param count state item count
     * @param attached whether attached
     * @param host host RecyclerView, or {@code null}
     * @param adapter active adapter, or {@code null}
     * @return snapshot for {@code count}
     */
    public Snapshot accessibilitySnapshot(
            final int count,
            final boolean attached,
            final RecyclerView host,
            final RecyclerView.Adapter<?> adapter) {
        if (mLayoutSnapshot != null && mLayoutSnapshot.engine().itemCount() == count) {
            return mLayoutSnapshot;
        }
        return requestedSnapshot(count, Math.max(0, mBreadth), attached, host, adapter);
    }

    /**
     * Measures and commits the layout snapshot for {@code count} items at cross-axis {@code
     * breadth}, recovering section-local anchor position if needed.
     *
     * @param count positive item count
     * @param breadth nonnegative cross-axis breadth in pixels
     * @param attached whether attached
     * @param host host RecyclerView, or {@code null}
     * @param adapter active adapter, or {@code null}
     * @param currentAnchor current anchor position
     * @return possibly recovered anchor position
     */
    public int measureAndCommit(
            final int count,
            final int breadth,
            final boolean attached,
            final RecyclerView host,
            final RecyclerView.Adapter<?> adapter,
            final int currentAnchor) {
        final Snapshot snapshot = requestedSnapshot(count, breadth, attached, host, adapter);
        final SectionSnapshot sections = snapshot.sections();
        final long version = mRequestedSnapshot == snapshot ? mRequestedVersion : -1L;
        int resolvedAnchor = currentAnchor;
        final SectionSnapshot previousSections =
                mLayoutSnapshot != null ? mLayoutSnapshot.sections() : null;
        if (mRecoverSectionAnchor && previousSections != null && sections != null) {
            resolvedAnchor =
                    sections.restore(
                            previousSections.child(mAnchorSection),
                            mAnchorLocal,
                            mAnchorId,
                            currentAnchor);
        }
        mRecoverSectionAnchor = false;
        if (mLayoutSnapshot == snapshot && mBreadth == breadth) {
            if (version >= 0L) mLayoutVersion = version;
            return resolvedAnchor;
        }
        mBreadth = breadth;
        mLayoutVersion = version;
        mLayoutSnapshot = snapshot;
        return resolvedAnchor;
    }

    /** Schedules a retry layout pass when section reads were cancelled mid-layout. */
    public void scheduleRetryLayout() {
        mRetryHost.cancelRetry(mRetryRunnable);
        mRetryHost.scheduleRetry(mRetryRunnable);
    }

    /**
     * Locates stable {@code id} in {@code adapter}, checking {@code candidate} first in O(1).
     *
     * @param adapter adapter with stable IDs
     * @param count adapter item count
     * @param candidate expected position hint
     * @param id target stable ID
     * @return matching adapter position, or {@link RecyclerView#NO_POSITION}
     */
    public static int findItemId(
            final RecyclerView.Adapter<?> adapter,
            final int count,
            final int candidate,
            final long id) {
        if (candidate >= 0 && candidate < count && adapter.getItemId(candidate) == id) {
            return candidate;
        }
        for (int i = 0; i < count; i++) {
            if (adapter.getItemId(i) == id) return i;
        }
        return RecyclerView.NO_POSITION;
    }

    private Snapshot requestedSnapshot(
            final int count,
            final int breadth,
            final boolean attached,
            final RecyclerView host,
            final RecyclerView.Adapter<?> adapter) {
        if (mSectionRead != null) {
            return buildChapterSnapshot(count, breadth);
        }
        if (hasLookup() && adapter != null && isSectionDataPending(attached, host, adapter)) {
            invalidate();
            if (attached) mSectionWatch.observe(adapter);
        }
        if (mLayoutVersion == mRequestedVersion
                && mLayoutSnapshot != null
                && mLayoutSnapshot.engine().itemCount() == count
                && mLayoutSnapshot.engine().breadthPx() == breadth) {
            mRequestedSnapshot = mLayoutSnapshot;
        } else if (mRequestedSnapshot == null
                || mRequestedSnapshot.engine().itemCount() != count
                || mRequestedSnapshot.engine().breadthPx() != breadth) {
            final SectionSnapshot sectionSnapshot = hasLookup() ? readSections(count) : null;
            final Snapshot built;
            if (sectionSnapshot == null) {
                built = buildChapterSnapshot(count, breadth);
                if (hasLookup()) {
                    // An unfinished section read supplies geometry for this call only.
                    return built;
                }
            } else {
                built = buildSectionSnapshot(sectionSnapshot, breadth);
            }
            mRequestedSnapshot = built;
        }
        return mRequestedSnapshot;
    }

    private Snapshot buildChapterSnapshot(final int count, final int breadth) {
        final PatternViewportEngine engine =
                PatternViewportEngine.forChapters(
                        mTemplate, mChapterStarts, count, breadth, mSpacing, mRatio);
        if (count == 0) {
            return new Snapshot(
                    engine, null, new int[] {0}, new PatternGroupUnits[][] {mTemplateUnits}, null);
        }
        final int activeStarts = countActiveChapterStarts(mChapterStarts, count);
        final int[] runFirstGroups = new int[activeStarts + 1];
        final PatternGroupUnits[][] runUnits = new PatternGroupUnits[activeStarts + 1][];
        runFirstGroups[0] = 0;
        runUnits[0] = mTemplateUnits;
        for (int i = 0; i < activeStarts; i++) {
            runFirstGroups[i + 1] = engine.groupForPosition(mChapterStarts[i]);
            runUnits[i + 1] = mTemplateUnits;
        }
        return new Snapshot(engine, null, runFirstGroups, runUnits, null);
    }

    private Snapshot buildSectionSnapshot(final SectionSnapshot sections, final int breadth) {
        final CompiledSections compiled = sections.mCompiled;
        final PatternViewportEngine engine =
                PatternViewportEngine.forSections(
                        mTemplate, sections.mCounts, compiled.specs(), breadth, mSpacing, mRatio);
        final int[] counts = sections.mCounts;
        final PatternViewportEngine.SectionSpec[] specs = compiled.specs();
        final PatternGroupUnits[][] bodyUnits = compiled.bodyUnits();
        int runCount = 0;
        for (int i = 0; i < counts.length; i++) {
            final int count = counts[i];
            if (count == 0) continue;
            final PatternViewportEngine.SectionSpec spec = specs[i];
            final boolean hasHeader = spec != null && spec.headerExtentPx() > 0;
            final boolean hasFooter =
                    spec != null && spec.footerExtentPx() > 0 && count > (hasHeader ? 1 : 0);
            final int body = count - (hasHeader ? 1 : 0) - (hasFooter ? 1 : 0);
            if (hasHeader) runCount++;
            if (body > 0) runCount++;
            if (hasFooter) runCount++;
        }
        if (runCount == 0) {
            return new Snapshot(
                    engine,
                    sections,
                    new int[] {0},
                    new PatternGroupUnits[][] {mTemplateUnits},
                    compiled.decorationHandle());
        }
        final int[] runFirstGroups = new int[runCount];
        final PatternGroupUnits[][] runUnits = new PatternGroupUnits[runCount][];
        final PatternGroupUnits[] bandUnits =
                new PatternGroupUnits[] {
                    PatternGroupUnits.fullBand(mVertical, engine.breadthUnits())
                };
        int run = 0;
        int cursor = 0;
        for (int i = 0; i < counts.length; i++) {
            final int count = counts[i];
            if (count == 0) continue;
            final PatternViewportEngine.SectionSpec spec = specs[i];
            final boolean hasHeader = spec != null && spec.headerExtentPx() > 0;
            final boolean hasFooter =
                    spec != null && spec.footerExtentPx() > 0 && count > (hasHeader ? 1 : 0);
            final int body = count - (hasHeader ? 1 : 0) - (hasFooter ? 1 : 0);
            if (hasHeader) {
                runFirstGroups[run] = engine.groupForPosition(cursor);
                runUnits[run] = bandUnits;
                run++;
                cursor++;
            }
            if (body > 0) {
                runFirstGroups[run] = engine.groupForPosition(cursor);
                final PatternGroupUnits[] custom = bodyUnits[i];
                runUnits[run] = custom != null ? custom : mTemplateUnits;
                run++;
                cursor += body;
            }
            if (hasFooter) {
                runFirstGroups[run] = engine.groupForPosition(cursor);
                runUnits[run] = bandUnits;
                run++;
                cursor++;
            }
        }
        return new Snapshot(
                engine, sections, runFirstGroups, runUnits, compiled.decorationHandle());
    }

    private SectionSnapshot readSections(final int count) {
        mSectionRead = new SectionRead();
        try {
            for (int attempt = 0; attempt < SECTION_READ_ATTEMPTS; attempt++) {
                final SectionSnapshot sections =
                        mSectionRead.read(mRetryHost.currentAdapter(), mCompiler, count);
                if (!mSectionRead.mCancelled) return sections;
            }
            scheduleRetryLayout();
            return null;
        } finally {
            mSectionRead = null;
        }
    }

    private static int countActiveChapterStarts(final int[] starts, final int itemCount) {
        if (starts.length == 0 || itemCount == 0) return 0;
        final int match = Arrays.binarySearch(starts, itemCount);
        return match >= 0 ? match : -match - 1;
    }

    private static int atOrBefore(final int[] starts, final int value) {
        final int index = Arrays.binarySearch(starts, value);
        return index >= 0 ? index : -index - 2;
    }

    private static final class RetryRunnable implements Runnable {
        private final PatternSectionIndexCache mCache;

        RetryRunnable(final PatternSectionIndexCache cache) {
            mCache = cache;
        }

        @Override
        public void run() {
            if (!mCache.isCommittedVersionCurrent()) {
                mCache.mRetryHost.requestRetryLayout();
            }
        }
    }

    private static final class SectionSnapshot {
        // A retained layout snapshot can outlive its RecyclerView and all of its sections.
        final List<WeakReference<RecyclerView.Adapter<?>>> mChildren;
        final int[] mStarts;
        final int[] mCounts;
        final CompiledSections mCompiled;

        SectionSnapshot(
                final List<? extends RecyclerView.Adapter<?>> children,
                final int[] starts,
                final int[] counts,
                final CompiledSections compiled) {
            mChildren = new ArrayList<>(children.size());
            for (int i = 0; i < children.size(); i++) {
                mChildren.add(new WeakReference<>(children.get(i)));
            }
            mStarts = starts;
            mCounts = counts;
            mCompiled = compiled;
        }

        int sectionAt(final int position) {
            int low = 0;
            int high = mChildren.size();
            while (low < high) {
                final int middle = (low + high) >>> 1;
                if (mStarts[middle + 1] <= position) low = middle + 1;
                else high = middle;
            }
            return low;
        }

        RecyclerView.Adapter<?> child(final int section) {
            return mChildren.get(section).get();
        }

        int start(final int section) {
            return mStarts[section];
        }

        int count(final int section) {
            return mStarts[section + 1] - mStarts[section];
        }

        int restore(
                final RecyclerView.Adapter<?> child,
                final int local,
                final long id,
                final int mapped) {
            if (child == null) return mapped;
            int section = 0;
            while (section < mChildren.size() && child(section) != child) section++;
            if (section == mChildren.size() || count(section) == 0) return mapped;
            final int sectionCount = count(section);
            if (id != RecyclerView.NO_ID) {
                final int found = findItemId(child, sectionCount, local, id);
                return found == RecyclerView.NO_POSITION ? mapped : start(section) + found;
            }
            return start(section) + Math.min(local, sectionCount - 1);
        }
    }

    private static final class SectionRead implements CancellationCheck {
        boolean mCancelled;

        @Override
        public boolean isCancelled() {
            return mCancelled;
        }

        SectionSnapshot read(
                final RecyclerView.Adapter<?> adapter,
                final SectionCompiler compiler,
                final int count) {
            mCancelled = false;
            if (adapter == null || !compiler.hasLookup()) return null;
            if (adapter.getItemCount() != count || mCancelled) return null;
            final List<? extends RecyclerView.Adapter<?>> children =
                    adapter instanceof ConcatAdapter
                            ? ((ConcatAdapter) adapter).getAdapters()
                            : Collections.<RecyclerView.Adapter<?>>singletonList(adapter);
            final int[] counts = new int[children.size()];
            final int[] starts = new int[counts.length + 1];
            final CompiledSections compiled =
                    compiler.readAndCompile(children, counts, starts, count, this);
            if (compiled == null || mCancelled) return null;
            return new SectionSnapshot(children, starts, counts, compiled);
        }
    }

    private static final class Watch extends RecyclerView.AdapterDataObserver {
        private RecyclerView.Adapter<?> mAdapter;

        boolean observes(final RecyclerView.Adapter<?> adapter) {
            return adapter != null && adapter == mAdapter;
        }

        void observe(final RecyclerView.Adapter<?> adapter) {
            if (mAdapter == adapter) return;
            if (mAdapter != null) mAdapter.unregisterAdapterDataObserver(this);
            mAdapter = adapter;
            if (adapter != null) adapter.registerAdapterDataObserver(this);
        }

        @Override
        public void onChanged() {
            observe(null);
        }

        @Override
        public void onItemRangeInserted(final int start, final int count) {
            observe(null);
        }

        @Override
        public void onItemRangeRemoved(final int start, final int count) {
            observe(null);
        }

        @Override
        public void onItemRangeMoved(final int from, final int to, final int count) {
            observe(null);
        }
    }
}
