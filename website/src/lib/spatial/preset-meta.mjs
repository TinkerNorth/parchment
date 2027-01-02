// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Spatial 3D preset identifiers and display metadata matching CardTransformPresets.java.
 */

export const SPATIAL_PRESETS = Object.freeze([
    "coverflow",
    "cylinder",
    "cube",
    "book",
    "accordion",
    "helix",
    "deck",
]);

export const SPATIAL_PRESET_META = Object.freeze({
    coverflow: Object.freeze({
        id: "coverflow",
        label: "Cover Flow 3D",
        javaFactory: "CardTransformPresets.coverFlow3D()",
        summary:
            "Monotonic inward foreshortening pull, cross-axis tilt, Z-ordering, and specular sheen.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    cylinder: Object.freeze({
        id: "cylinder",
        label: "Cylindrical Wheel",
        javaFactory: "CardTransformPresets.cylindricalWheel()",
        summary:
            "Convex drum projection along arc-length angle with automatic 90-degree back-face culling.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    cube: Object.freeze({
        id: "cube",
        label: "Card Cube",
        javaFactory: "CardTransformPresets.cardCube()",
        summary: "Edge-pivoted 90-degree cube faces sharing inner hinge edges with zero seam gaps.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    book: Object.freeze({
        id: "book",
        label: "Book Flip",
        javaFactory: "CardTransformPresets.bookFlip()",
        summary:
            "Spine-hinged page turns lifting outgoing leaves with back-face culling past 90 degrees.",
        perspectivePx: 1400,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    accordion: Object.freeze({
        id: "accordion",
        label: "Accordion Fold",
        javaFactory: "CardTransformPresets.accordionFold()",
        summary: "Alternating even/odd V-fold hinges with inward trigonometric crease compression.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    helix: Object.freeze({
        id: "helix",
        label: "Helix Depth Wheel",
        javaFactory: "CardTransformPresets.helixDepthWheel()",
        summary: "Sinusoidal cross-axis arc with focal magnification, radial 3D twist, and roll.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
    deck: Object.freeze({
        id: "deck",
        label: "Card Deck Stack",
        javaFactory: "CardTransformPresets.cardDeckStack()",
        summary:
            "In-place anchor-collapsed card stack with shrinkage-compensated peeks and fan tilt.",
        perspectivePx: 1200,
        supportsOrientation: true,
        supportsRtl: true,
    }),
});
