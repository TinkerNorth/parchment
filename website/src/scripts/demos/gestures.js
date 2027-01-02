// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { artwork } from "../../lib/artwork.mjs";
import {
    PRINTS,
    clamp,
    removeItemWithSnapshot,
    reorderItem,
    restoreRemovedItem,
} from "../../lib/lab.mjs";

export function mountGestures() {
    const gestureList = document.querySelector("#gesture-list");
    if (!gestureList) return;

    const undoBar = document.querySelector("#gesture-undo-bar");
    const undoText = document.querySelector("#gesture-undo-text");
    const undoBtn = document.querySelector("#gesture-undo-btn");
    const liveOut = document.querySelector("#gesture-live");
    const logOut = document.querySelector("#gesture-log");
    const resetBtn = document.querySelector("#gesture-reset");

    let items = PRINTS.slice(0, 5).map((p) => ({ ...p }));
    let lastRemoved = null;
    let lastCallback = "Idle · Ready for drag, Alt+Arrow reorder, or swipe dismiss";

    function setLive(message) {
        liveOut.textContent = message;
    }

    function renderGestureList(focusSelector = null) {
        gestureList.replaceChildren();
        items.forEach((item, index) => {
            const li = document.createElement("li");
            li.className = "gesture-row";
            li.dataset.itemId = String(item.stableId);
            li.dataset.index = String(index);

            const grip = document.createElement("button");
            grip.type = "button";
            grip.className = "row-grip";
            grip.setAttribute(
                "aria-label",
                `Drag ${item.title} to reorder, position ${index + 1} of ${items.length}. Press Alt with Up or Down arrows to move.`,
            );
            grip.textContent = "⋮⋮";

            const thumb = document.createElement("img");
            thumb.className = "gesture-thumb";
            thumb.loading = "lazy";
            Object.assign(thumb, artwork(item.print, "adaptive"));
            thumb.alt = "";

            const info = document.createElement("div");
            info.className = "gesture-info";
            const title = document.createElement("strong");
            title.textContent = item.title;
            const meta = document.createElement("small");
            meta.textContent = `pos ${index} · stableId ${item.stableId}`;
            info.append(title, meta);

            const actions = document.createElement("div");
            actions.className = "gesture-actions";

            const upBtn = document.createElement("button");
            upBtn.type = "button";
            upBtn.className = "lab-btn";
            upBtn.dataset.move = "-1";
            upBtn.disabled = index === 0;
            upBtn.setAttribute("aria-label", `Move up: ${item.title}`);
            upBtn.textContent = "Move up";

            const downBtn = document.createElement("button");
            downBtn.type = "button";
            downBtn.className = "lab-btn";
            downBtn.dataset.move = "1";
            downBtn.disabled = index === items.length - 1;
            downBtn.setAttribute("aria-label", `Move down: ${item.title}`);
            downBtn.textContent = "Move down";

            const dismissBtn = document.createElement("button");
            dismissBtn.type = "button";
            dismissBtn.className = "lab-btn gesture-dismiss";
            dismissBtn.dataset.dismiss = "true";
            dismissBtn.setAttribute("aria-label", `Archive ${item.title}`);
            dismissBtn.textContent = "Archive";

            actions.append(upBtn, downBtn, dismissBtn);
            li.append(grip, thumb, info, actions);

            upBtn.onclick = () =>
                moveRow(index, index - 1, `li[data-item-id="${item.stableId}"] [data-move="-1"]`);
            downBtn.onclick = () =>
                moveRow(index, index + 1, `li[data-item-id="${item.stableId}"] [data-move="1"]`);
            dismissBtn.onclick = () => dismissRow(index);

            li.onkeydown = (event) => {
                if (event.altKey && event.key === "ArrowUp" && index > 0) {
                    event.preventDefault();
                    moveRow(index, index - 1, `li[data-item-id="${item.stableId}"] .row-grip`);
                } else if (event.altKey && event.key === "ArrowDown" && index < items.length - 1) {
                    event.preventDefault();
                    moveRow(index, index + 1, `li[data-item-id="${item.stableId}"] .row-grip`);
                }
            };

            // Pointer drag on grip handle -> reorder with onDrawDropTarget edge indicator
            grip.onpointerdown = (event) => {
                if (!event.isPrimary || event.button !== 0) return;
                event.stopPropagation();
                const startY = event.clientY;
                let targetIndex = index;
                li.classList.add("is-dragging");
                grip.setPointerCapture(event.pointerId);

                grip.onpointermove = (moveEv) => {
                    const dy = moveEv.clientY - startY;
                    li.style.transform = `translateY(${dy}px)`;
                    const rows = [...gestureList.querySelectorAll(".gesture-row")];
                    rows.forEach((r) => r.classList.remove("drop-before", "drop-after"));
                    targetIndex = index;
                    for (let r = 0; r < rows.length; r++) {
                        if (r === index) continue;
                        const rect = rows[r].getBoundingClientRect();
                        if (moveEv.clientY >= rect.top && moveEv.clientY <= rect.bottom) {
                            targetIndex = r;
                            rows[r].classList.add(r < index ? "drop-before" : "drop-after");
                            break;
                        }
                    }
                };
                const finishDrag = (commit) => {
                    grip.onpointermove = null;
                    grip.onpointerup = null;
                    grip.onpointercancel = null;
                    li.classList.remove("is-dragging");
                    li.style.transform = "";
                    gestureList
                        .querySelectorAll(".gesture-row")
                        .forEach((r) => r.classList.remove("drop-before", "drop-after"));
                    if (commit && targetIndex !== index) {
                        moveRow(
                            index,
                            targetIndex,
                            `li[data-item-id="${item.stableId}"] .row-grip`,
                        );
                    }
                };
                grip.onpointerup = () => finishDrag(true);
                grip.onpointercancel = () => finishDrag(false);
            };

            // Horizontal pointer swipe on row -> dismiss past 35% width
            li.onpointerdown = (event) => {
                if (!event.isPrimary || event.button !== 0) return;
                if (event.target.closest("button")) return;
                const startX = event.clientX;
                const startY = event.clientY;
                let swiping = false;
                li.setPointerCapture(event.pointerId);
                li.onpointermove = (moveEv) => {
                    const dx = moveEv.clientX - startX;
                    const dy = moveEv.clientY - startY;
                    if (!swiping && Math.abs(dx) > 10 && Math.abs(dx) > Math.abs(dy)) {
                        swiping = true;
                    }
                    if (swiping) {
                        li.style.transform = `translateX(${clamp(dx, -220, 220)}px)`;
                    }
                };
                const finishSwipe = (upEv) => {
                    li.onpointermove = null;
                    li.onpointerup = null;
                    li.onpointercancel = null;
                    const dx = upEv ? upEv.clientX - startX : 0;
                    li.style.transform = "";
                    if (swiping && Math.abs(dx) >= li.clientWidth * 0.35) {
                        dismissRow(index, dx < 0 ? "FOCUS_LEFT" : "FOCUS_RIGHT");
                    }
                };
                li.onpointerup = finishSwipe;
                li.onpointercancel = () => finishSwipe(null);
            };

            gestureList.append(li);
        });

        if (lastRemoved) {
            undoBar.hidden = false;
            undoText.textContent = `Archived ${lastRemoved.item.title} from position ${lastRemoved.index + 1}.`;
        } else {
            undoBar.hidden = true;
        }
        logOut.textContent = lastCallback;

        if (focusSelector) {
            const target =
                gestureList.querySelector(focusSelector) || gestureList.querySelector(".row-grip");
            if (target && !target.disabled) target.focus();
            else if (target?.closest("li")) {
                target.closest("li").querySelector(".row-grip")?.focus();
            }
        }
    }

    function moveRow(from, to, focusSelector) {
        if (from === to || to < 0 || to >= items.length) return;
        const moved = items[from];
        items = reorderItem(items, from, to);
        lastCallback = `onMove(${from}, ${to}) → notifyItemRangeMoved(${from}, ${to}, 1)`;
        renderGestureList(focusSelector);
        setLive(`Moved ${moved.title} to position ${to + 1} of ${items.length}.`);
    }

    function dismissRow(index, direction = "FOCUS_LEFT") {
        const { items: nextItems, removed } = removeItemWithSnapshot(items, index);
        if (!removed) return;
        items = nextItems;
        lastRemoved = removed;
        lastCallback = `onSwipe(${index}, ${direction}) → notifyItemRangeRemoved(${index}, 1)`;
        renderGestureList();
        setLive(
            `Archived ${removed.item.title} from position ${removed.index + 1}. Undo available.`,
        );
        undoBtn.focus();
    }

    undoBtn.onclick = () => {
        if (!lastRemoved) return;
        const snapshot = lastRemoved;
        const { items: restored, index } = restoreRemovedItem(items, snapshot);
        items = restored;
        lastRemoved = null;
        lastCallback = `Undo → notifyItemRangeInserted(${index}, 1) (restored stableId ${snapshot.item.stableId})`;
        renderGestureList(`li[data-item-id="${snapshot.item.stableId}"] .row-grip`);
        setLive(`Restored ${snapshot.item.title} to position ${index + 1} of ${items.length}.`);
    };

    resetBtn.onclick = () => {
        items = PRINTS.slice(0, 5).map((p) => ({ ...p }));
        lastRemoved = null;
        lastCallback = "Reset list · 5 coastal prints in original order";
        renderGestureList();
        setLive("Reset list to original 5 prints.");
    };

    renderGestureList();
}
