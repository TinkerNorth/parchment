// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcel;
import android.os.Parcelable;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.SeekBar;
import androidx.annotation.Nullable;
import java.util.Collections;
import java.util.List;
import mobi.parchment.widget.haptics.HapticDetentConfig;
import mobi.parchment.widget.haptics.HapticDetentController;
import mobi.parchment.widget.haptics.HapticDetentType;

/** A labelled, discrete seek bar that navigates by stable chapter key. */
public final class SectionScrubber extends SeekBar {
    /** An immutable chapter. Supply -1 as its first position while it has no rows. */
    public static final class Section {
        private final long mKey;
        private final String mLabel;
        private final int mFirstPosition;

        /**
         * Creates an immutable chapter descriptor.
         *
         * @param key stable chapter key
         * @param label non-blank human-readable chapter label
         * @param firstPosition first adapter position of the chapter, or {@code -1} while empty
         */
        public Section(final long key, final String label, final int firstPosition) {
            if (label == null || label.trim().isEmpty())
                throw new IllegalArgumentException("A section needs a label");
            if (firstPosition < -1) throw new IllegalArgumentException("Invalid section start");
            mKey = key;
            mLabel = label;
            mFirstPosition = firstPosition;
        }

        /**
         * Returns the stable chapter key.
         *
         * @return stable chapter key
         */
        public long getKey() {
            return mKey;
        }

        /**
         * Returns the chapter display label.
         *
         * @return non-blank chapter label
         */
        public String getLabel() {
            return mLabel;
        }

        /**
         * Returns the first adapter position belonging to this chapter, or {@code -1} when empty.
         *
         * @return first adapter position, or {@code -1}
         */
        public int getFirstPosition() {
            return mFirstPosition;
        }
    }

    /** Receives the currently available target when the user scrubs or calls scrubToKey. */
    public interface OnSectionScrubListener {
        /**
         * Called when the user or caller selects a chapter target.
         *
         * @param section target section descriptor
         */
        void onScrubTo(Section section);
    }

    private SectionScrubIndex mSections = new SectionScrubIndex(Collections.emptyList());
    private Drag mDrag;
    private Section mCurrent;
    private Long mRestoreKey;
    private boolean mAppEnabled;
    private int mVisiblePosition;
    private OnSectionScrubListener mListener;
    private OnSeekBarChangeListener mSeekListener;
    @Nullable private HapticDetentConfig mHapticDetentConfig;
    @Nullable private HapticDetentController mHapticDetentController;
    @Nullable private AbstractAdapterView<?, ?> mHapticHost;
    private float mLastTouchX;
    private long mLastTouchTimeMs;
    private boolean mHasLastTouch;
    private float mScrubVelocityPxPerSec;

    /**
     * Creates a section scrubber view.
     *
     * @param context view context
     */
    public SectionScrubber(final Context context) {
        this(context, null);
    }

    /**
     * Creates a section scrubber view from XML attributes.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     */
    public SectionScrubber(final Context context, final AttributeSet attrs) {
        this(context, attrs, android.R.attr.seekBarStyle);
    }

    /**
     * Creates a section scrubber view with a default style attribute.
     *
     * @param context view context
     * @param attrs XML attribute set, or {@code null}
     * @param style default style attribute resource ID
     */
    public SectionScrubber(final Context context, final AttributeSet attrs, final int style) {
        super(context, attrs, style);
        mAppEnabled = isEnabled();
        setClickable(true);
        super.setOnSeekBarChangeListener(new Changes(this));
        showRange();
    }

    /**
     * Replaces the snapshot. Keys must be unique and populated section starts must increase.
     *
     * @param sections ordered list of chapter descriptors
     */
    public void setSections(final List<Section> sections) {
        final SectionScrubIndex next = new SectionScrubIndex(sections);
        final Section previous = mCurrent;
        mSections = next;
        mCurrent = previous == null ? null : next.forKey(previous.getKey());
        if (mRestoreKey != null && next.size() > 0) {
            mCurrent = next.forKey(mRestoreKey);
            mRestoreKey = null;
        }
        final Drag drag = mDrag;
        if (drag == null) {
            resumeFollowing();
            return;
        }
        showLabel();
        if (drag == mDrag
                && drag.mRequested
                && mCurrent != null
                && previous != null
                && previous.getFirstPosition() != mCurrent.getFirstPosition()) {
            dispatch(mCurrent);
        }
    }

    /**
     * Returns the currently highlighted chapter, or {@code null} when no section is active.
     *
     * @return current section descriptor, or {@code null}
     */
    public Section getCurrentSection() {
        return mCurrent;
    }

    /**
     * Installs the callback invoked when scrubbing selects a chapter.
     *
     * @param listener scrub callback, or {@code null} to clear
     */
    public void setOnSectionScrubListener(final OnSectionScrubListener listener) {
        mListener = listener;
    }

