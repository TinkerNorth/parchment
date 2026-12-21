// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.app.Activity;
import android.os.Bundle;

public final class Phase14AbActivity extends Activity {
    private Object mSession;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mSession = Phase14AbBridge.onCreate(this, savedInstanceState);
    }

    @Override
    protected void onDestroy() {
        Phase14AbBridge.onDestroy(this, mSession);
        mSession = null;
        super.onDestroy();
    }

    Object session() {
        return mSession;
    }
}
