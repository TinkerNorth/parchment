// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Receives one terminal outcome for one accepted animated scroll on the main looper. */
public interface ScrollCompletion {
    enum Outcome {
        /** The target reached its resting location. */
        COMPLETED,
        /** An input gesture, stop, detachment, or adapter replacement ended the motion. */
        INTERRUPTED,
        /** The host accepted a newer scroll command. */
        REPLACED,
        /** The accepted target disappeared during the seek. */
        TARGET_REMOVED
    }

    void onFinished(Outcome outcome);
}
