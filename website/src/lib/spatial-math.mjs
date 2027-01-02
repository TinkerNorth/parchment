// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's true 3D SpatialMotionPolicy presets
 * (CardTransformPresets.java, MotionTransform3D.java) and 2D card-deck
 * interaction controller (CardDeckTouchController.java).
 *
 * Zero DOM dependencies.
 */

export { SPATIAL_PRESETS, SPATIAL_PRESET_META } from "./spatial/preset-meta.mjs";
export { evaluateSpatialPose } from "./spatial/presets.mjs";
export {
    bringCardToFront,
    createCardDeckState,
    dismissTopCard,
    evaluateDeckCard,
    resetDeck,
    shouldCommitDismiss,
    togglePinCard,
    undoDismiss,
} from "./spatial/card-deck.mjs";
