// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.engine;

import androidx.annotation.NonNull;
import androidx.annotation.RestrictTo;

/**
 * Pure-JVM carousel keyline, mask, focal-slot, and finite/circular viewport geometry engine
 * supporting all five Material 3 carousel presets with zero steady-state allocations.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public final class CarouselEngine {

    /** Default number of repeating virtual cycles exposed in 64-bit circular epoch mode. */
    public static final long DEFAULT_CIRCULAR_EPOCH_CYCLES = 2048L;

    /** Sentinel returned by {@link #focalPosition(long)} when no items exist. */
    public static final int INVALID_POSITION = CarouselSlotKernel.INVALID_POSITION;

    private static final int INT_BITS = 32;
    private static final long LOW_INT_MASK = 0xFFFF_FFFFL;

    /** Material 3 carousel keyline preset modes. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public enum Preset {
        /** Single full-width hero item with one trailing preview card. */
        HERO,
        /** Multiple full-width focal items with a trailing preview card. */
        MULTI_BROWSE,
        /** Single centered hero item flanked by symmetric leading and trailing previews. */
        CENTERED_HERO,
        /** Unmasked fixed-size items flowing continuously across the viewport. */
        UNCONTAINED,
        /** Full-viewport single-item paging carousel. */
        FULL_SCREEN
    }

    private final CarouselSlotKernel mKernel;

    private CarouselEngine(final CarouselSlotKernel kernel) {
        mKernel = kernel;
    }

    /**
     * Creates a carousel geometry engine using the standard 64-bit circular epoch ({@link
     * #DEFAULT_CIRCULAR_EPOCH_CYCLES}) when {@code circular} is {@code true}.
     *
     * @param viewportExtentPx viewport size along the scroll axis in pixels
     * @param spacingPx inter-card spacing in pixels
     * @param preferredCardExtentPx preferred focal card extent in pixels
     * @param previewPx requested preview peek extent in pixels
     * @param preset Material 3 carousel preset
     * @param itemCount adapter item count
     * @param circular {@code true} to enable circular wraparound when enough items exist
     * @return configured {@link CarouselEngine}
     */
    @NonNull
    public static CarouselEngine create(
            final int viewportExtentPx,
            final int spacingPx,
            final int preferredCardExtentPx,
            final int previewPx,
            @NonNull final Preset preset,
            final int itemCount,
            final boolean circular) {
        return new CarouselEngine(
                new CarouselSlotKernel(
                        viewportExtentPx,
                        spacingPx,
                        preferredCardExtentPx,
                        previewPx,
                        toPresetCode(preset),
                        itemCount,
                        circular,
                        DEFAULT_CIRCULAR_EPOCH_CYCLES));
    }

    /**
     * Creates a carousel geometry engine using unbounded signed circular scroll offsets when {@code
     * circular} is {@code true}.
     *
     * @param viewportExtentPx viewport size along the scroll axis in pixels
     * @param spacingPx inter-card spacing in pixels
     * @param preferredCardExtentPx preferred focal card extent in pixels
     * @param previewPx requested preview peek extent in pixels
     * @param preset Material 3 carousel preset
     * @param itemCount adapter item count
     * @param circular {@code true} to enable unbounded circular wraparound
     * @return configured {@link CarouselEngine}
     */
    @NonNull
    public static CarouselEngine createUnboundedCircular(
            final int viewportExtentPx,
            final int spacingPx,
            final int preferredCardExtentPx,
            final int previewPx,
            @NonNull final Preset preset,
            final int itemCount,
            final boolean circular) {
        return new CarouselEngine(
                new CarouselSlotKernel(
                        viewportExtentPx,
                        spacingPx,
                        preferredCardExtentPx,
                        previewPx,
                        toPresetCode(preset),
                        itemCount,
                        circular,
                        0L));
    }

    /**
     * Packs start and end pixel bounds into a single 64-bit integer with zero heap allocation.
     *
     * @param start leading slot edge in pixels
     * @param end trailing slot edge in pixels
     * @return packed {@code (start << 32) | (end & 0xFFFFFFFFL)} value
     */
    public static long packSlotBounds(final int start, final int end) {
        return ((long) start << INT_BITS) | (end & LOW_INT_MASK);
    }

    /**
     * Extracts the leading edge from a value returned by {@link #packSlotBounds(int, int)}.
     *
     * @param packed packed slot bounds
     * @return leading edge in pixels
     */
    public static int unpackSlotStart(final long packed) {
        return (int) (packed >>> INT_BITS);
    }

    /**
     * Extracts the trailing edge from a value returned by {@link #packSlotBounds(int, int)}.
     *
     * @param packed packed slot bounds
     * @return trailing edge in pixels
     */
    public static int unpackSlotEnd(final long packed) {
        return (int) (packed & LOW_INT_MASK);
    }

    /**
     * Returns the configured carousel preset.
     *
     * @return active {@link Preset}
     */
    @NonNull
    public Preset preset() {
        return fromPresetCode(mKernel.mPreset);
    }

    private static int toPresetCode(final Preset preset) {
        if (preset == Preset.MULTI_BROWSE) {
            return CarouselSlotKernel.PRESET_MULTI_BROWSE;
        }
        if (preset == Preset.CENTERED_HERO) {
            return CarouselSlotKernel.PRESET_CENTERED_HERO;
        }
        if (preset == Preset.UNCONTAINED) {
            return CarouselSlotKernel.PRESET_UNCONTAINED;
        }
        if (preset == Preset.FULL_SCREEN) {
            return CarouselSlotKernel.PRESET_FULL_SCREEN;
        }
        return CarouselSlotKernel.PRESET_HERO;
    }

    private static Preset fromPresetCode(final int code) {
        switch (code) {
            case CarouselSlotKernel.PRESET_MULTI_BROWSE:
                return Preset.MULTI_BROWSE;
            case CarouselSlotKernel.PRESET_CENTERED_HERO:
                return Preset.CENTERED_HERO;
            case CarouselSlotKernel.PRESET_UNCONTAINED:
                return Preset.UNCONTAINED;
            case CarouselSlotKernel.PRESET_FULL_SCREEN:
                return Preset.FULL_SCREEN;
            case CarouselSlotKernel.PRESET_HERO:
            default:
                return Preset.HERO;
        }
    }

    /**
     * Returns the viewport extent along the scroll axis in pixels.
     *
     * @return viewport extent in pixels
     */
    public int viewportExtentPx() {
        return mKernel.mWidth;
    }

    /**
     * Returns the configured item count.
     *
     * @return nonnegative item count
     */
    public int itemCount() {
        return mKernel.mCount;
    }

    /**
     * Returns the full focal card extent in pixels.
     *
     * @return focal card extent in pixels
     */
    public int fullWidth() {
        return mKernel.mFullWidth;
    }

    /**
     * Returns the number of simultaneous full-size focal slots.
     *
     * @return focal slot count
     */
    public int largeCount() {
        return mKernel.mLarge;
    }

    /**
     * Returns the resolved resting preview peek extent in pixels.
     *
     * @return preview extent in pixels
     */
    public int peek() {
        return mKernel.mPeek;
    }

    /**
     * Returns the slot stride ({@code fullWidth + gap}) in pixels.
     *
     * @return slot stride in pixels
     */
    public int step() {
        return mKernel.step();
    }

    /**
     * Returns whether circular wraparound is currently active.
     *
     * @return {@code true} when circular mode is active
     */
    public boolean isCircular() {
        return mKernel.mCircularActive;
    }

    /**
     * Returns whether this arrangement renders symmetric leading and trailing previews.
     *
     * @return {@code true} for symmetric centered hero previews
     */
    public boolean hasSymmetricPreviews() {
        return mKernel.mSymmetricPreviews;
    }

    /**
     * Returns whether cards flow unmasked along a linear strip.
     *
     * @return {@code true} for linear unmasked flow
     */
    public boolean isUncontainedFlow() {
        return mKernel.isUncontainedFlow();
    }

    /**
     * Returns the pixel length of one full item cycle in circular mode, or {@code 0} when finite.
     *
     * @return cycle period length in pixels
     */
    public long periodLength() {
        return mKernel.mPeriodLength;
    }

    /**
     * Returns the maximum scroll offset in pixels.
     *
     * @return nonnegative maximum scroll offset
     */
    public long maxScroll() {
        return mKernel.mMaxScroll;
    }

    /**
     * Returns the center epoch scroll offset in circular epoch mode, or {@code 0} otherwise.
     *
     * @return center scroll offset in pixels
     */
    public long centerScrollOffset() {
        return mKernel.mCenterScrollOffset;
    }

    /**
     * Clamps {@code scroll} to {@code [0, maxScroll()]} in finite or epoch-circular mode.
     *
     * @param scroll raw scroll offset in pixels
     * @return clamped scroll offset
     */
    public long clamp(final long scroll) {
        return mKernel.clamp(scroll);
    }

    /**
     * Returns the canonical focal scroll offset for {@code position}.
     *
     * @param position target item position
     * @return focal scroll offset in pixels
     */
    public long focalScroll(final int position) {
        return mKernel.focalScroll(position);
    }

    /**
     * Returns the focal scroll offset for {@code position} nearest to {@code currentScroll}.
     *
     * @param position target item position
     * @param currentScroll current scroll offset in pixels
     * @return nearest focal scroll offset in pixels
     */
    public long nearestFocalScroll(final int position, final long currentScroll) {
        return mKernel.nearestFocalScroll(position, currentScroll);
    }

    /**
     * Returns the highest focal index reachable in this arrangement.
     *
     * @return nonnegative maximum focal index
     */
    public int maxFocalIndex() {
        return mKernel.maxFocalIndex();
    }

    /**
     * Returns the adapter position closest to focal alignment at {@code scroll}.
     *
     * @param scroll current scroll offset in pixels
     * @return focal adapter position, or {@link #INVALID_POSITION} when empty
     */
    public int focalPosition(final long scroll) {
        return mKernel.focalPosition(scroll);
    }

    /**
     * Solves for the scroll offset placing {@code position}'s edge at {@code physicalEdge}.
     *
     * @param position target item position
     * @param physicalEdge desired physical pixel edge
     * @param rtl {@code true} for right-to-left physical projection
     * @return scroll offset in pixels
     */
    public long scrollForEdge(final int position, final int physicalEdge, final boolean rtl) {
        return mKernel.scrollForEdge(position, physicalEdge, rtl);
    }

    /**
     * Returns the first virtual slot index visible at {@code scroll}.
     *
     * @param scroll current scroll offset in pixels
     * @return inclusive first virtual slot index
     */
    public long firstSlot(final long scroll) {
        return mKernel.firstSlot(scroll);
    }

    /**
     * Returns the exclusive ending virtual slot index visible at {@code scroll}.
     *
     * @param scroll current scroll offset in pixels
     * @return exclusive trailing virtual slot index
     */
    public long endExclusiveSlot(final long scroll) {
        return mKernel.endExclusiveSlot(scroll);
    }

    /**
     * Returns {@link #firstSlot(long)} narrowed to an {@code int} for finite carousels.
     *
     * @param scroll current scroll offset in pixels
     * @return first visible slot index
     */
    public int first(final long scroll) {
        return (int) mKernel.firstSlot(scroll);
    }

    /**
     * Returns {@link #endExclusiveSlot(long)} narrowed to an {@code int} for finite carousels.
     *
     * @param scroll current scroll offset in pixels
     * @return exclusive trailing visible slot index
     */
    public int endExclusive(final long scroll) {
        return (int) mKernel.endExclusiveSlot(scroll);
    }

    /**
     * Computes packed {@code (start, end)} viewport pixel bounds for virtual {@code slot} at {@code
     * scroll} with zero heap allocations.
     *
     * @param slot virtual slot index
     * @param scroll current scroll offset in pixels
     * @return packed bounds unpackable via {@link #unpackSlotStart(long)} and {@link
     *     #unpackSlotEnd(long)}
     */
    public long slotBounds(final long slot, final long scroll) {
        return packSlotBounds(
                mKernel.edgeForSlot(slot, scroll, false), mKernel.edgeForSlot(slot, scroll, true));
    }

    /**
     * Returns the leading viewport pixel edge for virtual {@code slot} at {@code scroll}.
     *
     * @param slot virtual slot index
     * @param scroll current scroll offset in pixels
     * @return leading pixel edge
     */
    public int startForSlot(final long slot, final long scroll) {
        return mKernel.edgeForSlot(slot, scroll, false);
    }

    /**
     * Returns the trailing viewport pixel edge for virtual {@code slot} at {@code scroll}.
     *
     * @param slot virtual slot index
     * @param scroll current scroll offset in pixels
     * @return trailing pixel edge
     */
    public int endForSlot(final long slot, final long scroll) {
        return mKernel.edgeForSlot(slot, scroll, true);
    }

    /**
     * Returns the leading viewport pixel edge for adapter {@code position} at {@code scroll}.
     *
     * @param position adapter item position
     * @param scroll current scroll offset in pixels
     * @return leading pixel edge
     */
    public int start(final int position, final long scroll) {
        return mKernel.edgeForPosition(position, scroll, false);
    }

    /**
     * Returns the trailing viewport pixel edge for adapter {@code position} at {@code scroll}.
     *
     * @param position adapter item position
     * @param scroll current scroll offset in pixels
     * @return trailing pixel edge
     */
    public int end(final int position, final long scroll) {
        return mKernel.edgeForPosition(position, scroll, true);
    }

    /**
     * Maps a virtual {@code slot} to its concrete adapter position in {@code [0, itemCount())}.
     *
     * @param slot virtual slot index
     * @return concrete adapter item position
     */
    public int adapterPosition(final long slot) {
        return mKernel.adapterPosition(slot);
    }

    /**
     * Returns whether {@code slot} is the unique primary visible slot for its adapter position
     * within {@code [firstSlot, endSlot)}.
     *
     * @param slot candidate virtual slot
     * @param scroll current scroll offset in pixels
     * @param firstSlot inclusive start of visible virtual window
     * @param endSlot exclusive end of visible virtual window
     * @return {@code true} if {@code slot} should own mounting for its adapter position
     */
    public boolean isPrimarySlotForPosition(
            final long slot, final long scroll, final long firstSlot, final long endSlot) {
        return mKernel.isPrimarySlotForPosition(slot, scroll, firstSlot, endSlot);
    }

    /**
     * Returns the exposed viewport extent in pixels for a card spanning {@code [start, end)}.
     *
     * @param start leading slot edge in pixels
     * @param end trailing slot edge in pixels
     * @return nonnegative exposed pixel extent
     */
    public int exposedInViewport(final int start, final int end) {
        return mKernel.exposedInViewport(start, end);
    }

    /**
     * Returns the exposed fraction {@code exposedExtentPx / fullWidth} in {@code [0, 1]}.
     *
     * @param exposedExtentPx exposed extent in pixels
     * @return exposed mask fraction in {@code [0, 1]}
     */
    public float maskFraction(final int exposedExtentPx) {
        return mKernel.maskFraction(exposedExtentPx);
    }

    /**
     * Returns the peek-normalized focal progress in {@code [0, 1]}.
     *
     * @param exposedExtentPx exposed extent in pixels
     * @return focal progress fraction in {@code [0, 1]}
     */
    public float focalFraction(final int exposedExtentPx) {
        return mKernel.focalFraction(exposedExtentPx);
    }
}
