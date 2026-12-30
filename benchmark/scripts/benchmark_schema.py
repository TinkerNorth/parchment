# SPDX-License-Identifier: Apache-2.0
# Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.
"""Shared field, workload and device checks for live captures and saved evidence."""

from fractions import Fraction
import math
import re

COVER = "spatial-3d-coverflow"
DECK = "card-deck-peel-undo"
CAROUSEL = "m3-carousel-centered-hero"
CORE = "compose-native-core-10k"
GALLERY = "masonry-justified-10k"
TV = "tv-10ft-dpad-traversal"

SCENARIOS = (COVER, DECK, CAROUSEL, CORE, GALLERY, TV)
PROFILES = {"touch": (COVER, DECK, CAROUSEL, CORE, GALLERY), "dpad": (CAROUSEL, TV)}
STANDALONES = {
    COVER: ("coverflow",), DECK: ("deck",), GALLERY: ("masonry", "justified"),
    TV: ("list", "grid", "carousel", "shelves"),
}
MIN_BLOCKS = 5
ITEM_COUNTS = {COVER: 120, DECK: 60, CAROUSEL: 60, CORE: 10_000, GALLERY: 11_000}


def arm_groups(scenario, engine, mode):
    """Yield a singleton for repeated measurements, or the ordered A and B variants."""
    require(mode in PROFILES and scenario in PROFILES[mode] and engine in ("views", "compose-native"),
            f"Unsupported trial {engine}/{scenario}/{mode}")
    if scenario == CORE:
        if engine == "compose-native":
            for arm in ("list", "grid", "pattern"):
                yield (arm, arm + "-tracked")
    elif scenario == CAROUSEL:
        device = "tv" if mode == "dpad" else "phone"
        if engine == "views":
            yield (device + "-outline", device + "-agsl")
        else:
            yield (device,)
    else:
        for arm in STANDALONES[scenario]:
            yield (arm,)


def require(condition, message):
    if not condition:
        raise ValueError(message)


def label(row, key):
    value = row.get(key)
    require(isinstance(value, str) and value.strip(), f"Missing or invalid {key}")
    return value


def number(row, key, *, integer=False, minimum=0):
    value = row.get(key)
    valid = type(value) is int or (not integer and type(value) is float)
    require(valid and minimum <= value < 2**63, f"Invalid {key} value {value!r}")
    return value


def android_configuration(row, schema):
    environment = label(row, "environment")
    require(environment in ("physical-hardware", "emulator"), "Android hardware or emulator required")
    refresh = number(row, "refreshRateHz", minimum=1)
    target = round(refresh)
    require(target in (60, 120) and row.get("requestedRefreshRateHz", target) == target,
            "Expected matched 60 Hz or 120 Hz display")
    if schema == 2:
        require(row.get("inputMode") in ("touch", "dpad") and type(row.get("lowRamTv")) is bool,
                "Missing Android input mode or low-RAM TV status")
        require(not row["lowRamTv"] or row["inputMode"] == "dpad", "TV status on a touch device")
        require(row["inputMode"] != "dpad" or target == 60, "TV requires 60 Hz")
    config = {
        "environment": environment, "deviceModel": label(row, "deviceModel"),
        "fingerprint": label(row, "fingerprint"), "targetSdk": number(row, "targetSdk", integer=True, minimum=1),
        "sdkInt": number(row, "sdkInt", integer=True, minimum=31),
        "refreshRateHz": round(refresh, 2), "animationScale": number(row, "animationScale"),
    }
    for key in ("inputMode", "motionMode"):
        if key in row:
            config[key] = label(row, key)
    for key in ("viewportWidthPx", "viewportHeightPx", "densityDpi"):
        if schema == 2 or key in row:
            config[key] = number(row, key, integer=True, minimum=1)
    config["lowRamTv"] = row.get("lowRamTv", False)
    require(type(config["lowRamTv"]) is bool, "Invalid lowRamTv status")
    return config


def expect_fields(row, **expected):
    for name, value in expected.items():
        actual = row.get(name)
        require(type(actual) is type(value) and actual == value,
                f"Expected {name}={value!r}, got {actual!r}")


def check_scroll_distance(row, *, fling):
    # Both drivers round the 18 dp step to the nearest pixel, with ties up.
    # ScrollTrial.drag allows each Compose step to differ by at most one pixel.
    dpi = number(row, "densityDpi", integer=True, minimum=1)
    step = (18 * dpi + 80) // 160
    frames = row["dragFrames" if fling else "scrollFrames"]
    tolerance = 1 if row["engine"] == "compose-native" else 0
    minimum = frames * (step - tolerance)
    distance = number(row, "scrollDistancePx", integer=True, minimum=1)
    if fling:
        require(distance > minimum, f"Expected scrollDistancePx > {minimum} after fling, got {distance}")
    else:
        maximum = frames * (step + tolerance)
        require(minimum <= distance <= maximum,
                f"Expected scrollDistancePx in [{minimum}, {maximum}] for drag, got {distance}")


