// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

/**
 * Pure 1:1 math port of Parchment's run-length compressed B+ ExtentSumTree
 * (`listview/ExtentSumTree.java`) backed by BigInt prefix sums and sparse
 * residual row deltas. Zero DOM dependencies.
 */

import { clamp } from "../math-utils.mjs";

const SUMTREE_MAX_ENTRIES = 32;
const SUMTREE_APPEND_LEFT_SPLIT = 24;

function createRunLeaf() {
    return {
        isLeaf: true,
        lengths: [],
        steps: [],
        rowCount: 0,
        runCount: 0,
        sum: 0n,
    };
}

function refreshRunLeaf(leaf) {
    let rows = 0;
    let sum = 0n;
    for (let i = 0; i < leaf.lengths.length; i++) {
        rows += leaf.lengths[i];
        sum += BigInt(leaf.lengths[i]) * leaf.steps[i];
    }
    leaf.rowCount = rows;
    leaf.runCount = leaf.lengths.length;
    leaf.sum = sum;
}

function createRunInternal() {
    return {
        isLeaf: false,
        childCounts: [],
        childSums: [],
        children: [],
        rowCount: 0,
        runCount: 0,
        sum: 0n,
    };
}

function refreshRunInternal(internal) {
    let rows = 0;
    let runs = 0;
    let sum = 0n;
    internal.childCounts.length = internal.children.length;
    internal.childSums.length = internal.children.length;
    for (let i = 0; i < internal.children.length; i++) {
        const child = internal.children[i];
        internal.childCounts[i] = child.rowCount;
        internal.childSums[i] = child.sum;
        rows += child.rowCount;
        runs += child.runCount;
        sum += child.sum;
    }
    internal.rowCount = rows;
    internal.runCount = runs;
    internal.sum = sum;
}

function appendToRightEdge(node, length, stepBig, runSum) {
    if (node.isLeaf) {
        const last = node.lengths.length - 1;
        if (last >= 0 && node.steps[last] === stepBig) {
            node.lengths[last] += length;
            node.rowCount += length;
            node.sum += runSum;
            return null;
        }
        if (node.lengths.length < SUMTREE_MAX_ENTRIES) {
            node.lengths.push(length);
            node.steps.push(stepBig);
            node.rowCount += length;
            node.runCount += 1;
            node.sum += runSum;
            return null;
        }
        const right = createRunLeaf();
        right.lengths = node.lengths.slice(SUMTREE_APPEND_LEFT_SPLIT);
        right.steps = node.steps.slice(SUMTREE_APPEND_LEFT_SPLIT);
        right.lengths.push(length);
        right.steps.push(stepBig);
        node.lengths.length = SUMTREE_APPEND_LEFT_SPLIT;
        node.steps.length = SUMTREE_APPEND_LEFT_SPLIT;
        refreshRunLeaf(node);
        refreshRunLeaf(right);
        return right;
    }

    const last = node.children.length - 1;
    const child = node.children[last];
    const prevRuns = child.runCount;
    const overflow = appendToRightEdge(child, length, stepBig, runSum);
    if (overflow === null) {
        node.childCounts[last] = child.rowCount;
        node.childSums[last] = child.sum;
        node.rowCount += length;
        node.runCount += child.runCount - prevRuns;
        node.sum += runSum;
        return null;
    }
    if (node.children.length < SUMTREE_MAX_ENTRIES) {
        node.children.push(overflow);
        refreshRunInternal(node);
        return null;
    }
    const right = createRunInternal();
    right.children = node.children.slice(SUMTREE_APPEND_LEFT_SPLIT);
    right.children.push(overflow);
    node.children.length = SUMTREE_APPEND_LEFT_SPLIT;
    refreshRunInternal(node);
    refreshRunInternal(right);
    return right;
}

/**
 * Creates a run-length compressed B+ ExtentSumTree backed by BigInt prefix sums
 * and a sparse residual delta Map<index, deltaPx>.
 */
