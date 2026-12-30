// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { announce } from "./announce.js";
import { createFrameScheduler, createReducedMotionController } from "./lab-runtime.js";
import { observeLabs } from "./labs/lazy.js";
import mountSpatial from "./labs/spatial-3d-lab.js";
import mountTwinTabs from "./labs/twin-tabs.js";

const modern = () => import("./labs/modern.js");
const deferred = {
    "lab-m3-carousel": async () => (await import("./labs/m3-carousel-lab.js")).default,
    "lab-pinch-zoom": async () => (await modern()).pinchZoom,
    "lab-drag-lasso": async () => (await modern()).dragLasso,
    "lab-foldable-hinge": async () => (await modern()).foldableHinge,
    "lab-prepend-anchor": async () => (await modern()).prependAnchor,
    "lab-collapsing-chrome": async () => (await modern()).collapsingChrome,
    "lab-million-rows": async () => (await modern()).millionRows,
    "lab-depth-parallax": async () => (await modern()).depthParallax,
    "lab-tv-focus": async () => (await modern()).tvFocus,
};

const root = document.querySelector(".motion-lab");
if (root) {
    for (const panel of root.querySelectorAll(".next-lab-card [data-lab-interactive]")) {
        panel.hidden = false;
    }

    const toggle = root.querySelector("#reduced-motion-toggle");
    if (toggle) toggle.hidden = false;
    const reducedMotionCtrl = createReducedMotionController(root, toggle);
    reducedMotionCtrl.subscribe((reduced) => {
        announce(
            reduced
                ? "Reduced motion enabled: 3D transforms flattened, auto-play paused, backdrops locked"
                : "Reduced motion disabled: full 3D and parallax motion active",
        );
    });

    const runtime = { reducedMotionCtrl, scheduler: createFrameScheduler() };
    mountTwinTabs(root);
    const spatial = document.getElementById("lab-spatial-3d");
    if (spatial) {
        mountSpatial(spatial, runtime);
        spatial.dataset.labReady = "true";
    }
    observeLabs(root, deferred, runtime);
}