def check_outcome(row):
    scenario, arm = row["scenario"], row["arm"]
    views = row["engine"] == "views"
    if scenario in (COVER, CAROUSEL):
        expect_fields(row, dragFrames=120 if scenario == COVER else 96, flingSettled=True)
        check_scroll_distance(row, fling=True)
        if scenario == COVER:
            expect_fields(row, topZMatchesCenter=True)
        else:
            expect_fields(row, symmetricPreviews=True)
            require(number(row, "focalErrorPx") <= 2, "Off-center hero")
            if views:
                agsl = arm.endswith("-agsl")
                expect_fields(row, agslMaskEnabled=agsl, agslMaskActive=agsl, shaderInstanceCount=int(agsl))
            else:
                expect_fields(row, heroExpanded=True)
    elif scenario == DECK:
        expect_fields(row, cycleCount=10, dismissCount=10, undoCount=10, dragFrames=380, topIndex=0)
        require(number(row, "residualOffsetPx") == 0, "Deck retained a swipe")
    elif scenario == TV:
        moves = 50 if views else 100
        expect_fields(row, repeatCount=100, focusMoves=moves, focusLossCount=0,
                      lastRepeatedIndex=moves * (3 if arm == "grid" else 1),
                      pageAdvanced=True, restoreCount=5 if arm == "shelves" else 0)
        require(number(row, "pivotErrorPx") <= 2, "TV focus missed its pivot")
        if row.get("arrVoteHz") is not None:
            vote = number(row, "arrVoteHz", minimum=-4)
            # The JSON writer can emit an Android float as its shortest decimal
            # or as the exact double conversion. Preserve the raw measurement.
            rounded_sixty = (60.0 + 2 ** -18, 60.000004)
            matched = vote in rounded_sixty and row.get("refreshRateHz") in rounded_sixty
            require(-4 < vote <= 60 or matched, "Unexpected TV frame rate vote")
    else:
        expect_fields(row, scrollFrames=180)
        check_scroll_distance(row, fling=False)
        if scenario == CORE:
            expect_fields(row, trackersAttached=arm.endswith("-tracked"), flingCount=3,
                          jumpCount=3, maxJumpFrames=1)
        else:
            expect_fields(row, itemCount=11000, reflowCount=2)
            number(row, "viewportWidthPx", integer=True, minimum=1080)
            require(number(row, "anchorDriftPx") <= 2, "Grid anchor drift")
            if views:
                expect_fields(row, unchangedTileLayouts=0)


def trial_metrics(row, schema):
    """Validate the measured quantities before aggregating a live or imported trial."""
    expect_fields(row, schemaVersion=schema, artifactTrack="candidate", scenarioValid=True,
                  warmup=False, invalidFrameReports=0, droppedFrames=0)
    require(re.fullmatch(r"[0-9a-f]{64}", label(row, "apkSha256")), "Invalid APK SHA-256")
    require(re.fullmatch(r"[A-Za-z0-9_.-]{1,80}", label(row, "trialId")), "Invalid trial ID")
    for key in ("thermalStatusBefore", "thermalStatusAfter"):
        require(row.get(key) in ("NONE", "LIGHT"), f"Unsafe {key}: {row.get(key)!r}")
    frames = number(row, "frameCount", integer=True, minimum=1)
    overruns = number(row, "overrunCount", integer=True)
    require(overruns <= frames, "Overruns exceed frame count")
    # Both ratios participate in exact ceiling checks before conversion for display.
    metrics = {"overrunCount": overruns, "overrunRatePct": Fraction(100 * overruns, frames),
               "pssKb": number(row, "pssKb", integer=True, minimum=1)}
    for name in ("totalMs", "gpuMs", "drawMs", "layoutMeasureMs"):
        percentiles = ("P50", "P95", "P99")
        if schema == 1 and name == "layoutMeasureMs" and "layoutMeasureMsP99" not in row:
            percentiles = ("P50", "P95")
        values = {name + key: number(row, name + key) for key in percentiles}
        require(list(values.values()) == sorted(values.values()), f"Invalid {name} percentiles")
        metrics.update(values)
    require(metrics["totalMsP50"] > 0, "No measured frame duration")
    if schema == 1:
        return metrics

    cold = number(row, "coldPssKb", integer=True, minimum=1)
    expect_fields(row, pssDeltaKb=metrics["pssKb"] - cold)
    allocated = number(row, "allocatedBytes", integer=True)
    require(math.isclose(number(row, "allocatedBytesPerFrame"), allocated / frames),
            "Inconsistent allocated bytes per frame")
    metrics.update(allocatedBytesPerFrame=Fraction(allocated, frames), coldPssKb=cold, pssDeltaKb=row["pssDeltaKb"])

    scenario = label(row, "scenario")
    engine, arm = label(row, "engine"), label(row, "arm")
    groups = arm_groups(scenario, engine, label(row, "inputMode"))
    require(any(arm in pair for pair in groups), f"Unsupported arm {engine}/{scenario}/{arm}")
    expect_fields(row, warmupFrames=18 if scenario == CAROUSEL else 20)
    if scenario != TV:
        expect_fields(row, itemCount=ITEM_COUNTS[scenario])
    if arm.endswith("-agsl"):
        number(row, "sdkInt", integer=True, minimum=33)
    if engine == "compose-native" and scenario in (COVER, DECK, CORE):
        expect_fields(row, recompositionCount=0)
    if row.get("saveLayerCount") is not None:
        expect_fields(row, saveLayerCount=0)
    check_outcome(row)
    if scenario in (COVER, CAROUSEL, CORE, GALLERY):
        metrics["scrollDistancePx"] = row["scrollDistancePx"]
    if scenario == CORE:
        events = number(row, "viewabilityEvents", integer=True)
        require((events > 0) == row["trackersAttached"], "Unexpected tracker activity")
    if scenario == DECK:
        require(math.isclose(number(row, "allocatedBytesPerCycle"), allocated / row["cycleCount"]),
                "Inconsistent deck allocations")
        metrics["allocatedBytesPerCycle"] = allocated / row["cycleCount"]
    if scenario == TV:
        metrics["beyondBoundsRemeasureCount"] = number(row, "beyondBoundsRemeasureCount", integer=True)
        metrics["keyEventToFocusSettleMsP50"] = number(row, "keyEventToFocusSettleMsP50")
        metrics["keyEventToFocusSettleMsP95"] = number(
            row, "keyEventToFocusSettleMsP95", minimum=metrics["keyEventToFocusSettleMsP50"])
    return metrics
