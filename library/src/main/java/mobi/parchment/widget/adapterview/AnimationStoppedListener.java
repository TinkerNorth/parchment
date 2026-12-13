// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/** Notifies listeners when an ongoing scroll animation stops. */
public interface AnimationStoppedListener {
    /** Called when scroll animation ceases and motion settles. */
    public void onAnimationStopped();

    /**
     * Returns whether a touch pointer is currently held on the collection.
     *
     * @return {@code true} while a touch gesture is active
     */
    public default boolean isAFingerDown() {
        return false;
    }
}