    /**
     * Configures velocity-aware haptic detents emitted when scrubbing crosses chapter boundaries.
     *
     * @param config haptic detent configuration, or {@code null} to disable scrubber-local haptics
     */
    public void setHapticDetentConfig(@Nullable final HapticDetentConfig config) {
        mHapticDetentConfig = config;
        mHapticDetentController =
                config != null && config.isEnabled() ? new HapticDetentController(config) : null;
    }

    /**
     * Returns the haptic detent configuration installed directly on this scrubber, or {@code null}.
     *
     * @return scrubber haptic configuration, or {@code null}
     */
    @Nullable
    public HapticDetentConfig getHapticDetentConfig() {
        return mHapticDetentConfig;
    }

    /**
     * Pairs this scrubber with a collection host so chapter boundary crossings reuse the host's
     * configured {@link HapticDetentConfig} when no scrubber-local config is set.
     *
     * @param host collection host view, or {@code null} to unpair
     */
    public void setHapticHost(@Nullable final AbstractAdapterView<?, ?> host) {
        mHapticHost = host;
    }

    /**
     * Follows manual scrolling without dispatching a jump; touch tracking owns the thumb.
     *
     * @param firstVisiblePosition first visible adapter position in the paired collection
     */
    public void showPosition(final int firstVisiblePosition) {
        if (firstVisiblePosition < 0) return;
        mVisiblePosition = firstVisiblePosition;
        if (mDrag != null || mRestoreKey != null) return;
        final Section next = mSections.forPosition(firstVisiblePosition);
        if (mCurrent == next) return;
        mCurrent = next;
        showCurrent();
    }

    /**
     * Requests this key at its latest position. Returns false if unavailable or disabled.
     *
     * @param key stable chapter key to jump to
     * @return {@code true} if the target chapter existed and the listener was invoked
     */
    public boolean scrubToKey(final long key) {
        final Section target = mSections.forKey(key);
        if (target == null || !isEnabled() || mListener == null) return false;
        final Section previous = mCurrent;
        mRestoreKey = null;
        mCurrent = target;
        if (mDrag != null) mDrag.mRequested = true;
        showCurrent();
        if (target != mCurrent) return false;
        if (previous == null || previous.getKey() != target.getKey()) {
            triggerScrubDetent();
        }
        dispatch(target);
        return true;
    }

    private void triggerScrubDetent() {
        final HapticDetentController controller =
                mHapticDetentController != null
                        ? mHapticDetentController
                        : (mHapticHost != null
                                ? mHapticHost.mFramePipeline.mTelemetry.getHapticDetentController()
                                : null);
        if (controller != null) {
            controller.trigger(this, HapticDetentType.SCRUB_TICK, mScrubVelocityPxPerSec);
        }
    }

    private void dispatch(final Section target) {
        if (mListener != null) mListener.onScrubTo(target);
    }

    private void showRange() {
        super.setEnabled(mAppEnabled && mSections.size() > 0);
        setMax(Math.max(0, mSections.size() - 1));
        setKeyProgressIncrement(1);
        showCurrent();
    }

    private void showCurrent() {
        final SectionScrubIndex range = mDrag == null ? mSections : mDrag.mSections;
        if (mCurrent != null) {
            final int index = range.ordinal(mCurrent.getKey());
            if (index >= 0 && getProgress() != index) setProgress(index);
        }
        showLabel();
    }

    private void showLabel() {
        if (Build.VERSION.SDK_INT >= 30)
            setStateDescription(mCurrent == null ? null : mCurrent.getLabel());
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(final AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        if (mCurrent == null) return;
        if (Build.VERSION.SDK_INT >= 30) info.setStateDescription(mCurrent.getLabel());
        else info.setText(mCurrent.getLabel());
    }

    @Override
    public boolean performAccessibilityAction(final int action, final Bundle arguments) {
        if (isEnabled()) {
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                return requestOrdinal(getProgress() + 1);
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                return requestOrdinal(getProgress() - 1);
            if (Build.VERSION.SDK_INT >= 24
                    && action == android.R.id.accessibilityActionSetProgress) {
                if (arguments == null
                        || !arguments.containsKey(
                                AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)) return false;
                final float progress =
                        arguments.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE);
                if (!(progress >= 0 && progress <= getMax())) return false;
                return requestOrdinal(Math.round(progress));
            }
        }
        return super.performAccessibilityAction(action, arguments);
    }

    private boolean requestOrdinal(final int ordinal) {
        final SectionScrubIndex range = mDrag == null ? mSections : mDrag.mSections;
        final Section target = range.at(ordinal);
        return target != null && scrubToKey(target.getKey());
    }

    @Override
    public void setEnabled(final boolean enabled) {
        if (!enabled && mDrag != null) cancelTouch();
        mAppEnabled = enabled;
        super.setEnabled(enabled && (mSections == null || mSections.size() > 0));
    }

