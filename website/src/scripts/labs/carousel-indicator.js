// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { computeIndicatorDrawModel, INDICATOR_STYLE_META } from "../../lib/carousel-math.mjs";
import { clamp } from "../../lib/lab.mjs";

function parseColorRgb(colorStr, fallback) {
    const raw = (colorStr || "").trim();
    if (/^#[0-9a-f]{6}$/i.test(raw)) {
        return [
            parseInt(raw.slice(1, 3), 16),
            parseInt(raw.slice(3, 5), 16),
            parseInt(raw.slice(5, 7), 16),
        ];
    }
    if (/^#[0-9a-f]{3}$/i.test(raw)) {
        return [
            parseInt(raw[1] + raw[1], 16),
            parseInt(raw[2] + raw[2], 16),
            parseInt(raw[3] + raw[3], 16),
        ];
    }
    const rgbMatch = raw.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)/i);
    if (rgbMatch) {
        return [Number(rgbMatch[1]), Number(rgbMatch[2]), Number(rgbMatch[3])];
    }
    return fallback;
}

function mixRgb(a, b, t, alpha = 1) {
    const k = clamp(t, 0, 1);
    const r = Math.round(a[0] + (b[0] - a[0]) * k);
    const g = Math.round(a[1] + (b[1] - a[1]) * k);
    const bl = Math.round(a[2] + (b[2] - a[2]) * k);
    return alpha >= 0.999
        ? `rgb(${r}, ${g}, ${bl})`
        : `rgba(${r}, ${g}, ${bl}, ${alpha.toFixed(3)})`;
}

function drawRoundedRect(ctx, x, y, w, h, radius) {
    const r = Math.max(0, Math.min(radius, w * 0.5, h * 0.5));
    ctx.beginPath();
    if (typeof ctx.roundRect === "function") {
        ctx.roundRect(x, y, w, h, r);
    } else {
        ctx.moveTo(x + r, y);
        ctx.lineTo(x + w - r, y);
        ctx.quadraticCurveTo(x + w, y, x + w, y + r);
        ctx.lineTo(x + w, y + h - r);
        ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
        ctx.lineTo(x + r, y + h);
        ctx.quadraticCurveTo(x, y + h, x, y + h - r);
        ctx.lineTo(x, y + r);
        ctx.quadraticCurveTo(x, y, x + r, y);
        ctx.closePath();
    }
    ctx.fill();
}

