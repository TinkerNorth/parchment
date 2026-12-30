// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import android.util.Log;
import java.util.regex.Pattern;

/** Shared wire format for the two benchmark APKs. Trial IDs are public correlation labels. */
public final class TrialLog {
    static final String TAG = "ParchmentBench";
    private static final Pattern PUBLIC_ID = Pattern.compile("[A-Za-z0-9_.-]{1,80}");

    private TrialLog() {}

    public enum Stage {
        SETUP("setup"),
        FRAME("frame"),
        REPORT("report"),
        INJECT("inject");

        private final String mCode;

        Stage(final String code) {
            mCode = code;
        }
    }

    public static String requireTrialId(final String id) {
        if (!valid(id)) {
            throw new IllegalArgumentException("Expected a public trial ID in the token extra");
        }
        return id;
    }

    // Setup can fail before validation. Never include a rejected label, other extras or a
    // throwable here. Even a parsing exception can contain the original input.
    public static void failed(final String id, final Stage stage) {
        Log.e(TAG, valid(id) ? "FAILED " + id + " " + stage.mCode : "Rejected benchmark trial ID");
    }

    private static boolean valid(final String id) {
        return id != null && PUBLIC_ID.matcher(id).matches();
    }
}
