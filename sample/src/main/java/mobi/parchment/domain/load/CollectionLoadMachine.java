// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.load;

/** Retains the current rows until a refresh succeeds and distinguishes requests from retries. */
public final class CollectionLoadMachine {
    public enum Status {
        READY,
        LOADING,
        FAILED
    }

    public enum Response {
        PRINTS,
        EMPTY,
        FAIL_ONCE
    }

    private Status mStatus;
    private Response mResponse;
    private int mAttempt;
    private boolean mHasPrints;

    public CollectionLoadMachine() {
        this(Status.READY, Response.PRINTS, 0, false);
    }

    public CollectionLoadMachine(
            final Status status,
            final Response response,
            final int attempt,
            final boolean hasPrints) {
        mStatus = status;
        mResponse = response;
        mAttempt = attempt;
        mHasPrints = hasPrints;
    }

    public boolean request(final Response response) {
        if (mStatus == Status.LOADING) {
            return false;
        }
        mResponse = response;
        mAttempt = 1;
        mStatus = Status.LOADING;
        return true;
    }

    public boolean retry() {
        if (mStatus != Status.FAILED) {
            return false;
        }
        mAttempt++;
        mStatus = Status.LOADING;
        return true;
    }

    public void complete() {
        if (mResponse == Response.FAIL_ONCE && mAttempt == 1) {
            mStatus = Status.FAILED;
        } else {
            mStatus = Status.READY;
            mHasPrints = mResponse != Response.EMPTY;
        }
    }

    public Status status() {
        return mStatus;
    }

    public Response response() {
        return mResponse;
    }

    public int attempt() {
        return mAttempt;
    }

    public boolean hasPrints() {
        return mHasPrints;
    }
}
