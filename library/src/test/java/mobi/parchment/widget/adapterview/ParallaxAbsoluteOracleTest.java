// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.adapterview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

/**
 * An absolute content-coordinate oracle independent of the projection's anchor and local lookup.
 */
public final class ParallaxAbsoluteOracleTest {
    private static final long SEED = 580103L;
    private static final int FIXTURES = 1000;
    private static final int POSES_PER_MODE = 8;
    private static final ParallaxOptions.Alignment[] LINES = {
        ParallaxOptions.Alignment.START,
        ParallaxOptions.Alignment.CENTER,
        ParallaxOptions.Alignment.END
    };

    @Test
    public void finiteStripsAndCutsMatchTheAbsoluteLandmarksFromArbitraryAnchors() {
        final Random random = new Random(SEED);
        final ParallaxProjection projection = new ParallaxProjection();
        for (int fixture = 0; fixture < FIXTURES; fixture++) {
            final int count = 1 + random.nextInt(7);
            final Plane front = new Plane(random, count);
            final Plane back = new Plane(random, count);
            for (final ParallaxOptions.Alignment line : LINES) {
                final List<Stop> stops = landmarks(front, back, line);
                for (final ParallaxOptions.Presentation mode :
                        ParallaxOptions.Presentation.values()) {
                    final ParallaxOptions options =
                            new ParallaxOptions.Builder()
                                    .alignment(line)
                                    .presentation(mode)
                                    .build();
                    for (int i = 0; i < POSES_PER_MODE; i++) {
                        final int anchor = random.nextInt(count);
                        final int q = random.nextInt(front.mLength + 100) - 50;
                        assertTrue(
                                projection.resolve(
                                        front,
                                        anchor,
                                        front.mStarts[anchor] - q,
                                        SnapPosition.center,
                                        back,
                                        options,
                                        false));
                        final long actual = back.mStarts[projection.mScene] - projection.mStart;
                        final long expected = expected(stops, back, q, mode);
                        if (expected != actual) {
                            final String location =
                                    "Seed "
                                            + SEED
                                            + ", fixture "
                                            + fixture
                                            + ", "
                                            + line
                                            + ", "
                                            + mode
                                            + ", anchor "
                                            + anchor
                                            + ", scroll "
                                            + q;
                            assertEquals(location, expected, actual);
                        }
                    }
                }
            }
        }
    }

    private static List<Stop> landmarks(
            final Plane front, final Plane back, final ParallaxOptions.Alignment line) {
        final List<Stop> stops = new ArrayList<>();
        for (int i = 0; i < front.count(); i++) {
            final int first = front.mStarts[i];
            final int frontTravel = front.mSizes[i] - front.mViewport;
            final int alignedFront = first + offset(frontTravel, line);
            final int backFirst = back.mStarts[i];
            final int backTravel = back.mSizes[i] - back.mViewport;
            final int alignedBack = backFirst + offset(backTravel, line);
            if (frontTravel <= 0) {
                stops.add(new Stop(i, alignedFront, alignedBack));
                continue;
            }
            final int last = first + frontTravel;
            stops.add(new Stop(i, first, backTravel > 0 ? backFirst : alignedBack));
            if (first < alignedFront && alignedFront < last) {
                stops.add(new Stop(i, alignedFront, alignedBack));
            }
            stops.add(new Stop(i, last, backTravel > 0 ? backFirst + backTravel : alignedBack));
        }
        return stops;
    }

    private static int offset(final int difference, final ParallaxOptions.Alignment line) {
        switch (line) {
            case START:
                return 0;
            case END:
                return difference;
            default:
                return difference / 2;
        }
    }

    private static long expected(
            final List<Stop> stops,
            final Plane back,
            final int q,
            final ParallaxOptions.Presentation mode) {
        final boolean cut = mode == ParallaxOptions.Presentation.ONE_SCENE;
        final long pose = absolutePose(stops, q, cut);
        if (cut) return pose;
        final int maxScroll = back.mLength - back.mViewport;
        if (maxScroll < 0) return maxScroll / 2;
        return Math.max(0, Math.min(pose, maxScroll));
    }

    private static long absolutePose(final List<Stop> stops, final int q, final boolean cut) {
        Stop low = stops.get(0);
        if (q <= low.mFront) return low.mBack;
        for (int i = 1; i < stops.size(); i++) {
            final Stop high = stops.get(i);
            if (q <= high.mFront) {
                final long delta = q - low.mFront;
                final long span = high.mFront - low.mFront;
                if (cut && low.mScene != high.mScene)
                    return 2 * delta >= span ? high.mBack : low.mBack;
                final long numerator = delta * (high.mBack - low.mBack);
                return low.mBack + (2 * numerator + span) / (2 * span);
            }
            low = high;
        }
        return low.mBack;
    }

    private static final class Stop {
        final int mScene;
        final int mFront;
        final int mBack;

        Stop(final int scene, final int front, final int back) {
            mScene = scene;
            mFront = front;
            mBack = back;
        }
    }

    private static final class Plane implements ParallaxProjection.ViewPlane {
        final int[] mStarts;
        final int[] mSizes;
        final int mGap;
        final int mViewport;
        final int mLength;

        Plane(final Random random, final int count) {
            mViewport = 5 + random.nextInt(90);
            mGap = random.nextInt(12);
            mStarts = new int[count];
            mSizes = new int[count];
            int start = 0;
            for (int i = 0; i < count; i++) {
                mStarts[i] = start;
                mSizes[i] = 1 + random.nextInt(125);
                start += mSizes[i] + mGap;
            }
            mLength = start - mGap;
        }

        @Override
        public int count() {
            return mSizes.length;
        }

        @Override
        public int viewport() {
            return mViewport;
        }

        @Override
        public int spacing() {
            return mGap;
        }

        @Override
        public boolean circular() {
            return false;
        }

        @Override
        public long generation() {
            return 0;
        }

        @Override
        public long key(final int cell) {
            return cell;
        }

        @Override
        public long extent(final int cell) {
            return mSizes[cell];
        }

        @Override
        public long distance(final int first, final int last, final boolean traverse) {
            return mStarts[last] - mStarts[first];
        }
    }
}
