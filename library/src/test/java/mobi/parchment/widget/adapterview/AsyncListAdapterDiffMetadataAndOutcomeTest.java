// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.idleMain;
import static mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.row;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import mobi.parchment.widget.adapterview.AsyncListAdapter.SubmitOutcome;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.ManualExecutor;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.RecordingUpdateObserver;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.Row;
import mobi.parchment.widget.adapterview.LibraryInteractionTestSupport.TestAsyncAdapter;
import mobi.parchment.widget.adapterview.SectionAdapter.CollapseMode;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36, qualifiers = "mdpi")
public final class AsyncListAdapterDiffMetadataAndOutcomeTest {

    @Test
    public void asyncListAdapterComputesExactDifferenceMetadataForPrependMidInsertAppendAndPatch() {
        final ManualExecutor worker = new ManualExecutor();
        final TestAsyncAdapter adapter = new TestAsyncAdapter(worker);
        final RecordingUpdateObserver observer = new RecordingUpdateObserver();
        adapter.registerDataSetObserver(observer);

        // Initial load: [] -> [10, 11, 12]
        adapter.submitList(Arrays.asList(row(10, "a"), row(11, "b"), row(12, "c")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isEqualTo(3);
        assertThat(observer.mLastUpdate.changedStart()).isZero();
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(3);

        // Pure top prepend: [10, 11, 12] -> [8, 9, 10, 11, 12]
        adapter.submitList(
                Arrays.asList(row(8, "x"), row(9, "y"), row(10, "a"), row(11, "b"), row(12, "c")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isEqualTo(2);
        assertThat(observer.mLastUpdate.changedStart()).isZero();
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(5);

        // Bottom append: [8, 9, 10, 11, 12] -> [8, 9, 10, 11, 12, 13, 14]
        adapter.submitList(
                Arrays.asList(
                        row(8, "x"),
                        row(9, "y"),
                        row(10, "a"),
                        row(11, "b"),
                        row(12, "c"),
                        row(13, "d"),
                        row(14, "e")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();
        assertThat(observer.mLastUpdate.changedStart()).isEqualTo(5);
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(7);

        // Mid insert at index 2: [8, 9, 99, 10, 11, 12, 13, 14]
        adapter.submitList(
                Arrays.asList(
                        row(8, "x"),
                        row(9, "y"),
                        row(99, "mid"),
                        row(10, "a"),
                        row(11, "b"),
                        row(12, "c"),
                        row(13, "d"),
                        row(14, "e")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();
        assertThat(observer.mLastUpdate.changedStart()).isEqualTo(2);
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(8);

        // Single content-only patch at index 3
        adapter.submitList(
                Arrays.asList(
                        row(8, "x"),
                        row(9, "y"),
                        row(99, "mid"),
                        row(10, "a-edited"),
                        row(11, "b"),
                        row(12, "c"),
                        row(13, "d"),
                        row(14, "e")));
        worker.runNext();
        idleMain();
        assertThat(observer.mLastUpdate.changesStructure()).isFalse();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();
        assertThat(observer.mLastUpdate.changedStart()).isEqualTo(3);
        assertThat(observer.mLastUpdate.changedEnd()).isEqualTo(4);
        assertThat(observer.mLastUpdate.payloadAt(3)).isEqualTo("a->a-edited");
    }

    @Test
    public void asyncListAdapterListenerAlwaysResolvesOnEmptyIdenticalSupersedeRevertAndReject() {
        final ManualExecutor worker = new ManualExecutor();
        final TestAsyncAdapter adapter = new TestAsyncAdapter(worker);
        final List<SubmitOutcome> outcomes = new ArrayList<>();

        // 1. Immediate empty-to-empty no-op and null list commit immediately without worker task.
        adapter.submitList(Collections.emptyList(), outcomes::add);
        adapter.submitList(null, outcomes::add);
        assertThat(outcomes).containsExactly(SubmitOutcome.COMMITTED, SubmitOutcome.COMMITTED);
        assertThat(worker.mQueue).isEmpty();

        // 2. Normal commit followed by identical-content commit (empty diff).
        outcomes.clear();
        final List<Row> base = Arrays.asList(row(1, "one"), row(2, "two"));
        adapter.submitList(base, outcomes::add);
        worker.runNext();
        idleMain();
        assertThat(outcomes).containsExactly(SubmitOutcome.COMMITTED);

        adapter.submitList(Arrays.asList(row(1, "one"), row(2, "two")), outcomes::add);
        worker.runNext();
        idleMain();
        assertThat(outcomes).containsExactly(SubmitOutcome.COMMITTED, SubmitOutcome.COMMITTED);

        // 3. Raw submitList reverting to currently published list still supersedes in-flight
        // listener!
        final List<SubmitOutcome> supersededOutcomes = new ArrayList<>();
        adapter.submitList(Arrays.asList(row(3, "three")), supersededOutcomes::add);
        adapter.submitList(Arrays.asList(row(1, "one"), row(2, "two")));
        assertThat(supersededOutcomes).containsExactly(SubmitOutcome.SUPERSEDED);
        worker.runAll();
        idleMain();
        assertThat(adapter.getCount()).isEqualTo(2);
        assertThat(adapter.getItem(0).mId).isEqualTo(1L);

        // 4. Duplicate stable IDs notify REJECTED before throwing IllegalArgumentException on main.
        final List<SubmitOutcome> dupOutcomes = new ArrayList<>();
        adapter.submitList(Arrays.asList(row(5, "first"), row(5, "dup")), dupOutcomes::add);
        worker.runNext();
        assertThatThrownBy(LibraryInteractionTestSupport::idleMain)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5");
        assertThat(dupOutcomes).containsExactly(SubmitOutcome.REJECTED);
        assertThat(adapter.getCount()).isEqualTo(2);

        // 5. Worker RejectedExecutionException notifies REJECTED and rolls back cleanly.
        final List<SubmitOutcome> rejectedOutcomes = new ArrayList<>();
        worker.mReject = true;
        assertThatThrownBy(() ->
                        adapter.submitList(Arrays.asList(row(9, "fail")), rejectedOutcomes::add))
                .isInstanceOf(RejectedExecutionException.class);
        assertThat(rejectedOutcomes).containsExactly(SubmitOutcome.REJECTED);
        worker.mReject = false;

        // Adapter remains usable after rejection.
        final List<SubmitOutcome> recovery = new ArrayList<>();
        adapter.submitList(Arrays.asList(row(9, "ok")), recovery::add);
        worker.runNext();
        idleMain();
        assertThat(recovery).containsExactly(SubmitOutcome.COMMITTED);
        assertThat(adapter.getItem(0).mId).isEqualTo(9L);
    }

    @Test
    public void
            sectionAdapterPreservesSectionZeroPrependAndCollapsedHeaderPayloadOnStructuralDiff() {
        final ManualExecutor worker = new ManualExecutor();
        final TestAsyncAdapter sec0 = new TestAsyncAdapter(worker);
        final TestAsyncAdapter sec1 = new TestAsyncAdapter(worker);
        sec0.submitList(Arrays.asList(row(1, "h0"), row(2, "b0")));
        sec1.submitList(Arrays.asList(row(10, "h1"), row(11, "b1")));
        worker.runAll();
        idleMain();

        final SectionAdapter sections =
                new SectionAdapter(
                        8,
                        SectionAdapter.StableIdMode.ISOLATED,
                        SectionAdapter.ViewTypeMode.ISOLATED);
        sections.insertSection(0, sec0, 1);
        sections.insertSection(1, sec1, 2);
        final RecordingUpdateObserver observer = new RecordingUpdateObserver();
        sections.registerDataSetObserver(observer);

        // Section 0 pure prepend propagates prependedCount == 2!
        sec0.submitList(Arrays.asList(row(100, "p0"), row(101, "p1"), row(1, "h0"), row(2, "b0")));
        worker.runAll();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isEqualTo(2);

        // Section 1 prepend has mStart > 0 so prependedCount == 0!
        sec1.submitList(Arrays.asList(row(200, "p2"), row(10, "h1"), row(11, "b1")));
        worker.runAll();
        idleMain();
        assertThat(observer.mLastUpdate.prependedCount()).isZero();

        // Collapse section 1 with KEEP_FIRST_ROW_HEADER: combined structural + header payload diff!
        sections.setSectionCollapseMode(2, CollapseMode.KEEP_FIRST_ROW_HEADER);
        sections.setSectionExpanded(2, false);
        observer.mLastUpdate = null;

        // Change row 0 content ("p2" -> "p2-count-4") AND append row 12 (structural + payload).
        sec1.submitList(
                Arrays.asList(row(200, "p2-count-4"), row(10, "h1"), row(11, "b1"), row(12, "b2")));
        worker.runAll();
        idleMain();
        assertThat(observer.mLastUpdate).isNotNull();
        assertThat(observer.mLastUpdate.changesStructure()).isFalse();
        assertThat(observer.mLastUpdate.payloadAt(4)).isEqualTo("p2->p2-count-4");
    }
}
