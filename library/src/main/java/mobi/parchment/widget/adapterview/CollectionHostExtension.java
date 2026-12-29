// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import android.graphics.Canvas;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Pluggable host extension SPI for {@link AbstractAdapterView}.
 *
 * <p>Uses an abstract base class (avoiding minSdk 21 interface default-method desugaring overhead)
 * with capability bitmask gating ({@code mCapabilityMask}) and a per-registration active guard so
 * plain collections skip unused hook loops with a single bit-test and zero allocations.
 */
abstract class CollectionHostExtension {
    static final int CAP_TOUCH = 1;
    static final int CAP_KEY = 1 << 1;
    static final int CAP_LONG_CLICK = 1 << 2;
    static final int CAP_CLICK = 1 << 3;
    static final int CAP_OVERLAY = 1 << 4;
    static final int CAP_HOST_A11Y = 1 << 5;
    static final int CAP_ITEM_A11Y = 1 << 6;
    static final int CAP_LIFECYCLE = 1 << 7;
    static final int CAP_CHILD_EVENTS = 1 << 8;
    static final int CAP_MODAL_KEY = 1 << 9;

    static final int PRIORITY_PINCH_ZOOM = 10;
    static final int PRIORITY_CARD_DECK = 20;
    static final int PRIORITY_DRAG_SELECT = 30;
    static final int PRIORITY_ITEM_GESTURE = 40;
    static final int PRIORITY_CHOICE = 50;

    private final int mCapabilities;
    private final int mPriority;
    private Registration mRegistration;

    CollectionHostExtension(final int capabilities, final int priority) {
        mCapabilities = capabilities;
        mPriority = priority;
    }

    final void unregisterFromHost() {
        final Registration current = mRegistration;
        if (current == null) return;
        mRegistration = null;
        current.mActive = 0;
        current.mRegistry.remove(current);
    }

    // Snapshots can outlive a detach followed by immediate reattachment, even to the same host.
    private static final class Registration {
        final Registry mRegistry;
        final CollectionHostExtension mExtension;
        int mActive;

        Registration(final Registry registry, final CollectionHostExtension extension) {
            mRegistry = registry;
            mExtension = extension;
            mActive = extension.mCapabilities;
        }
    }

    void onHostEvent(final int event) {}

    void onItemsUpdated(@NonNull final AdapterUpdate update) {}

    void onChildAttached(@NonNull final View child) {}

    void onChildRemoved(@NonNull final View child, final int removalReason) {}

    /** Whether the current pointer can start a swipe toward FOCUS_LEFT or FOCUS_RIGHT. */
    boolean canSwipeHorizontally(final int direction) {
        return false;
    }

    boolean onHostTouchEvent(@NonNull final MotionEvent event) {
        return false;
    }

    boolean onHostKeyEvent(
            @NonNull final KeyEvent event, @NonNull final CollectionNavigation navigation) {
        return false;
    }

    boolean onItemLongClick(@NonNull final View row, final int position) {
        return false;
    }

    void onItemClick(@NonNull final View row, final int position, final int modifiers) {}

    void onDrawOverlay(@NonNull final Canvas canvas) {}

    void onPopulateHostAccessibility(@NonNull final AccessibilityNodeInfo info) {}

    boolean onPerformHostAccessibilityAction(final int action, @Nullable final Bundle arguments) {
        return false;
    }

    void onPopulateItemAccessibility(
            @NonNull final View row,
            final int position,
            @NonNull final AccessibilityNodeInfo info) {}

    boolean onPerformItemAccessibilityAction(
            @NonNull final View row, final int position, final int action) {
        return false;
    }

    /** Priority-ordered copy-on-write registry with fast capability bitmask gating. */
    static final class Registry {
        private static final Registration[] EMPTY = new Registration[0];

        private Registration[] mEntries = EMPTY;
        private int mCapabilityMask;

        boolean hasCapability(final int capabilityBit) {
            return (mCapabilityMask & capabilityBit) != 0;
        }

        void register(@NonNull final CollectionHostExtension extension) {
            if (extension.mRegistration != null && extension.mRegistration.mRegistry == this)
                return;
            extension.unregisterFromHost();
            final Registration entry = new Registration(this, extension);
            extension.mRegistration = entry;
            final Registration[] current = mEntries;
            final int len = current.length;
            final Registration[] next = new Registration[len + 1];
            int insertAt = len;
            for (int i = 0; i < len; i++) {
                if (extension.mPriority < current[i].mExtension.mPriority) {
                    insertAt = i;
                    break;
                }
            }
            System.arraycopy(current, 0, next, 0, insertAt);
            next[insertAt] = entry;
            System.arraycopy(current, insertAt, next, insertAt + 1, len - insertAt);
            mEntries = next;
            mCapabilityMask |= extension.mCapabilities;
        }

        private void remove(final Registration target) {
            final Registration[] current = mEntries;
            final int len = current.length;
            int found = -1;
            for (int i = 0; i < len; i++) {
                if (current[i] == target) {
                    found = i;
                    break;
                }
            }
            if (found < 0) return;
            if (len == 1) {
                mEntries = EMPTY;
                mCapabilityMask = 0;
                return;
            }
            final Registration[] next = new Registration[len - 1];
            System.arraycopy(current, 0, next, 0, found);
            System.arraycopy(current, found + 1, next, found, len - 1 - found);
            mEntries = next;
            int mask = 0;
            for (int i = 0; i < next.length; i++) {
                mask |= next[i].mActive;
            }
            mCapabilityMask = mask;
        }

