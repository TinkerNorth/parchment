// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.data;

import android.util.Size;
import android.util.SparseArray;
import mobi.parchment.sample.R;

public final class CoastalCatalog {
    private static final int[] PLATES = {
        R.drawable.atlas_light, R.drawable.atlas_arch, R.drawable.atlas_spruce,
        R.drawable.atlas_wharf, R.drawable.atlas_stacks, R.drawable.atlas_pool
    };
    public static final int PLATE_COUNT = PLATES.length;
    public static final int SCENE_COUNT = PLATE_COUNT - 1;
    public static final int DETAILS_PER_SCENE = 4;

    private static final SparseArray<Size> PRINT_SIZES = new SparseArray<>();

    static {
        PRINT_SIZES.put(R.drawable.atlas_light, new Size(480, 724));
        PRINT_SIZES.put(R.drawable.atlas_arch, new Size(510, 724));
        PRINT_SIZES.put(R.drawable.atlas_spruce, new Size(470, 724));
        PRINT_SIZES.put(R.drawable.atlas_wharf, new Size(570, 724));
        PRINT_SIZES.put(R.drawable.atlas_stacks, new Size(482, 724));
        PRINT_SIZES.put(R.drawable.atlas_pool, new Size(724, 2172));
    }

    public static final Framing CENTER = new Framing(1f, 0.5f, 0.5f);
    public static final Framing TOP = new Framing(1f, 0.5f, 0f);
    private static final Framing[] STANDARD = {
        new Framing(1f, 0.5f, 0.4f),
        new Framing(1.65f, 0.5f, 0.17f),
        new Framing(1.65f, 0.5f, 0.75f)
    };
    private static final Framing[][] CLOSEUPS = {
        // Cottage and cliff face at Signal Point.
        {new Framing(2.75f, 0.10f, 0.26f), new Framing(2.75f, 0.87f, 0.63f)},
        // Mist on the left cliff and a curling wave below Fog Arch.
        {new Framing(2.75f, 0.04f, 0.43f), new Framing(2.75f, 0.77f, 0.93f)},
        // Trunks above the headland and whitewater along the shore.
        {new Framing(2.75f, 0.10f, 0.44f), new Framing(2.75f, 0.65f, 0.95f)},
        // Lobster pots beside the red shed and the skiff below the wharf.
        {new Framing(2.75f, 0.10f, 0.56f), new Framing(2.75f, 0.78f, 0.74f)},
        // Landing posts along the left edge and spray at the foot of the spires.
        {new Framing(2.75f, 0f, 0.66f), new Framing(2.75f, 0.84f, 0.50f)}
    };

    public static final int TILES = STANDARD.length;

    private CoastalCatalog() {}

    public static int artwork(final int index) {
        return PLATES[index % PLATE_COUNT];
    }

    public static Size sourceSize(final int artwork) {
        return PRINT_SIZES.get(artwork);
    }

    public static Framing standard(final int member) {
        return STANDARD[member];
    }

    public static Framing framing(final int scene, final int member) {
        if (member < STANDARD.length) {
            return STANDARD[member];
        }
        return CLOSEUPS[scene][member - STANDARD.length];
    }

    public static final class Framing {
        public final float mZoom;
        public final float mAcross;
        public final float mDown;

        private Framing(final float zoom, final float across, final float down) {
            mZoom = zoom;
            mAcross = across;
            mDown = down;
        }
    }
}
