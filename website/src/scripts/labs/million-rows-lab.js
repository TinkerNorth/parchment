// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { PRINTS, clamp } from "../../lib/lab.mjs";
import { createExtentSumTree } from "../../lib/modern-lab.mjs";

export default function mountMillionRows(section) {
    const viewport = section.querySelector("[data-million-viewport]");
    const jumpBtns = [...section.querySelectorAll("[data-million-jump]")];
    const jumpInput = section.querySelector("#million-jump-input");
    const goBtn = section.querySelector("[data-million-go]");
    const patchBtn = section.querySelector("[data-million-patch]");
    const metricRow = section.querySelector('[data-million-metric="row"]');
    const metricOffset = section.querySelector('[data-million-metric="offset"]');
    const metricDeltas = section.querySelector('[data-million-metric="deltas"]');
    const metricTime = section.querySelector('[data-million-metric="time"]');
    const statusEl = section.querySelector("[data-million-status]");

    if (!viewport) return;
    viewport.dataset.hydrated = "true";

    const POOL_SIZE = 12;
    const ROW_GAP = 6;
    const sumTree = createExtentSumTree(1_000_000, 5000, [64, 78, 96]);
    let virtualScrollPx = 0;
    let activeTargetIndex = 0;
    let patchCount = 0;
    let lastLookupMs = 0;
    let lastHops = 1;
    let viewportH = viewport.clientHeight || 304;

    // Build fixed 12-row recycled DOM pool from SSR rows
    const existingRows = [...viewport.querySelectorAll(".million-row")];
    const rowPool = [];
    for (let i = 0; i < POOL_SIZE; i++) {
        let rowEl = existingRows[i];
        if (!rowEl) {
            rowEl = document.createElement("div");
            rowEl.className = "million-row";
            rowEl.append(
                document.createElement("strong"),
                document.createElement("span"),
                document.createElement("small"),
            );
            viewport.append(rowEl);
        }
        rowPool.push({
            el: rowEl,
            strong: rowEl.querySelector("strong"),
            span: rowEl.querySelector("span"),
            small: rowEl.querySelector("small"),
        });
    }

    const ro = new ResizeObserver(() => {
        viewportH = viewport.clientHeight || viewportH;
        renderMillionRows();
    });
    ro.observe(viewport);

    function maxVirtualScroll() {
        return Math.max(0, sumTree.totalExtentPx() - viewportH);
    }

    function renderMillionRows() {
        const maxScroll = maxVirtualScroll();
        virtualScrollPx = clamp(virtualScrollPx, 0, maxScroll);

        const win = sumTree.visibleWindow(virtualScrollPx, viewportH, 2);
        const items = win.items.slice(0, POOL_SIZE);

        for (let i = 0; i < POOL_SIZE; i++) {
            const slot = rowPool[i];
            const item = items[i];
            if (!item) {
                slot.el.style.display = "none";
                continue;
            }
            const y = item.topPx - virtualScrollPx;
            const print = PRINTS[item.index % PRINTS.length];
            const isPatched = item.index === 499_999 && patchCount > 0;
            slot.el.style.display = "";
            slot.el.dataset.rowIndex = String(item.index);
            slot.el.dataset.target = String(item.index === activeTargetIndex);
            slot.el.dataset.patched = String(isPatched);
            slot.el.style.height = `${Math.max(36, item.heightPx - ROW_GAP)}px`;
            slot.el.style.transform = `translate3d(0px, ${(y + 6).toFixed(1)}px, 0px)`;
            slot.strong.textContent = `Row #${item.index.toLocaleString("en-US")}`;
            slot.span.textContent = `${print.title} · Sector ${item.sector + 1}${isPatched ? " (+patched)" : ""}`;
            slot.small.textContent = `y = ${item.topPx.toLocaleString("en-US")} px · h = ${item.heightPx} px`;
        }

        const headHit = sumTree.indexAtOffset(virtualScrollPx);
        const displayRow =
            activeTargetIndex >= win.firstIndex && activeTargetIndex <= win.lastIndex
                ? activeTargetIndex
                : Math.max(0, headHit.index);
        const offRes = sumTree.offsetOf(displayRow);

        for (const btn of jumpBtns) {
            btn.setAttribute(
                "aria-pressed",
                String(Number(btn.dataset.millionJump) === activeTargetIndex),
            );
        }
        if (jumpInput && document.activeElement !== jumpInput) {
            jumpInput.value = String(displayRow);
        }
        if (metricRow) {
            metricRow.textContent = `Row: #${displayRow.toLocaleString("en-US")} / 1,000,000 (${POOL_SIZE} / 1,000,000 DOM)`;
        }
        if (metricOffset) {
            metricOffset.textContent = `64-bit offset: ${offRes.offsetPx.toLocaleString("en-US")} px`;
        }
        if (metricDeltas) {
            metricDeltas.textContent = `Sparse deltas K: ${sumTree.residualCount}${patchCount > 0 ? ` (+${patchCount * 40} px at #499,999)` : ""}`;
        }
        if (metricTime) {
            const msLabel = lastLookupMs < 0.1 ? "< 0.1" : lastLookupMs.toFixed(2);
            metricTime.textContent = `Lookup: ${msLabel} ms · ${lastHops} B+ hops`;
        }
    }

    function jumpToRow(index) {
        const clamped = clamp(Math.trunc(Number(index) || 0), 0, sumTree.rowCount - 1);
        const t0 = performance.now();
        const res = sumTree.offsetOf(clamped);
        lastLookupMs = performance.now() - t0;
        lastHops = res.hops;
        activeTargetIndex = clamped;
        virtualScrollPx = clamp(res.offsetPx, 0, maxVirtualScroll());
        renderMillionRows();
        if (statusEl) {
            statusEl.textContent = `Jumped to row #${clamped.toLocaleString("en-US")} at y = ${res.offsetPx.toLocaleString("en-US")} px in ${res.hops} B+ tree hops (12 recycled DOM rows).`;
        }
    }

    for (const btn of jumpBtns) {
        btn.addEventListener("click", () => jumpToRow(Number(btn.dataset.millionJump)));
    }

    if (goBtn && jumpInput) {
        goBtn.addEventListener("click", () => jumpToRow(jumpInput.value));
        jumpInput.addEventListener("keydown", (event) => {
            if (event.key === "Enter") {
                event.preventDefault();
                jumpToRow(jumpInput.value);
            }
        });
    }

    if (patchBtn) {
        patchBtn.addEventListener("click", () => {
            const t0 = performance.now();
            sumTree.patchRowDelta(499_999, 40);
            patchCount += 1;
            const res = sumTree.offsetOf(activeTargetIndex);
            lastLookupMs = performance.now() - t0;
            lastHops = res.hops;
            if (activeTargetIndex > 499_999) {
                virtualScrollPx = clamp(res.offsetPx, 0, maxVirtualScroll());
            }
            renderMillionRows();
            if (statusEl) {
                statusEl.textContent = `Patched row #499,999 by +40 px (total +${patchCount * 40} px, K = ${sumTree.residualCount}). Downstream offsets updated in O(log K).`;
            }
        });
    }

    // Virtual wheel scrolling
    viewport.addEventListener(
        "wheel",
        (event) => {
            if (event.deltaY === 0) return;
            event.preventDefault();
            const t0 = performance.now();
            virtualScrollPx = clamp(virtualScrollPx + event.deltaY * 1.4, 0, maxVirtualScroll());
            const hit = sumTree.indexAtOffset(virtualScrollPx);
            lastLookupMs = performance.now() - t0;
            lastHops = hit.hops;
            activeTargetIndex = Math.max(0, hit.index);
            renderMillionRows();
        },
        { passive: false },
    );

    // Virtual vertical pointer drag
    let drag = null;
    viewport.addEventListener("pointerdown", (event) => {
        if (!event.isPrimary || event.button !== 0) return;
        drag = {
            id: event.pointerId,
            startY: event.clientY,
            startScroll: virtualScrollPx,
        };
        if (event.isTrusted) viewport.setPointerCapture(event.pointerId);
    });
    viewport.addEventListener("pointermove", (event) => {
        if (drag?.id !== event.pointerId) return;
        const dy = event.clientY - drag.startY;
        const t0 = performance.now();
        virtualScrollPx = clamp(drag.startScroll - dy * 2.2, 0, maxVirtualScroll());
        const hit = sumTree.indexAtOffset(virtualScrollPx);
        lastLookupMs = performance.now() - t0;
        lastHops = hit.hops;
        activeTargetIndex = Math.max(0, hit.index);
        renderMillionRows();
    });
    function endDrag(event) {
        if (drag?.id === event.pointerId) drag = null;
    }
    viewport.addEventListener("pointerup", endDrag);
    viewport.addEventListener("pointercancel", endDrag);
    viewport.addEventListener("lostpointercapture", endDrag);

    viewport.addEventListener("keydown", (event) => {
        if (event.altKey || event.ctrlKey || event.metaKey) return;
        if (event.key === "ArrowDown") {
            event.preventDefault();
            jumpToRow(activeTargetIndex + 1);
        } else if (event.key === "ArrowUp") {
            event.preventDefault();
            jumpToRow(activeTargetIndex - 1);
        } else if (event.key === "PageDown") {
            event.preventDefault();
            jumpToRow(activeTargetIndex + 5000);
        } else if (event.key === "PageUp") {
            event.preventDefault();
            jumpToRow(activeTargetIndex - 5000);
        } else if (event.key === "Home") {
            event.preventDefault();
            jumpToRow(0);
        } else if (event.key === "End") {
            event.preventDefault();
            jumpToRow(sumTree.rowCount - 1);
        }
    });

    renderMillionRows();
}
