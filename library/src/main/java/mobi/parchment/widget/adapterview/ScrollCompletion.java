// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Receives one terminal outcome for one accepted animated scroll on the main looper. */
public interface ScrollCompletion {
    /** Terminal state of an accepted animated scroll request. */
    enum Outcome {
        /** The target reached its resting location. */
        COMPLETED,
        /** The host stopped before the target arrived, including a layout unable to advance. */
        INTERRUPTED,
        /** The host accepted a newer scroll command. */
        REPLACED,
        /** The accepted target disappeared during the seek. */
        TARGET_REMOVED
    }

    /**
     * Called once on the main looper when the accepted scroll finishes or terminates.
     *
     * @param outcome terminal scroll outcome
     */
    void onFinished(Outcome outcome);
}
