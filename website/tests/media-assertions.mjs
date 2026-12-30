// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { expect } from "@playwright/test";

// Install page.clock before navigation. The player decides whether to schedule
// autoplay on intersection, resize and visibility changes. A paused snapshot
// taken before its 180 ms debounce expires would miss an unwanted start.
export async function expectPlaybackDeferred(video) {
    await video.evaluate(async (element) => {
        await document.fonts.ready;
        await new Promise((resolve) => {
            const observer = new IntersectionObserver(() => {
                observer.disconnect();
                resolve();
            });
            observer.observe(element);
        });
    });
    await video.page().clock.runFor(1000);
    await expect(video).toHaveJSProperty("paused", true);
}

export async function expectPlaybackAdvances(video) {
    const position = await video.evaluate((element) => element.currentTime);
    await expect
        .poll(() => video.evaluate((element) => element.currentTime))
        .toBeGreaterThan(position);
    await expect(video).toHaveJSProperty("paused", false);
}
