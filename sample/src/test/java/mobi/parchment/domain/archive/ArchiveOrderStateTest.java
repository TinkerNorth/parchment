// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.archive;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.Test;

public final class ArchiveOrderStateTest {
    @Test
    public void undoUsesTheNextPrintIdentityAfterAnotherMove() {
        final ArchiveOrderState order = new ArchiveOrderState(5);
        order.toggle(1);
        order.startMoving(1);
        order.archive(1);
        assertThat(order.open()).isEqualTo(ArchiveOrderState.NONE);
        assertThat(order.moving()).isEqualTo(ArchiveOrderState.NONE);
        order.move(1, 2);
        assertThat(order.undo()).isEqualTo(2);
        assertThat(order.snapshot()).containsExactly(0, 3, 1, 2, 4);
        assertThat(order.undo()).isEqualTo(ArchiveOrderState.NONE);
    }

    @Test
    public void restoreKeepsOnlyValidAnchorsAndCopiesTheOrder() {
        final ArchiveOrderState order = new ArchiveOrderState(4);
        order.restore(Arrays.asList(3, 2, 0), 0, 1, 2, 3);
        assertThat(order.open()).isEqualTo(0);
        assertThat(order.moving()).isEqualTo(3);
        order.snapshot().clear();
        assertThat(order.undo()).isEqualTo(1);
        assertThat(order.snapshot()).containsExactly(3, 1, 2, 0);
        order.restore(Arrays.asList(3, 0), 1, 3, 0, 2);
        assertThat(order.open()).isEqualTo(ArchiveOrderState.NONE);
        assertThat(order.moving()).isEqualTo(ArchiveOrderState.NONE);
        assertThat(order.undo()).isEqualTo(ArchiveOrderState.NONE);
    }

    @Test
    public void invalidSavedRowsRestoreTheDefaultCatalog() {
        final ArchiveOrderState order = new ArchiveOrderState(3);
        order.restore(Arrays.asList(1, 1), 1, 0, 1, 1);
        assertThat(order.snapshot()).containsExactly(0, 1, 2);
        order.restore(Arrays.asList(3, 0), 1, 3, 0, 2);
        assertThat(order.snapshot()).containsExactly(0, 1, 2);
        order.restore(Arrays.asList(-1, 0), 1, 3, 0, 2);
        assertThat(order.snapshot()).containsExactly(0, 1, 2);
        order.restore(Arrays.asList(null, 0), 1, 3, 0, 2);
        assertThat(order.snapshot()).containsExactly(0, 1, 2);
        order.restore(null, 1, 3, 0, 2);
        assertThat(order.snapshot()).containsExactly(0, 1, 2);
    }

    @Test
    public void undoAfterArchivingTheLastRowAppendsIt() {
        final ArchiveOrderState order = new ArchiveOrderState(2);
        order.archive(1);
        assertThat(order.undo()).isEqualTo(1);
        assertThat(order.snapshot()).containsExactly(0, 1);
    }
}
