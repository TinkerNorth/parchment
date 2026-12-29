// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.host;

import android.view.View;

/**
 * Coalesces repeated pre-draw observations into one main-thread render outside layout. Owners call
 * cancel when their observed view is detached or replaced.
 */
public abstract class PreDrawTelemetryThrottle implements Runnable {
    private View mTarget;
    private boolean mForce;

    public final void schedule(final View target, final boolean force) {
        mForce |= force;
        if (isPending()) {
            return;
        }
        mTarget = target;
        if (!target.post(this)) {
            reset();
        }
    }

    public final boolean isPending() {
        return mTarget != null;
    }

    public final void cancel() {
        if (mTarget != null) {
            mTarget.removeCallbacks(this);
            reset();
        }
    }

    @Override
    public final void run() {
        if (!isPending()) {
            return;
        }
        final boolean force = mForce;
        reset();
        render(force);
    }

    protected abstract void render(boolean force);

    private void reset() {
        mTarget = null;
        mForce = false;
    }
}