        void dispatchHostEvent(final int event) {
            if ((mCapabilityMask & CAP_LIFECYCLE) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_LIFECYCLE) != 0) {
                    entry.mExtension.onHostEvent(event);
                }
            }
        }

        void dispatchItemsUpdated(@NonNull final AdapterUpdate update) {
            if ((mCapabilityMask & CAP_LIFECYCLE) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_LIFECYCLE) != 0) {
                    entry.mExtension.onItemsUpdated(update);
                }
            }
        }

        void dispatchChildAttached(@NonNull final View child) {
            if ((mCapabilityMask & CAP_CHILD_EVENTS) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_CHILD_EVENTS) != 0) {
                    entry.mExtension.onChildAttached(child);
                }
            }
        }

        void dispatchChildRemoved(@NonNull final View child, final int removalReason) {
            if ((mCapabilityMask & CAP_CHILD_EVENTS) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_CHILD_EVENTS) != 0) {
                    entry.mExtension.onChildRemoved(child, removalReason);
                }
            }
        }

        boolean canSwipeHorizontally(final int direction) {
            if ((mCapabilityMask & CAP_TOUCH) == 0) return false;
            final Registration[] snapshot = mEntries;
            for (final Registration entry : snapshot) {
                if ((entry.mActive & CAP_TOUCH) != 0
                        && entry.mExtension.canSwipeHorizontally(direction)
                        && entry.mActive != 0) {
                    return true;
                }
            }
            return false;
        }

        boolean dispatchTouchEvent(@NonNull final MotionEvent event) {
            if ((mCapabilityMask & CAP_TOUCH) == 0) return false;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_TOUCH) != 0 && entry.mExtension.onHostTouchEvent(event)) {
                    return true;
                }
            }
            return false;
        }

        boolean dispatchKeyEvent(
                @NonNull final KeyEvent event, @NonNull final CollectionNavigation navigation) {
            if ((mCapabilityMask & (CAP_MODAL_KEY | CAP_KEY)) == 0) return false;
            final Registration[] snapshot = mEntries;
            if ((mCapabilityMask & CAP_MODAL_KEY) != 0) {
                for (int i = snapshot.length - 1; i >= 0; i--) {
                    final Registration entry = snapshot[i];
                    if ((entry.mActive & CAP_MODAL_KEY) != 0
                            && entry.mExtension.onHostKeyEvent(event, navigation)) {
                        return true;
                    }
                }
            }
            if ((mCapabilityMask & CAP_KEY) != 0) {
                for (int i = 0; i < snapshot.length; i++) {
                    final Registration entry = snapshot[i];
                    if ((entry.mActive & CAP_KEY) != 0
                            && entry.mExtension.onHostKeyEvent(event, navigation)) {
                        return true;
                    }
                }
            }
            return false;
        }

        boolean dispatchItemLongClick(@NonNull final View row, final int position) {
            if ((mCapabilityMask & CAP_LONG_CLICK) == 0) return false;
            final Registration[] snapshot = mEntries;
            for (int i = snapshot.length - 1; i >= 0; i--) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_LONG_CLICK) != 0
                        && entry.mExtension.onItemLongClick(row, position)) {
                    return true;
                }
            }
            return false;
        }

        void dispatchItemClick(@NonNull final View row, final int position, final int modifiers) {
            if ((mCapabilityMask & CAP_CLICK) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_CLICK) != 0) {
                    entry.mExtension.onItemClick(row, position, modifiers);
                }
            }
        }

        void dispatchDrawOverlay(@NonNull final Canvas canvas) {
            if ((mCapabilityMask & CAP_OVERLAY) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_OVERLAY) != 0) {
                    entry.mExtension.onDrawOverlay(canvas);
                }
            }
        }

        void dispatchPopulateHostAccessibility(@NonNull final AccessibilityNodeInfo info) {
            if ((mCapabilityMask & CAP_HOST_A11Y) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_HOST_A11Y) != 0) {
                    entry.mExtension.onPopulateHostAccessibility(info);
                }
            }
        }

        boolean dispatchPerformHostAccessibilityAction(
                final int action, @Nullable final Bundle arguments) {
            if ((mCapabilityMask & CAP_HOST_A11Y) == 0) return false;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_HOST_A11Y) != 0
                        && entry.mExtension.onPerformHostAccessibilityAction(action, arguments)) {
                    return true;
                }
            }
            return false;
        }

        void dispatchPopulateItemAccessibility(
                @NonNull final View row,
                final int position,
                @NonNull final AccessibilityNodeInfo info) {
            if ((mCapabilityMask & CAP_ITEM_A11Y) == 0) return;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_ITEM_A11Y) != 0) {
                    entry.mExtension.onPopulateItemAccessibility(row, position, info);
                }
            }
        }

        boolean dispatchPerformItemAccessibilityAction(
                @NonNull final View row, final int position, final int action) {
            if ((mCapabilityMask & CAP_ITEM_A11Y) == 0) return false;
            final Registration[] snapshot = mEntries;
            for (int i = 0; i < snapshot.length; i++) {
                final Registration entry = snapshot[i];
                if ((entry.mActive & CAP_ITEM_A11Y) != 0
                        && entry.mExtension.onPerformItemAccessibilityAction(
                                row, position, action)) {
                    return true;
                }
            }
            return false;
        }
    }
}
