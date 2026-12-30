// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;

public final class Phase14AbInjector extends Instrumentation {
    private Bundle mArguments;

    @Override
    public void onCreate(final Bundle arguments) {
        super.onCreate(arguments);
        mArguments = arguments;
        start();
    }

    @Override
    public void onStart() {
        final Bundle result = new Bundle();
        try {
            Phase14AbBridge.runInstrumentation(this, mArguments);
            finish(Activity.RESULT_OK, result);
        } catch (final RuntimeException failure) {
            TrialLog.failed(
                    mArguments == null ? null : mArguments.getString("token"),
                    TrialLog.Stage.INJECT);
            result.putString("error", "Phase 14 instrumentation failed");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
