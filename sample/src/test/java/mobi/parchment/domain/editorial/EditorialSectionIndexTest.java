// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.editorial;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class EditorialSectionIndexTest {
    @Test
    public void collapsedChaptersShareOffsetsWithJumpAndScrubTargets() {
        final int[] keys = {1, 2, 3};
        final int[] lengths = {4, 1, 3};
        final EditorialSectionIndex index = EditorialSectionIndex.chapters(keys, lengths);
        assertThat(index.startForKey(2)).isEqualTo(4);
        assertThat(index.startForKey(3)).isEqualTo(5);
        assertThat(index.startForKey(4)).isEqualTo(-1);
        assertThat(index.step(3, 1)).isEqualTo(4);
        assertThat(index.step(4, 1)).isEqualTo(5);
        assertThat(index.step(5, -1)).isEqualTo(4);
    }

    @Test
    public void surveyJumpsStopAtBothEndsAndKeepTheirOwnMilestones() {
        final int[] starts = {0, 500, 999};
        final EditorialSectionIndex index = EditorialSectionIndex.milestones(starts);
        starts[1] = 2;
        assertThat(index.step(0, -1)).isZero();
        assertThat(index.step(1, 1)).isEqualTo(500);
        assertThat(index.step(1200, 1)).isEqualTo(999);
        final EditorialSectionIndex empty = EditorialSectionIndex.milestones(new int[0]);
        assertThat(empty.step(0, 1)).isEqualTo(-1);
    }
}
