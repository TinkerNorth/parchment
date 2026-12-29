// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.spatial;

/** Resolves navigation before mapping a key to a destructive action. */
public final class SpatialKeyRouter {
    public enum Key {
        RESET,
        UNDO,
        BACK,
        REJECT,
        SUPER,
        ACCEPT,
        CONFIRM,
        LEFT,
        RIGHT,
        UP,
        OTHER
    }

    public enum Action {
        PASS,
        CONSUME,
        RESET,
        UNDO,
        LEFT,
        UP,
        RIGHT,
        PIN,
        FOCUS_MODES
    }

    private SpatialKeyRouter() {}

    public static Action deck(
            final Key key,
            final boolean inChrome,
            final boolean onPin,
            final boolean hasCard,
            final boolean canUndo,
            final boolean repeat) {
        final Action action = resolve(key, inChrome, onPin, hasCard, canUndo);
        return repeat && action != Action.PASS ? Action.CONSUME : action;
    }

    private static Action resolve(
            final Key key,
            final boolean inChrome,
            final boolean onPin,
            final boolean hasCard,
            final boolean canUndo) {
        switch (key) {
            case RESET:
                return Action.RESET;
            case UNDO:
                return canUndo ? Action.UNDO : Action.CONSUME;
            case BACK:
                return canUndo ? Action.UNDO : Action.PASS;
            case REJECT:
                return hasCard ? Action.LEFT : Action.CONSUME;
            case SUPER:
                return hasCard ? Action.UP : Action.CONSUME;
            default:
                break;
        }
        if (inChrome) {
            return Action.PASS;
        }
        if (key == Key.UP) {
            return Action.FOCUS_MODES;
        }
        if (!hasCard) {
            return Action.PASS;
        }
        switch (key) {
            case ACCEPT:
            case RIGHT:
                return Action.RIGHT;
            case LEFT:
                return Action.LEFT;
            case CONFIRM:
                return onPin ? Action.PASS : Action.PIN;
            default:
                return Action.PASS;
        }
    }
}