    @Override
    public void setOnSeekBarChangeListener(final OnSeekBarChangeListener listener) {
        mSeekListener = listener;
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        final int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && isEnabled()) {
            mDrag = new Drag(mSections);
            mLastTouchX = event.getX();
            mLastTouchTimeMs = event.getEventTime();
            mHasLastTouch = true;
            mScrubVelocityPxPerSec = 0f;
        } else if (action == MotionEvent.ACTION_MOVE && mHasLastTouch) {
            final long nowMs = event.getEventTime();
            final long dtMs = nowMs - mLastTouchTimeMs;
            if (dtMs > 0L) {
                mScrubVelocityPxPerSec = (event.getX() - mLastTouchX) * 1000f / dtMs;
                mLastTouchX = event.getX();
                mLastTouchTimeMs = nowMs;
            }
        }
        final Drag drag = mDrag;
        if (drag == null) return false;
        final boolean handled = super.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP && handled && mDrag == drag && !drag.mRequested)
            performClick();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            mHasLastTouch = false;
            mScrubVelocityPxPerSec = 0f;
            finishDrag(drag);
        }
        return handled;
    }

    @Override
    public boolean performClick() {
        final boolean requested = requestOrdinal(getProgress());
        return super.performClick() || requested;
    }

    private void finishDrag(final Drag drag) {
        if (mDrag != drag) return;
        mDrag = null;
        resumeFollowing();
    }

    private void resumeFollowing() {
        if (mDrag != null) return;
        if (mCurrent == null) mCurrent = mSections.forPosition(mVisiblePosition);
        showRange();
    }

    private void cancelTouch() {
        mDrag = null;
        final long now = SystemClock.uptimeMillis();
        final MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        try {
            super.onTouchEvent(cancel);
        } finally {
            cancel.recycle();
            resumeFollowing();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (mDrag != null) cancelTouch();
        super.onDetachedFromWindow();
    }

    @Override
    public Parcelable onSaveInstanceState() {
        final Long key = mCurrent == null ? mRestoreKey : Long.valueOf(mCurrent.getKey());
        return new SavedState(super.onSaveInstanceState(), key);
    }

    @Override
    public void onRestoreInstanceState(final Parcelable state) {
        if (!(state instanceof SavedState)) {
            super.onRestoreInstanceState(state);
            return;
        }
        final SavedState saved = (SavedState) state;
        super.onRestoreInstanceState(saved.getSuperState());
        mRestoreKey = saved.mKey;
        if (mRestoreKey != null && mSections.size() > 0) {
            final Section restored = mSections.forKey(mRestoreKey);
            if (restored != null) mCurrent = restored;
            mRestoreKey = null;
        }
        showRange();
    }

    /** Saved by Android when the scrubber has a view ID. */
    public static final class SavedState extends BaseSavedState {
        /** Parcel creator for restoring scrubber state. */
        public static final Parcelable.Creator<SavedState> CREATOR = new StateCreator();

        private final Long mKey;

        private SavedState(final Parcelable parent, final Long key) {
            super(parent);
            mKey = key;
        }

        private SavedState(final Parcel source) {
            super(source);
            mKey = source.readInt() == 0 ? null : source.readLong();
        }

        private SavedState(final Parcelable superState, final Parcel source) {
            super(superState);
            mKey = source.readInt() == 0 ? null : source.readLong();
        }

        @Override
        public void writeToParcel(final Parcel out, final int flags) {
            super.writeToParcel(out, flags);
            out.writeInt(mKey == null ? 0 : 1);
            if (mKey != null) out.writeLong(mKey);
        }

        private static final class StateCreator
                implements Parcelable.ClassLoaderCreator<SavedState> {
            @Override
            public SavedState createFromParcel(final Parcel source, final ClassLoader loader) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    final ClassLoader resolved =
                            loader != null ? loader : SavedState.class.getClassLoader();
                    return new SavedState(
                            LayoutManagerState.readSuperState(source, resolved), source);
                }
                return new SavedState(source);
            }

            @Override
            public SavedState createFromParcel(final Parcel source) {
                return createFromParcel(source, SavedState.class.getClassLoader());
            }

            @Override
            public SavedState[] newArray(final int size) {
                return new SavedState[size];
            }
        }
    }

    private static final class Drag {
        final SectionScrubIndex mSections;
        boolean mRequested;

        Drag(final SectionScrubIndex sections) {
            mSections = sections;
        }
    }

    private static final class Changes implements OnSeekBarChangeListener {
        private final SectionScrubber mBar;

        Changes(final SectionScrubber bar) {
            mBar = bar;
        }

        @Override
        public void onProgressChanged(
                final SeekBar bar, final int progress, final boolean fromUser) {
            if (fromUser) mBar.requestOrdinal(progress);
            if (mBar.mSeekListener != null)
                mBar.mSeekListener.onProgressChanged(bar, progress, fromUser);
        }

        @Override
        public void onStartTrackingTouch(final SeekBar bar) {
            if (mBar.mSeekListener != null) mBar.mSeekListener.onStartTrackingTouch(bar);
        }

        @Override
        public void onStopTrackingTouch(final SeekBar bar) {
            if (mBar.mSeekListener != null) mBar.mSeekListener.onStopTrackingTouch(bar);
        }
    }
}
