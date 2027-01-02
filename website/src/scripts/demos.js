// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { announce } from "./announce.js";
import { mountAdaptive } from "./demos/adaptive.js";
import { mountChapterScrubber } from "./demos/chapter-scrubber.js";
import { mountGallery } from "./demos/gallery.js";
import { mountGestures } from "./demos/gestures.js";
import { mountNestedShelves } from "./demos/nested-shelves.js";
import { mountParallax } from "./demos/parallax.js";
import { mountScrubber } from "./demos/scrubber.js";
import { mountSnapPaging } from "./demos/snap-paging.js";

const root = document.querySelector(".motion-lab");
if (root) {
    for (const panel of root.querySelectorAll("[data-lab-interactive]")) {
        panel.hidden = false;
    }

    // Global opt-in gesture & metric overlay toggle (default off)
    const overlayToggle = document.querySelector("#overlay-toggle");
    if (overlayToggle) {
        overlayToggle.hidden = false;
        overlayToggle.onclick = () => {
            const next = overlayToggle.getAttribute("aria-pressed") !== "true";
            overlayToggle.setAttribute("aria-pressed", String(next));
            root.dataset.overlays = next ? "on" : "off";
            announce(
                next ? "Gesture and metric overlays shown" : "Gesture and metric overlays hidden",
            );
        };
    }

    mountSnapPaging(root);
    mountParallax(root);
    mountScrubber(root);
    mountAdaptive(root);
    mountGallery(root);
    mountGestures();
    mountNestedShelves();
    mountChapterScrubber();
}
