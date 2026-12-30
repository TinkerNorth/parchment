// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { announce } from "../announce.js";

const CODE_TRACK_STORAGE_KEY = "parchment:code-track";

export default function mountTwinTabs(root) {
    const twinContainers = [...root.querySelectorAll("[data-twin-tabs]")];
    if (!twinContainers.length) return;
    let activeTrack = "views";
    try {
        const saved = localStorage.getItem(CODE_TRACK_STORAGE_KEY);
        if (saved === "views" || saved === "compose") {
            activeTrack = saved;
        }
    } catch {}

    const hydratedTabs = twinContainers.map((container) => {
        container.dataset.hydrated = "true";
        const tablist = container.querySelector("[data-twin-tablist]");
        if (tablist) tablist.hidden = false;
        const viewsTab = container.querySelector('[data-twin-tab="views"]');
        const composeTab = container.querySelector('[data-twin-tab="compose"]');
        const viewsPanel = container.querySelector('[data-twin-panel="views"]');
        const composePanel = container.querySelector('[data-twin-panel="compose"]');
        if (viewsPanel && viewsTab) {
            viewsPanel.setAttribute("role", "tabpanel");
            viewsPanel.setAttribute("aria-labelledby", viewsTab.id);
        }
        if (composePanel && composeTab) {
            composePanel.setAttribute("role", "tabpanel");
            composePanel.setAttribute("aria-labelledby", composeTab.id);
        }
        return { container, tablist, viewsTab, composeTab, viewsPanel, composePanel };
    });

    function applyTwinTrack(nextTrack, { persist = true, focusEntry = null, notify = false } = {}) {
        activeTrack = nextTrack === "compose" ? "compose" : "views";
        if (persist) {
            try {
                localStorage.setItem(CODE_TRACK_STORAGE_KEY, activeTrack);
            } catch {}
        }
        for (const entry of hydratedTabs) {
            const isCompose = activeTrack === "compose";
            if (entry.viewsTab) {
                entry.viewsTab.setAttribute("aria-selected", String(!isCompose));
                entry.viewsTab.tabIndex = isCompose ? -1 : 0;
            }
            if (entry.composeTab) {
                entry.composeTab.setAttribute("aria-selected", String(isCompose));
                entry.composeTab.tabIndex = isCompose ? 0 : -1;
            }
            if (entry.viewsPanel) {
                entry.viewsPanel.hidden = isCompose;
                entry.viewsPanel.inert = isCompose;
            }
            if (entry.composePanel) {
                entry.composePanel.hidden = !isCompose;
                entry.composePanel.inert = !isCompose;
            }
        }
        if (focusEntry) {
            const targetTab =
                activeTrack === "compose" ? focusEntry.composeTab : focusEntry.viewsTab;
            targetTab?.focus();
        }
        if (notify) {
            announce(
                activeTrack === "compose"
                    ? "Code tabs switched to Jetpack Compose"
                    : "Code tabs switched to Views / XML",
            );
        }
    }

    for (const entry of hydratedTabs) {
        const tabs = [entry.viewsTab, entry.composeTab].filter(Boolean);
        for (const tab of tabs) {
            tab.addEventListener("click", () => {
                applyTwinTrack(tab.dataset.twinTab, { notify: true });
            });
            tab.addEventListener("keydown", (event) => {
                if (event.altKey || event.ctrlKey || event.metaKey) return;
                if (event.key === "ArrowRight" || event.key === "ArrowLeft") {
                    event.preventDefault();
                    const next = activeTrack === "views" ? "compose" : "views";
                    applyTwinTrack(next, { focusEntry: entry, notify: true });
                } else if (event.key === "Home") {
                    event.preventDefault();
                    applyTwinTrack("views", { focusEntry: entry, notify: true });
                } else if (event.key === "End") {
                    event.preventDefault();
                    applyTwinTrack("compose", { focusEntry: entry, notify: true });
                }
            });
        }
    }

    applyTwinTrack(activeTrack, { persist: false });
}