export function createIndicator(section, indicatorCanvas, readState) {
    const bar = indicatorCanvas.parentElement;
    let indicatorAvailW = bar.clientWidth || 320;
    const sizeObserver = new ResizeObserver(() => {
        indicatorAvailW = bar.clientWidth || indicatorAvailW;
        drawIndicator();
    });
    sizeObserver.observe(bar);

    // Cache resolved indicator theme colors (no getComputedStyle inside rAF!)
    let activeRgb = [145, 212, 189];
    let inactiveRgb = [183, 210, 204];
    function refreshThemeColors() {
        const cs = getComputedStyle(section);
        activeRgb = parseColorRgb(cs.getPropertyValue("--overlay-accent"), [145, 212, 189]);
        inactiveRgb = parseColorRgb(cs.getPropertyValue("--stage-muted"), [183, 210, 204]);
    }
    refreshThemeColors();
    const themeObserver = new MutationObserver(() => {
        refreshThemeColors();
        drawIndicator();
    });
    themeObserver.observe(document.documentElement, {
        attributes: true,
        attributeFilter: ["class"],
    });

    function drawIndicator() {
        const ctx = indicatorCanvas.getContext("2d");
        if (!ctx) return 0;

        const { ind, indicatorStyle, segmentProgress, circular } = readState();
        const maxBarW = Math.max(160, Math.min(indicatorAvailW, 420));
        const segWidth = indicatorStyle === "segmented" ? Math.min(maxBarW, 340) : 0;
        const model = computeIndicatorDrawModel({
            style: indicatorStyle,
            pageCount: ind.pageCount,
            currentPage: ind.currentPage,
            pageOffsetFraction: ind.pageOffsetFraction,
            segmentProgress,
            circular,
            maxVisibleDots: 7,
            dotDiameterPx: 8,
            dotSpacingPx: 8,
            pillWidthMultiplier: 2.6,
            totalWidthPx: segWidth,
        });

        const cssH = 28;
        const cssW = Math.max(
            160,
            Math.min(maxBarW, Math.ceil(Math.max(model.totalWidthPx + 16, 200))),
        );
        const dpr = Math.min(3, window.devicePixelRatio || 1);
        const targetW = Math.round(cssW * dpr);
        const targetH = Math.round(cssH * dpr);
        if (indicatorCanvas.width !== targetW || indicatorCanvas.height !== targetH) {
            indicatorCanvas.width = targetW;
            indicatorCanvas.height = targetH;
            indicatorCanvas.style.width = `${cssW}px`;
            indicatorCanvas.style.height = `${cssH}px`;
        }

        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
        ctx.clearRect(0, 0, cssW, cssH);

        if (model.pageCount === 0) return 0;

        const availDrawW = Math.max(24, cssW - 16);
        const scaleX = model.totalWidthPx > availDrawW ? availDrawW / model.totalWidthPx : 1;
        const offsetX = (cssW - model.totalWidthPx * scaleX) * 0.5;
        const cy = cssH * 0.5;
        const r = 4 * Math.min(1, Math.max(0.55, scaleX));
        const inactiveFill = mixRgb(inactiveRgb, inactiveRgb, 0, 0.36);
        const activeFill = mixRgb(activeRgb, activeRgb, 1, 1);

        ctx.save();
        ctx.translate(offsetX, 0);

        if (model.style === "worm") {
            ctx.fillStyle = inactiveFill;
            for (const d of model.dots) {
                ctx.beginPath();
                ctx.arc(d.cx * scaleX, cy, Math.max(1.5, d.radius * scaleX), 0, Math.PI * 2);
                ctx.fill();
            }
            ctx.fillStyle = activeFill;
            if (model.worm?.splitWrap) {
                for (const c of model.worm.circles) {
                    ctx.beginPath();
                    ctx.arc(c.cx * scaleX, cy, Math.max(1, c.radius * scaleX), 0, Math.PI * 2);
                    ctx.fill();
                }
            } else if (model.worm) {
                const x = model.worm.startPx * scaleX;
                const w = Math.max(r * 2, model.worm.widthPx * scaleX);
                drawRoundedRect(ctx, x, cy - r, w, r * 2, r);
            }
        } else if (model.style === "pill") {
            for (const p of model.pills) {
                ctx.fillStyle = mixRgb(
                    inactiveRgb,
                    activeRgb,
                    p.colorMix,
                    0.36 + 0.64 * p.colorMix,
                );
                drawRoundedRect(
                    ctx,
                    p.x * scaleX,
                    cy - r,
                    Math.max(2, p.widthPx * scaleX),
                    r * 2,
                    r,
                );
            }
        } else if (model.style === "dots") {
            for (const d of model.dots) {
                ctx.fillStyle = mixRgb(
                    inactiveRgb,
                    activeRgb,
                    d.colorMix,
                    0.38 + 0.62 * d.colorMix,
                );
                ctx.beginPath();
                ctx.arc(d.cx * scaleX, cy, Math.max(1.2, d.radius * scaleX), 0, Math.PI * 2);
                ctx.fill();
            }
        } else if (model.style === "segmented") {
            const barH = 5;
            for (const seg of model.segments) {
                const sx = seg.x * scaleX;
                const sw = Math.max(1.5, seg.widthPx * scaleX);
                ctx.fillStyle = inactiveFill;
                drawRoundedRect(ctx, sx, cy - barH * 0.5, sw, barH, barH * 0.5);
                if (seg.fillWidthPx > 0.25) {
                    ctx.fillStyle = activeFill;
                    drawRoundedRect(
                        ctx,
                        sx,
                        cy - barH * 0.5,
                        Math.max(2, seg.fillWidthPx * scaleX),
                        barH,
                        barH * 0.5,
                    );
                }
            }
        }

        ctx.restore();

        indicatorCanvas.setAttribute(
            "aria-label",
            `Carousel page ${ind.currentPage + 1} of ${ind.pageCount}, ${INDICATOR_STYLE_META[indicatorStyle].label} style`,
        );
        return model.drawnCount;
    }
    return drawIndicator;
}
