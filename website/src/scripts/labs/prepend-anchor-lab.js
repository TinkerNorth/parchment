// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { PRINTS } from "../../lib/lab.mjs";
import { createPrependState, prependItems } from "../../lib/modern-lab.mjs";

export default function mountPrependAnchor(section, { reducedMotionCtrl }) {
    const viewport = section.querySelector("[data-prepend-viewport]");
    const pill = section.querySelector("[data-prepend-pill]");
    const policyBtns = [...section.querySelectorAll("[data-prepend-policy]")];
    const addBtn = section.querySelector("[data-prepend-add]");
    const midBtn = section.querySelector("[data-prepend-scroll-mid]");
    const resetBtn = section.querySelector("[data-prepend-reset]");
    const metricPolicy = section.querySelector('[data-prepend-metric="policy"]');
    const metricAnchor = section.querySelector('[data-prepend-metric="anchor"]');
    const metricTotal = section.querySelector('[data-prepend-metric="total"]');
    const statusEl = section.querySelector("[data-prepend-status]");

    if (!viewport) return;
    const initialItems = [...viewport.querySelectorAll(".prepend-row")].map((row) => ({
        id: Number(row.dataset.dispatchId),
        title: row.querySelector("strong")?.textContent || "",
        detail: row.querySelector("small")?.textContent || "",
        isNew: false,
    }));

    let policy = "maintain";
    let nextDispatchNum = initialItems.length + 1;
    let lastDriftPx = 0;
    let prependState = createPrependState(initialItems, {
        scrollTopPx: 0,
        defaultItemHeightPx: 54,
        spacingPx: 7,
    });

    function buildRowNode(item) {
        const div = document.createElement("div");
        div.className = "prepend-row";
        div.dataset.dispatchId = String(item.id);
        if (item.isNew) div.dataset.new = "true";
        const strong = document.createElement("strong");
        strong.textContent = item.title;
        const small = document.createElement("small");
        small.textContent = item.detail;
        div.append(strong, small);
        return div;
    }

    function findTopVisibleRow() {
        const rows = viewport.querySelectorAll(".prepend-row");
        const topEdge = viewport.scrollTop + 4;
        for (const row of rows) {
            if (row.offsetTop + row.offsetHeight > topEdge) {
                return row;
            }
        }
        return rows[0] || null;
    }

    function syncPrependMetrics() {
        const topRow = findTopVisibleRow();
        const topId = topRow?.dataset.dispatchId || "1";
        for (const btn of policyBtns) {
            btn.setAttribute("aria-pressed", String(btn.dataset.prependPolicy === policy));
        }
        if (metricPolicy) {
            metricPolicy.textContent = `Policy: ${policy === "maintain" ? "MAINTAIN_VIEWPORT_ANCHOR" : "PIN_TOP_IF_AT_TOP"}`;
        }
        if (metricAnchor) {
            metricAnchor.textContent = `Top visible: Dispatch #${topId} · Δ jump: ${lastDriftPx} px`;
        }
        if (metricTotal) {
            metricTotal.textContent = `Total dispatches: ${prependState.items.length}`;
        }
        if (pill) {
            pill.hidden = !prependState.showPill || prependState.newAboveCount <= 0;
            pill.textContent = `↑ ${prependState.newAboveCount} new`;
        }
    }

    for (const btn of policyBtns) {
        btn.addEventListener("click", () => {
            policy = btn.dataset.prependPolicy;
            lastDriftPx = 0;
            syncPrependMetrics();
            if (statusEl) {
                statusEl.textContent = `Prepend policy switched to ${policy === "maintain" ? "MAINTAIN_VIEWPORT_ANCHOR" : "PIN_TOP_IF_AT_TOP"}.`;
            }
        });
    }

    if (addBtn) {
        addBtn.addEventListener("click", () => {
            const anchorRow = findTopVisibleRow();
            const beforeOffset = anchorRow ? anchorRow.offsetTop - viewport.scrollTop : 0;
            const rowH = anchorRow?.offsetHeight || 54;
            prependState.defaultItemHeightPx = rowH;
            prependState.spacingPx = 7;
            prependState.scrollTopPx = viewport.scrollTop;

            const incoming = Array.from({ length: 5 }, () => {
                const num = nextDispatchNum++;
                const p = PRINTS[(num - 1) % PRINTS.length];
                return {
                    id: num,
                    title: `New Dispatch #${num} · ${p.title}`,
                    detail: `Live coastal report · ${p.subtitle}`,
                    isNew: true,
                    heightPx: rowH,
                };
            });

            const wasAtTop = viewport.scrollTop <= 0;
            prependState = prependItems(prependState, incoming, policy);

            const frag = document.createDocumentFragment();
            for (const item of incoming) {
                frag.append(buildRowNode(item));
            }
            viewport.prepend(frag);

            if (policy === "pinTop" && wasAtTop) {
                viewport.scrollTop = 0;
                lastDriftPx = Math.round(prependState.anchorDriftPx);
            } else if (anchorRow) {
                viewport.scrollTop = Math.max(0, anchorRow.offsetTop - beforeOffset);
                const afterOffset = anchorRow.offsetTop - viewport.scrollTop;
                lastDriftPx = Math.round(afterOffset - beforeOffset);
                if (Math.abs(lastDriftPx) <= 1) lastDriftPx = 0;
            } else {
                viewport.scrollTop = prependState.scrollTopPx;
                lastDriftPx = Math.round(prependState.anchorDriftPx);
            }

            prependState.scrollTopPx = viewport.scrollTop;
            syncPrependMetrics();
            if (statusEl) {
                statusEl.textContent =
                    lastDriftPx === 0
                        ? `Prepended 5 dispatches with 0 px viewport drift (${prependState.newAboveCount} new above).`
                        : `Prepended 5 dispatches at top (PIN_TOP_IF_AT_TOP shifted previous row by ${lastDriftPx} px).`;
            }
        });
    }

    if (midBtn) {
        midBtn.addEventListener("click", () => {
            const target =
                viewport.querySelector('[data-dispatch-id="10"]') ||
                viewport.querySelectorAll(".prepend-row")[9];
            if (target) {
                viewport.scrollTop = Math.max(0, target.offsetTop - 10);
                prependState.scrollTopPx = viewport.scrollTop;
                lastDriftPx = 0;
                syncPrependMetrics();
                if (statusEl) {
                    statusEl.textContent =
                        "Scrolled to Dispatch #10. Now click +5 new dispatches to test zero-jump anchoring.";
                }
            }
        });
    }

    if (resetBtn) {
        resetBtn.addEventListener("click", () => {
            nextDispatchNum = initialItems.length + 1;
            lastDriftPx = 0;
            prependState = createPrependState(initialItems, {
                scrollTopPx: 0,
                defaultItemHeightPx: 54,
                spacingPx: 7,
            });
            viewport.replaceChildren(...initialItems.map(buildRowNode));
            viewport.scrollTop = 0;
            syncPrependMetrics();
            if (statusEl) {
                statusEl.textContent = "Feed reset to initial 18 coastal dispatches.";
            }
        });
    }

    if (pill) {
        pill.addEventListener("click", () => {
            viewport.scrollTo({
                top: 0,
                behavior: reducedMotionCtrl.isReduced() ? "auto" : "smooth",
            });
            prependState.newAboveCount = 0;
            prependState.showPill = false;
            lastDriftPx = 0;
            syncPrependMetrics();
            if (statusEl) {
                statusEl.textContent = "Jumped to top of feed to inspect newest dispatches.";
            }
        });
    }

    viewport.addEventListener(
        "scroll",
        () => {
            prependState.scrollTopPx = viewport.scrollTop;
            if (viewport.scrollTop <= 8 && prependState.newAboveCount > 0) {
                prependState.newAboveCount = 0;
                prependState.showPill = false;
            }
            syncPrependMetrics();
        },
        { passive: true },
    );

    syncPrependMetrics();
}
