// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.benchmark;

import java.util.Objects;

final class ReleaseSuiteConfig {
    static final int DEFAULT_CACHE_SIZE = 2;
    static final int DEFAULT_PREFETCH_COUNT = 1;
    static final float DEFAULT_FONT_SCALE = 1.0f;

    enum Workload {
        DRAG_REVERSAL("drag-reversal"),
        FLING_SNAP("fling-snap"),
        EDGE_STRETCH("edge-stretch"),
        PAGED_RELEASE("paged-release"),
        PARALLAX_CONTINUOUS("parallax-continuous"),
        SCENE_HANDOFF("scene-handoff"),
        RESIZE_LANE_BOUNDARY("resize-lane-boundary"),
        STICKY_HEADERS_MUTATION("sticky-headers-mutation"),
        NESTED_CAROUSELS("nested-carousels"),
        VARIABLE_HEIGHT_JUMP("variable-height-jump");

        private final String mId;

        Workload(final String id) {
            mId = id;
        }

        String id() {
            return mId;
        }

        static Workload fromId(final String id) {
            for (final Workload candidate : values()) {
                if (candidate.mId.equals(id)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Unknown suite workload: " + id);
        }
    }

    enum Engine {
        PARCHMENT("parchment"),
        RECYCLER("recycler");

        private final String mId;

        Engine(final String id) {
            mId = id;
        }

        String id() {
            return mId;
        }

        static Engine fromId(final String id) {
            for (final Engine candidate : values()) {
                if (candidate.mId.equals(id)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Unknown suite engine: " + id);
        }
    }

    enum ContentProfile {
        FIXED("fixed"),
        VARIABLE_TEXT("variable-text");

        private final String mId;

        ContentProfile(final String id) {
            mId = id;
        }

        String id() {
            return mId;
        }

        static ContentProfile fromId(final String id) {
            if (id == null || id.isEmpty()) {
                return FIXED;
            }
            for (final ContentProfile candidate : values()) {
                if (candidate.mId.equals(id)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Unknown content profile: " + id);
        }
    }

    enum Direction {
        LTR("ltr"),
        RTL("rtl");

        private final String mId;

        Direction(final String id) {
            mId = id;
        }

        String id() {
            return mId;
        }

        static Direction fromId(final String id) {
            if (id == null || id.isEmpty()) {
                return LTR;
            }
            for (final Direction candidate : values()) {
                if (candidate.mId.equals(id)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Unknown layout direction: " + id);
        }
    }

    enum RunKind {
        COLD("cold"),
        WARM("warm");

        private final String mId;

        RunKind(final String id) {
            mId = id;
        }

        String id() {
            return mId;
        }

        static RunKind fromId(final String id) {
            if (id == null || id.isEmpty()) {
                return WARM;
            }
            for (final RunKind candidate : values()) {
                if (candidate.mId.equals(id)) {
                    return candidate;
                }
            }
            throw new IllegalArgumentException("Unknown run kind: " + id);
        }
    }

    final Workload mWorkload;
    final Engine mEngine;
    final ContentProfile mContentProfile;
    final Direction mDirection;
    final float mFontScale;
    final RunKind mRunKind;
    final int mIteration;
    final int mOrderIndex;
    final int mCacheSize;
    final int mPrefetchCount;
    final String mMotionMode;

    private ReleaseSuiteConfig(final Builder builder) {
        mWorkload = Objects.requireNonNull(builder.mWorkload, "workload");
        mEngine = Objects.requireNonNull(builder.mEngine, "engine");
        mContentProfile = builder.mContentProfile;
        mDirection = builder.mDirection;
        mFontScale = builder.mFontScale;
        mRunKind = builder.mRunKind;
        mIteration = builder.mIteration;
        mOrderIndex = builder.mOrderIndex;
        mCacheSize = builder.mCacheSize;
        mPrefetchCount = builder.mPrefetchCount;
        mMotionMode = builder.mMotionMode;
    }

    String artifactTrack() {
        if (mEngine == Engine.RECYCLER) {
            return "recycler-control";
        }
        return ReleaseSuiteCompat.ARTIFACT_TRACK;
    }

    static Builder builder(final Workload workload, final Engine engine) {
        return new Builder(workload, engine);
    }

    static final class Builder {
        private final Workload mWorkload;
        private final Engine mEngine;
        private ContentProfile mContentProfile = ContentProfile.FIXED;
        private Direction mDirection = Direction.LTR;
        private float mFontScale = DEFAULT_FONT_SCALE;
        private RunKind mRunKind = RunKind.WARM;
        private int mIteration;
        private int mOrderIndex;
        private int mCacheSize = DEFAULT_CACHE_SIZE;
        private int mPrefetchCount = DEFAULT_PREFETCH_COUNT;
        private String mMotionMode = "host-jvm-deterministic";

        private Builder(final Workload workload, final Engine engine) {
            mWorkload = workload;
            mEngine = engine;
        }

        Builder contentProfile(final ContentProfile profile) {
            mContentProfile = Objects.requireNonNull(profile, "profile");
            return this;
        }

        Builder direction(final Direction direction) {
            mDirection = Objects.requireNonNull(direction, "direction");
            return this;
        }

        Builder fontScale(final float fontScale) {
            if (fontScale <= 0f) {
                throw new IllegalArgumentException("fontScale must be positive: " + fontScale);
            }
            mFontScale = fontScale;
            return this;
        }

        Builder runKind(final RunKind runKind) {
            mRunKind = Objects.requireNonNull(runKind, "runKind");
            return this;
        }

        Builder iteration(final int iteration) {
            mIteration = iteration;
            return this;
        }

        Builder orderIndex(final int orderIndex) {
            mOrderIndex = orderIndex;
            return this;
        }

        Builder cacheSize(final int cacheSize) {
            mCacheSize = cacheSize;
            return this;
        }

        Builder prefetchCount(final int prefetchCount) {
            mPrefetchCount = prefetchCount;
            return this;
        }

        Builder motionMode(final String motionMode) {
            mMotionMode = Objects.requireNonNull(motionMode, "motionMode");
            return this;
        }

        ReleaseSuiteConfig build() {
            return new ReleaseSuiteConfig(this);
        }
    }
}