export function createExtentSumTree(
    rowCount = 1_000_000,
    sectorRows = 5000,
    sectorHeights = [64, 78, 96],
) {
    const totalRows = Math.max(0, Math.trunc(rowCount));
    const safeSectorRows = Math.max(1, Math.trunc(sectorRows));
    const heights =
        Array.isArray(sectorHeights) && sectorHeights.length > 0
            ? sectorHeights.map((h) => Math.max(1, Math.trunc(h)))
            : [64, 78, 96];

    let root = null;
    let height = 0;

    function appendRun(length, stepPx) {
        if (length <= 0 || stepPx <= 0) {
            return;
        }
        const stepBig = BigInt(stepPx);
        const runSum = BigInt(length) * stepBig;
        if (root === null) {
            const leaf = createRunLeaf();
            leaf.lengths.push(length);
            leaf.steps.push(stepBig);
            leaf.rowCount = length;
            leaf.runCount = 1;
            leaf.sum = runSum;
            root = leaf;
            height = 0;
            return;
        }
        const overflow = appendToRightEdge(root, length, stepBig, runSum);
        if (overflow !== null) {
            const newRoot = createRunInternal();
            newRoot.children.push(root, overflow);
            refreshRunInternal(newRoot);
            root = newRoot;
            height += 1;
        }
    }

    let built = 0;
    let sectorIndex = 0;
    while (built < totalRows) {
        const len = Math.min(safeSectorRows, totalRows - built);
        const h = heights[sectorIndex % heights.length];
        appendRun(len, h);
        built += len;
        sectorIndex += 1;
    }

    // Sparse residual deltas: Map<rowIndex, deltaPx (integer)>
    const residuals = new Map();
    let totalResidualDelta = 0n;
    let sortedKeys = [];
    let prefixDeltas = []; // prefixDeltas[i] = sum of deltas for sortedKeys[0..i-1] (BigInt)
    let residualCacheDirty = false;

    function ensureResidualCache() {
        if (!residualCacheDirty) {
            return;
        }
        sortedKeys = Array.from(residuals.keys()).sort((a, b) => a - b);
        prefixDeltas = new Array(sortedKeys.length + 1);
        prefixDeltas[0] = 0n;
        for (let i = 0; i < sortedKeys.length; i++) {
            prefixDeltas[i + 1] = prefixDeltas[i] + BigInt(residuals.get(sortedKeys[i]));
        }
        residualCacheDirty = false;
    }

    function residualPrefixBefore(index) {
        if (residuals.size === 0 || index <= 0) {
            return 0n;
        }
        ensureResidualCache();
        // Lower bound: count of sortedKeys < index
        let lo = 0;
        let hi = sortedKeys.length;
        while (lo < hi) {
            const mid = (lo + hi) >>> 1;
            if (sortedKeys[mid] < index) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return prefixDeltas[lo];
    }

    function baseStepAt(index) {
        if (root === null || index < 0 || index >= totalRows) {
            return 0;
        }
        let remaining = index;
        let node = root;
        while (!node.isLeaf) {
            for (let i = 0; i < node.children.length; i++) {
                const childRows = node.childCounts[i];
                if (remaining < childRows) {
                    node = node.children[i];
                    break;
                }
                remaining -= childRows;
            }
        }
        for (let i = 0; i < node.lengths.length; i++) {
            const runLen = node.lengths[i];
            if (remaining < runLen) {
                return Number(node.steps[i]);
            }
            remaining -= runLen;
        }
        return 0;
    }

    function baseOffsetWithHops(index) {
        if (root === null || index <= 0) {
            return { offset: 0n, hops: root === null ? 0 : 1 };
        }
        if (index >= totalRows) {
            return { offset: root.sum, hops: 1 };
        }
        let remaining = index;
        let offset = 0n;
        let hops = 1;
        let node = root;
        while (!node.isLeaf) {
            for (let i = 0; i < node.children.length; i++) {
                const childRows = node.childCounts[i];
                if (remaining < childRows) {
                    node = node.children[i];
                    hops += 1;
                    break;
                }
                remaining -= childRows;
                offset += node.childSums[i];
            }
        }
        for (let i = 0; i < node.lengths.length; i++) {
            const runLen = node.lengths[i];
            const step = node.steps[i];
            if (remaining < runLen) {
                return { offset: offset + BigInt(remaining) * step, hops };
            }
            remaining -= runLen;
            offset += BigInt(runLen) * step;
        }
        return { offset, hops };
    }

    function baseFindAtOffset(targetBig) {
        if (root === null || totalRows === 0) {
            return { index: -1, itemOffset: 0n, hops: 0 };
        }
        if (targetBig <= 0n) {
            return { index: 0, itemOffset: 0n, hops: 1 };
        }
        if (targetBig >= root.sum) {
            const last = totalRows - 1;
            const lastStep = BigInt(baseStepAt(last));
            return { index: last, itemOffset: lastStep, hops: 1 };
        }
        let remaining = targetBig;
        let cell = 0;
        let hops = 1;
        let node = root;
        while (!node.isLeaf) {
            for (let i = 0; i < node.children.length; i++) {
                const childSum = node.childSums[i];
                if (remaining < childSum) {
                    node = node.children[i];
                    hops += 1;
                    break;
                }
                remaining -= childSum;
                cell += node.childCounts[i];
            }
        }
        for (let i = 0; i < node.lengths.length; i++) {
            const runLen = node.lengths[i];
            const step = node.steps[i];
            const runSum = BigInt(runLen) * step;
            if (remaining < runSum) {
                const offsetInRun = remaining / step;
                const itemOffset = remaining - offsetInRun * step;
                return { index: cell + Number(offsetInRun), itemOffset, hops };
            }
            remaining -= runSum;
            cell += runLen;
        }
        return { index: totalRows - 1, itemOffset: 0n, hops };
    }

    function rowHeight(index) {
        const idx = Math.trunc(index);
        if (idx < 0 || idx >= totalRows) {
            return 0;
        }
        return baseStepAt(idx) + (residuals.get(idx) ?? 0);
    }

    function offsetOfBig(index) {
        const idx = Math.max(0, Math.min(totalRows, Math.trunc(index)));
        const base = baseOffsetWithHops(idx);
        return {
            offset: base.offset + residualPrefixBefore(idx),
            hops: base.hops,
        };
    }

    function offsetOf(index) {
        const idx = Math.max(0, Math.min(totalRows, Math.trunc(index)));
        const res = offsetOfBig(idx);
        return {
            offsetPx: Number(res.offset),
            hops: res.hops,
            runCount: root === null ? 0 : root.runCount,
        };
    }

    function totalExtentBig() {
        return (root === null ? 0n : root.sum) + totalResidualDelta;
    }

    function totalExtentPx() {
        return Number(totalExtentBig());
    }

    function indexAtOffset(offsetPx) {
        const runCount = root === null ? 0 : root.runCount;
        if (root === null || totalRows === 0) {
            return { index: -1, itemOffsetPx: 0, hops: 0, runCount: 0 };
        }
        const safeOffset = Number.isFinite(offsetPx) ? Math.floor(offsetPx) : 0;
        if (safeOffset <= 0) {
            return { index: 0, itemOffsetPx: 0, hops: 1, runCount };
        }
        const target = BigInt(safeOffset);
        const total = totalExtentBig();
        if (target >= total) {
            const last = totalRows - 1;
            const lastOff = offsetOfBig(last);
            return {
                index: last,
                itemOffsetPx: Number(total - lastOff.offset),
                hops: lastOff.hops,
                runCount,
            };
        }

        if (residuals.size === 0) {
            const hit = baseFindAtOffset(target);
            return {
                index: hit.index,
                itemOffsetPx: Number(hit.itemOffset),
                hops: hit.hops,
                runCount,
            };
        }

        // Exact O(log K + log R) search partitioning around sparse residual keys
        ensureResidualCache();
        let lo = 0;
        let hi = sortedKeys.length;
        let totalHops = 0;
        while (lo < hi) {
            const mid = (lo + hi) >>> 1;
            const key = sortedKeys[mid];
            const base = baseOffsetWithHops(key);
            totalHops = Math.max(totalHops, base.hops);
            const startEff = base.offset + prefixDeltas[mid];
            const hEff = BigInt(baseStepAt(key) + residuals.get(key));
            if (target < startEff) {
                hi = mid;
            } else if (target >= startEff + hEff) {
                lo = mid + 1;
            } else {
                return {
                    index: key,
                    itemOffsetPx: Number(target - startEff),
                    hops: Math.max(1, totalHops),
                    runCount,
                };
            }
        }
        // `target` falls strictly between sortedKeys[lo - 1] and sortedKeys[lo]
        // where cumulative residual delta is prefixDeltas[lo]
        const baseTarget = target - prefixDeltas[lo];
        const hit = baseFindAtOffset(baseTarget);
        return {
            index: hit.index,
            itemOffsetPx: Number(hit.itemOffset),
            hops: Math.max(totalHops, hit.hops),
            runCount,
        };
    }

    function patchRowDelta(index, deltaPx) {
        const idx = Math.trunc(index);
        if (idx < 0 || idx >= totalRows || !Number.isFinite(deltaPx)) {
            return { deltaApplied: 0, residualCount: residuals.size };
        }
        const rawDelta = Math.trunc(deltaPx);
        if (rawDelta === 0) {
            return { deltaApplied: 0, residualCount: residuals.size };
        }
        const curH = rowHeight(idx);
        const applied = Math.max(1 - curH, rawDelta);
        if (applied === 0) {
            return { deltaApplied: 0, residualCount: residuals.size };
        }
        const nextResidual = (residuals.get(idx) ?? 0) + applied;
        if (nextResidual === 0) {
            residuals.delete(idx);
        } else {
            residuals.set(idx, nextResidual);
        }
        totalResidualDelta += BigInt(applied);
        residualCacheDirty = true;
        return { deltaApplied: applied, residualCount: residuals.size };
    }

    function visibleWindow(scrollOffsetPx, viewportHeightPx, overscan = 2) {
        if (totalRows === 0 || !Number.isFinite(viewportHeightPx) || viewportHeightPx <= 0) {
            return { firstIndex: -1, lastIndex: -1, items: [] };
        }
        const total = totalExtentPx();
        if (total <= 0) {
            return { firstIndex: -1, lastIndex: -1, items: [] };
        }
        const clampedScroll = clamp(
            Number.isFinite(scrollOffsetPx) ? scrollOffsetPx : 0,
            0,
            Math.max(0, total - 1),
        );
        const startHit = indexAtOffset(clampedScroll);
        const endScroll = Math.min(total - 1, clampedScroll + viewportHeightPx - 1);
        const endHit = indexAtOffset(Math.max(clampedScroll, endScroll));
        const safeOverscan = Math.max(0, Math.trunc(overscan));
        const firstIndex = Math.max(0, startHit.index - safeOverscan);
        const lastIndex = Math.min(totalRows - 1, endHit.index + safeOverscan);

        const items = [];
        let topPx = offsetOf(firstIndex).offsetPx;
        for (let i = firstIndex; i <= lastIndex; i++) {
            const heightPx = rowHeight(i);
            items.push({
                index: i,
                topPx,
                heightPx,
                sector: Math.floor(i / safeSectorRows),
            });
            topPx += heightPx;
        }
        return { firstIndex, lastIndex, items };
    }

    return {
        rowCount: totalRows,
        sectorRows: safeSectorRows,
        sectorHeights: heights,
        get runCount() {
            return root === null ? 0 : root.runCount;
        },
        get treeHeight() {
            return height;
        },
        get residualCount() {
            return residuals.size;
        },
        rowHeight,
        offsetOf,
        indexAtOffset,
        patchRowDelta,
        totalExtentPx,
        visibleWindow,
    };
}
