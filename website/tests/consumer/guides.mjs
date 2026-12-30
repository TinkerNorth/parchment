// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

import { execFileSync } from "node:child_process";
import { allPages } from "../../src/lib/content.mjs";
import {
    adpfArtifactId,
    artifactGroup,
    bridgeArtifactId,
    coreArtifactId,
    localVersion,
    nextRef,
    repo,
    stable,
} from "../../src/lib/paths.mjs";

const VALID_KINDS = new Set(["example", "fragment", "command", "declaration"]);
const ANDROID_NS = 'xmlns:android="http://schemas.android.com/apk/res/android"';

const example = (id, language) => ({ id, language, kind: "example" });
const fragment = (id, language = "java") => ({ id, language, kind: "fragment" });
const command = (id) => ({ id, language: "sh", kind: "command" });
const declaration = (id) => ({ id, language: "kotlin", kind: "declaration" });
const xml = (id) => example(id, "xml");

const sections = [fragment("sections"), fragment("isolated")];
const snap = fragment("snap", "xml");
const paging = fragment("paging", "xml");

const viewport = [fragment("viewport_kotlin", "kotlin"), fragment("viewport_java")];

export function viewportFixtures(ref) {
    // A dropped pair would otherwise look like the prose-only guide in 3.1.0.
    const usage = execFileSync("git", ["show", `${ref}:docs/USAGE.md`], { encoding: "utf8" });
    const sections = usage
        .split(/^## /m)
        .filter((part) => part.startsWith("Independent viewport observers\n"));
    if (sections.length !== 1) throw Error("Expected one viewport observer section at " + ref);
    return /^```/m.test(sections[0]) ? viewport : [];
}

const common = {
    "independent-viewport-observers": [],
    adaptive: [xml("adaptive")],
    "paired-parallax": [xml("pair"), fragment("presentation"), fragment("scene_map")],
    "androidx-foreground": [fragment("recycler_pair")],
    xml: [xml("horizontal")],
    sizing: [fragment("sizing", "xml")],
    dividers: [xml("divider")],
    java: [fragment("list"), fragment("tiles")],
    "restarting-a-mosaic-at-chapter-boundaries": [fragment("chapters")],
    "masonry-photo-grids": [xml("masonry"), fragment("ratio")],
    "justified-photo-rows": [xml("justified")],
    "masked-photo-carousels": [xml("carousel")],
    "different-layouts-in-one-collection": [fragment("layouts")],
    "pin-a-section-heading": [fragment("pin")],
    "give-a-chapter-a-header-footer-and-background": [fragment("decoration")],
    "remember-an-independently-scrolling-shelf": [
        fragment("bind_shelf"),
        fragment("restore_shelf"),
    ],
    "scrolling-programmatically": [fragment("reveal")],
    "pixel-movement-and-exact-offsets": [fragment("smooth")],
    "scrub-to-a-named-chapter": [fragment("scrub")],
    "seeking-an-item-by-id": [fragment("seek")],
    "scroll-listener": [fragment("listener")],
    snapping: [fragment("alignment"), fragment("circular", "xml"), snap],
    "paging-through-adapter-cells": [paging],
    "loading-an-empty-result-and-retry": [fragment("drag")],
    "update-data": [fragment("tail"), ...sections],
    "xml-attributes": [xml("threshold"), fragment("spans")],
    "serving-sample-artwork-over-usb": [command("server"), command("usb")],
    compose: [fragment("composable", "kotlin"), command("compose_test")],
    testing: [declaration("espresso"), fragment("native_action"), fragment("pattern_action")],
};

const cases = {
    stable: {
        ...common,
        start: [
            declaration("repositories"),
            declaration("core"),
            xml("coast"),
            example("kotlin_activity", "kotlin"),
            example("java_activity", "java"),
        ],
        grid: [
            xml("place"),
            xml("coast_grid"),
            fragment("fixed_kotlin", "kotlin"),
            fragment("fixed_java"),
            xml("coast_pattern"),
            fragment("pattern_kotlin", "kotlin"),
            fragment("pattern_java"),
        ],
        bridge: [
            declaration("bridge"),
            xml("gallery"),
            example("kotlin_setup", "kotlin"),
            example("java_setup", "java"),
            fragment("placeholder"),
        ],
        adapters: [
            fragment("tasks", "kotlin"),
            fragment("editable", "kotlin"),
            fragment("snapshot", "kotlin"),
        ],
    },
    next: {
        ...common,
        "masked-photo-carousels": [xml("carousel"), fragment("carousel_autoplay")],
        "spatial-3d-motion-and-card-transforms": [fragment("spatial_motion")],
        "interactive-card-decks": [fragment("card_deck")],
        "crop-parallax-and-depth-backdrops": [fragment("crop_parallax")],
        "foldable-hinges-and-multi-pane-grids": [fragment("fold_hinge")],
        "android-tv-google-tv-and-10-foot-ui": [fragment("tv_ten_foot")],
        "collapsible-accordion-sections": [fragment("accordion")],
        "collapsing-headers-and-chrome": [fragment("collapsing_chrome")],
        "haptic-detents": [fragment("haptic_detents")],
        "check-multiple-rows": [fragment("drag_range_select")],
        "pinch-to-zoom-grid-columns": [fragment("pinch_zoom")],
        "zero-jump-prepend-anchoring": [fragment("prepend_anchor")],
        "active-playback-focus": [fragment("playback_focus")],
        compose: [
            command("verify_companions"),
            command("compose_showcase"),
            command("carousel_host"),
            command("scrolled_masonry"),
            command("mosaic_schedule"),
            ...common.compose,
        ],
        "compose-native": [
            command("compose_native_assemble"),
            example("compose_native_pattern", "kotlin"),
            example("compose_native_rows", "kotlin"),
            example("compose_native_chapters", "kotlin"),
            example("compose_native_tv", "kotlin"),
            command("verify_compose_native"),
            command("compose_native_metrics"),
        ],
        coroutines: [
            command("coroutines_assemble"),
            example("coroutines_viewport", "kotlin"),
            example("coroutines_lifecycle", "kotlin"),
            example("coroutines_scroll", "kotlin"),
            example("coroutines_adapter", "kotlin"),
            example("coroutines_working_range", "kotlin"),
            example("coroutines_playback", "kotlin"),
        ],
        start: [
            command("checkout"),
            command("stage"),
            declaration("repositories"),
            declaration("core"),
            command("jetpack_stage"),
        ],
        grid: [
            xml("place"),
            xml("coast_grid"),
            example("next_grid_kotlin", "kotlin"),
            example("next_grid_java", "java"),
            xml("coast_pattern"),
            example("next_pattern_kotlin", "kotlin"),
            example("next_pattern_java", "java"),
        ],
        "spatial-3d": [
            xml("tutorial_spatial_xml"),
            fragment("tutorial_spatial_views_presets"),
            fragment("tutorial_spatial_views_custom"),
            fragment("tutorial_spatial_compose", "kotlin"),
        ],
        "card-deck": [
            xml("tutorial_deck_xml"),
            fragment("tutorial_deck_views_controller"),
            fragment("tutorial_deck_views_state"),
            fragment("tutorial_deck_compose", "kotlin"),
        ],
        "m3-carousel": [
            xml("tutorial_carousel_xml"),
            fragment("tutorial_carousel_views"),
            fragment("tutorial_carousel_compose", "kotlin"),
        ],
        "android-tv": [
            xml("tutorial_tv_manifest"),
            xml("tutorial_tv_rail_xml"),
            fragment("tutorial_tv_views_browse"),
            fragment("tutorial_tv_compose_browse", "kotlin"),
            fragment("tutorial_tv_compose_spatial_deck_carousel", "kotlin"),
        ],
        "compose-native-start": [
            fragment("tutorial_compose_native_list", "kotlin"),
            fragment("tutorial_compose_native_grid", "kotlin"),
            fragment("tutorial_compose_native_spatial", "kotlin"),
            command("tutorial_compose_native_showcase"),
        ],
        bridge: [fragment("manager"), fragment("placeholder")],
    },
};

export const meta = {
    repo,
    artifacts: {
        group: artifactGroup,
        core: coreArtifactId,
        bridge: bridgeArtifactId,
        adpf: adpfArtifactId,
    },
    stable: { ref: stable, version: stable },
    next: { ref: nextRef, version: localVersion },
};

function checkKindInvariants(id, path, index, kind, block) {
    if (!VALID_KINDS.has(kind)) {
        throw Error("Unknown kind " + kind + " for " + id + " at /" + path);
    }
    if (kind === "command" && block.language !== "sh") {
        throw Error("Command block " + id + " at /" + path + " must use sh");
    }
    if (kind === "declaration" && block.language !== "kotlin") {
        throw Error("Declaration block " + id + " at /" + path + " must use kotlin");
    }
    if (block.language === "xml") {
        const hasAndroidNs = block.source.includes(ANDROID_NS);
        if (kind === "example" && !hasAndroidNs) {
            throw Error(
                "XML example " +
                    id +
                    " at /" +
                    path +
                    " block " +
                    (index + 1) +
                    " must declare xmlns:android",
            );
        }
        if (kind === "fragment" && hasAndroidNs) {
            throw Error(
                "XML fragment " +
                    id +
                    " at /" +
                    path +
                    " block " +
                    (index + 1) +
                    " is standalone and must be kind example",
            );
        }
    }
}

export function classify(guidePages) {
    const inventory = { stable: {}, next: {} };
    for (const [track, routes] of Object.entries(cases)) {
        const pending = new Set(Object.keys(routes));
        for (const page of guidePages.filter((page) => page.next === (track === "next"))) {
            const fixtures =
                page.id === "independent-viewport-observers"
                    ? viewportFixtures(page.ref)
                    : (routes[page.id] ?? []);
            if (page.snippets.length !== fixtures.length) {
                throw Error(
                    "Update example coverage for /" +
                        page.path +
                        " (expected " +
                        fixtures.length +
                        ", found " +
                        page.snippets.length +
                        ")",
                );
            }
            pending.delete(page.id);
            fixtures.forEach(({ id, language, kind }, index) => {
                const block = page.snippets[index];
                if (
                    block.language !== language ||
                    !block.source ||
                    Object.hasOwn(inventory[track], id)
                ) {
                    throw Error("Check " + id + " at /" + page.path + " block " + (index + 1));
                }
                checkKindInvariants(id, page.path, index, kind, block);
                inventory[track][id] = { path: page.path, kind, ...block };
            });
        }
        if (pending.size) {
            throw Error("Missing guides in " + track + " · " + [...pending].join(", "));
        }
    }
    return inventory;
}

export const guides = allPages().filter((page) => page.kind === "guides" && page.id);
if (import.meta.main) {
    process.stdout.write(JSON.stringify({ meta, ...classify(guides) }));
}
