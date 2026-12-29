// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.load;

import static org.assertj.core.api.Assertions.assertThat;

import mobi.parchment.domain.load.CollectionLoadMachine.Response;
import mobi.parchment.domain.load.CollectionLoadMachine.Status;
import org.junit.Test;

public final class CollectionLoadMachineTest {
    @Test
    public void duplicateRequestsAndEarlyRetriesDoNotReplaceAnOutstandingRequest() {
        final CollectionLoadMachine load = new CollectionLoadMachine();
        assertThat(load.retry()).isFalse();
        assertThat(load.request(Response.PRINTS)).isTrue();
        assertThat(load.request(Response.EMPTY)).isFalse();
        assertThat(load.retry()).isFalse();
        assertThat(load.status()).isEqualTo(Status.LOADING);
        assertThat(load.response()).isEqualTo(Response.PRINTS);
        load.complete();
        assertThat(load.hasPrints()).isTrue();
        assertThat(load.status()).isEqualTo(Status.READY);
        assertThat(load.attempt()).isEqualTo(1);
    }

    @Test
    public void failedRefreshRetainsPrintsAndARecreatedRetryResumesTheSameAttempt() {
        final CollectionLoadMachine load = new CollectionLoadMachine();
        load.request(Response.PRINTS);
        load.complete();
        load.request(Response.FAIL_ONCE);
        load.complete();
        assertThat(load.status()).isEqualTo(Status.FAILED);
        assertThat(load.hasPrints()).isTrue();
        assertThat(load.retry()).isTrue();
        final CollectionLoadMachine restored =
                new CollectionLoadMachine(
                        load.status(), load.response(), load.attempt(), load.hasPrints());
        assertThat(restored.attempt()).isEqualTo(2);
        restored.complete();
        assertThat(restored.status()).isEqualTo(Status.READY);
        assertThat(restored.hasPrints()).isTrue();
        restored.request(Response.EMPTY);
        assertThat(restored.hasPrints()).isTrue();
        restored.complete();
        assertThat(restored.hasPrints()).isFalse();
    }
}
