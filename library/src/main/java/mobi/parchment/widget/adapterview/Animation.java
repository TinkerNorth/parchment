// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

/**
 * Tracks per-frame displacement, gesture origin, and optional seek target for a scroll animation.
 */
public class Animation {
    /** Sentinel indicating no programmatic seek target position is active. */
    public static final int NO_SEEK_TARGET = -1;

    private static final int ANIMATION_ID_LIMIT = 100;
    private static final boolean A_GESTURE = true;
    private int mId;
    private int mDisplacement;
    private boolean mIsAGesture = A_GESTURE;
    private int mSeekTarget = NO_SEEK_TARGET;

    /** Creates an idle animation state. */
    public Animation() {}

    /**
     * Returns the cyclic identifier for the active animation sequence.
     *
     * @return animation sequence identifier
     */
    public int getId() {
        return mId;
    }

    /**
     * Records the signed displacement for the current frame.
     *
     * @param displacemente signed frame delta in pixels
     */
    protected void setDisplacement(final int displacemente) {
        mDisplacement = displacemente;
    }

    /**
     * Returns the signed displacement for the current frame.
     *
     * @return signed frame delta in pixels
     */
    public int getDisplacement() {
        return mDisplacement;
    }

    /**
     * Returns whether this animation originated from a user touch gesture.
     *
     * @return {@code true} for gesture-driven motion, {@code false} for programmatic seeks
     */
    public boolean isAGesture() {
        return mIsAGesture;
    }

    /**
     * Returns the adapter position targeted by a programmatic seek, or {@link #NO_SEEK_TARGET}.
     *
     * @return target adapter position, or {@link #NO_SEEK_TARGET}
     */
    public int getSeekTarget() {
        return mSeekTarget;
    }

    /**
     * Sets the target adapter position for a programmatic seek.
     *
     * @param seekTarget target adapter position, or {@link #NO_SEEK_TARGET}
     */
    protected void setSeekTarget(final int seekTarget) {
        mSeekTarget = seekTarget;
    }

    /** Starts a new gesture-driven animation sequence and resets displacement. */
    protected void newAnimation() {
        newAnimation(A_GESTURE);
    }

    /**
     * Starts a new animation sequence and resets displacement and seek target.
     *
     * @param isAGesture {@code true} if initiated by a user touch gesture
     */
    protected void newAnimation(final boolean isAGesture) {
        mId = (mId + 1) % ANIMATION_ID_LIMIT;
        mDisplacement = 0;
        mIsAGesture = isAGesture;
        mSeekTarget = NO_SEEK_TARGET;
    }

    @Override
    public String toString() {
        return " [ mid: " + mId + " mDisplacement: " + mDisplacement + " ] ";
    }
}
