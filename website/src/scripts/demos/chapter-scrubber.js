// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { artwork } from "../../lib/artwork.mjs";
import { AUTUMN_INSERT_PRINT, CHAPTERS, clamp } from "../../lib/lab.mjs";

export function mountChapterScrubber() {
    const chapterViewport = document.querySelector("#chapter-viewport");
    if (!chapterViewport) return;

    const railButtonsWrap = document.querySelector("#chapter-rail-buttons");
    const chapterRange = document.querySelector("#chapter-range");
    const activeOut = document.querySelector("#scrubber-active-chapter");
    const jumpOut = document.querySelector("#scrubber-jump-status");
    const overlayOut = document.querySelector("#scrubber-overlay");
    const insertAutumnBtn = document.querySelector("#chapter-insert-autumn");
    const jump401Btn = document.querySelector("#chapter-jump-401");
    const jump301Btn = document.querySelector("#chapter-jump-301");
    const resetBtn = document.querySelector("#chapter-reset");

    let chaptersState = CHAPTERS.map((c) => ({
        ...c,
        items: c.items.map((item) => ({ ...item })),
    }));
    let activeChapterIndex = 0;
    let highlightedStableId = 101;
    let autumnInserted = false;
    let scrollGuardGen = 0;

    function computeChapterStarts() {
        let offset = 0;
        return chaptersState.map((chapter) => {
            const start = offset;
            offset += chapter.items.length;
            return { ...chapter, firstPosition: start };
        });
    }

    function updateActiveChapterDisplay() {
        const starts = computeChapterStarts();
        const current = starts[activeChapterIndex] || starts[0];
        railButtonsWrap.querySelectorAll("button").forEach((btn, i) => {
            if (i === activeChapterIndex) btn.setAttribute("aria-current", "true");
            else btn.removeAttribute("aria-current");
        });
        chapterRange.value = String(activeChapterIndex);
        chapterRange.setAttribute(
            "aria-valuetext",
            `${current.name}, starts at position ${current.firstPosition}`,
        );
        activeOut.textContent = `Active chapter: ${current.name} (key ${current.key} · pos ${current.firstPosition})`;
        if (overlayOut) {
            overlayOut.textContent = starts
                .map((c) => `${c.name}:pos ${c.firstPosition}`)
                .join(" · ");
        }
    }

    function renderChapters() {
        const starts = computeChapterStarts();
        chapterViewport.replaceChildren();

        let globalPos = 0;
        starts.forEach((chapter, cIdx) => {
            const group = document.createElement("section");
            group.className = "chapter-group";
            group.dataset.chapterKey = String(chapter.key);
            group.dataset.chapterIndex = String(cIdx);

            const heading = document.createElement("h3");
            const nameSpan = document.createElement("span");
            nameSpan.textContent = chapter.name;
            const posSpan = document.createElement("span");
            posSpan.textContent = `starts pos ${chapter.firstPosition}`;
            heading.append(nameSpan, posSpan);
            group.append(heading);

            for (const item of chapter.items) {
                const pos = globalPos++;
                const row = document.createElement("div");
                row.className = "chapter-item";
                row.dataset.stableId = String(item.stableId);
                row.dataset.pos = String(pos);
                row.dataset.chapterIndex = String(cIdx);
                row.dataset.highlighted = String(item.stableId === highlightedStableId);

                const img = document.createElement("img");
                img.loading = "lazy";
                Object.assign(img, artwork(item.print, "adaptive"));
                img.alt = "";
                const body = document.createElement("div");
                const title = document.createElement("strong");
                title.textContent = item.title;
                const meta = document.createElement("small");
                meta.textContent = `pos ${pos} · stableId ${item.stableId} · ${item.note}`;
                body.append(title, meta);
                row.append(img, body);
                group.append(row);
            }
            chapterViewport.append(group);
        });

        railButtonsWrap.replaceChildren();
        starts.forEach((chapter, cIdx) => {
            const btn = document.createElement("button");
            btn.type = "button";
            btn.dataset.chapterKey = String(chapter.key);
            if (cIdx === activeChapterIndex) btn.setAttribute("aria-current", "true");
            const label = document.createElement("span");
            label.textContent = chapter.name;
            const pos = document.createElement("small");
            pos.textContent = `#${chapter.firstPosition}`;
            btn.append(label, pos);
            btn.onclick = () => scrubToChapter(cIdx);
            railButtonsWrap.append(btn);
        });

        insertAutumnBtn.disabled = autumnInserted;
        updateActiveChapterDisplay();
    }

    function scrollProgrammatically(top) {
        const gen = ++scrollGuardGen;
        chapterViewport.scrollTo({ top, behavior: "auto" });
        requestAnimationFrame(() => {
            requestAnimationFrame(() => {
                if (gen === scrollGuardGen) scrollGuardGen = 0;
            });
        });
    }

    function scrollElementToReadingLine(el, fraction = 0.25) {
        const targetTop = Math.max(
            0,
            el.offsetTop - Math.round(chapterViewport.clientHeight * fraction),
        );
        scrollProgrammatically(targetTop);
    }

    function scrubToChapter(cIdx) {
        activeChapterIndex = clamp(cIdx, 0, chaptersState.length - 1);
        const starts = computeChapterStarts();
        const chapter = starts[activeChapterIndex];
        const firstItem = chapter.items[0];
        highlightedStableId = firstItem.stableId;
        renderChapters();
        const group = chapterViewport.querySelector(`[data-chapter-index="${activeChapterIndex}"]`);
        if (group) scrollElementToReadingLine(group, 0);
        jumpOut.textContent = `scrubToKey(${chapter.key}) → ${chapter.name} (pos ${chapter.firstPosition} · ${firstItem.title})`;
    }

    function jumpToStableId(stableId) {
        const starts = computeChapterStarts();
        let foundPos = -1;
        let foundChapterIdx = 0;
        let foundItem = null;
        let cursor = 0;
        for (let c = 0; c < starts.length; c++) {
            for (const item of starts[c].items) {
                if (item.stableId === stableId) {
                    foundPos = cursor;
                    foundChapterIdx = c;
                    foundItem = item;
                }
                cursor++;
            }
        }
        if (!foundItem) return;
        activeChapterIndex = foundChapterIdx;
        highlightedStableId = stableId;
        renderChapters();
        const el = chapterViewport.querySelector(`[data-stable-id="${stableId}"]`);
        if (el) scrollElementToReadingLine(el, 0.25);
        jumpOut.textContent = `smoothScrollToItemId(${stableId}, SnapAlignment(0.25, 0)) → ${foundItem.title} at pos ${foundPos} (${starts[foundChapterIdx].name})`;
    }

    chapterRange.oninput = () => scrubToChapter(Number(chapterRange.value));

    chapterViewport.onscroll = () => {
        if (scrollGuardGen !== 0) return;
        const groups = [...chapterViewport.querySelectorAll(".chapter-group")];
        if (!groups.length) return;
        const atBottom =
            chapterViewport.scrollTop + chapterViewport.clientHeight >=
            chapterViewport.scrollHeight - 2;
        let best = 0;
        if (atBottom) {
            best = groups.length - 1;
        } else {
            const readingLine =
                chapterViewport.scrollTop + Math.round(chapterViewport.clientHeight * 0.25);
            for (let i = 0; i < groups.length; i++) {
                if (groups[i].offsetTop <= readingLine) best = i;
            }
        }
        if (best !== activeChapterIndex) {
            activeChapterIndex = best;
            updateActiveChapterDisplay();
        }
    };

    insertAutumnBtn.onclick = () => {
        if (autumnInserted) return;
        autumnInserted = true;
        chaptersState[2].items.push({ ...AUTUMN_INSERT_PRINT });
        renderChapters();
        jumpOut.textContent =
            "Inserted Autumn Squall (ID 399) into Autumn · Winter now starts at pos 10 (Spruce Reach ID 401 shifted 9 → 10).";
    };

    jump401Btn.onclick = () => jumpToStableId(401);
    jump301Btn.onclick = () => jumpToStableId(301);

    resetBtn.onclick = () => {
        chaptersState = CHAPTERS.map((c) => ({
            ...c,
            items: c.items.map((item) => ({ ...item })),
        }));
        autumnInserted = false;
        activeChapterIndex = 0;
        highlightedStableId = 101;
        renderChapters();
        scrollProgrammatically(0);
        jumpOut.textContent =
            "Reset chapters to 12 prints across Spring, Summer, Autumn, and Winter.";
    };

    renderChapters();
    jumpOut.textContent = "Ready · Scrub a chapter or jump directly by stable ID.";
}
