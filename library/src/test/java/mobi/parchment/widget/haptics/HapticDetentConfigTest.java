// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.widget.haptics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.lang.reflect.Field;
import org.junit.Test;

public final class HapticDetentConfigTest {

    @Test
    public void equalsHashCodeAndToStringCoverAllFields() {
        final HapticDetentConfig base =
                new HapticDetentConfig.Builder()
                        .setEnabled(true)
                        .setMinIntervalMs(42L)
                        .setMaxVelocityPxPerSec(3200f)
                        .setSnapTickEnabled(true)
                        .setScrubTickEnabled(true)
                        .setGestureDetentsEnabled(true)
                        .build();
        final HapticDetentConfig identical =
                new HapticDetentConfig.Builder()
                        .setEnabled(true)
                        .setMinIntervalMs(42L)
                        .setMaxVelocityPxPerSec(3200f)
                        .setSnapTickEnabled(true)
                        .setScrubTickEnabled(true)
                        .setGestureDetentsEnabled(true)
                        .build();

        assertThat(base.equals(base)).isTrue();
        assertThat(base.equals(identical)).isTrue();
        assertThat(base.hashCode()).isEqualTo(identical.hashCode());
        assertThat(base.equals(null)).isFalse();
        assertThat(base.equals("other")).isFalse();

        final HapticDetentConfig diffEnabled =
                new HapticDetentConfig.Builder()
                        .setEnabled(false)
                        .setMinIntervalMs(42L)
                        .setMaxVelocityPxPerSec(3200f)
                        .build();
        final HapticDetentConfig diffInterval =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(100L)
                        .setMaxVelocityPxPerSec(3200f)
                        .build();
        final HapticDetentConfig diffVelocity =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(42L)
                        .setMaxVelocityPxPerSec(1500f)
                        .build();
        final HapticDetentConfig diffSnap =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(42L)
                        .setMaxVelocityPxPerSec(3200f)
                        .setSnapTickEnabled(false)
                        .build();
        final HapticDetentConfig diffScrub =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(42L)
                        .setMaxVelocityPxPerSec(3200f)
                        .setScrubTickEnabled(false)
                        .build();
        final HapticDetentConfig diffGesture =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(42L)
                        .setMaxVelocityPxPerSec(3200f)
                        .setGestureDetentsEnabled(false)
                        .build();

        assertThat(base).isNotEqualTo(diffEnabled);
        assertThat(base).isNotEqualTo(diffInterval);
        assertThat(base).isNotEqualTo(diffVelocity);
        assertThat(base).isNotEqualTo(diffSnap);
        assertThat(base).isNotEqualTo(diffScrub);
        assertThat(base).isNotEqualTo(diffGesture);

        final HapticDetentConfig allFalse =
                new HapticDetentConfig.Builder()
                        .setEnabled(false)
                        .setMinIntervalMs(0x1_0000_002AL)
                        .setMaxVelocityPxPerSec(0f)
                        .setSnapTickEnabled(false)
                        .setScrubTickEnabled(false)
                        .setGestureDetentsEnabled(false)
                        .build();
        assertThat(allFalse.hashCode()).isNotEqualTo(base.hashCode());
        assertThat(allFalse.toString())
                .contains("enabled=false")
                .contains("snapTickEnabled=false")
                .contains("scrubTickEnabled=false")
                .contains("gestureDetentsEnabled=false");
        assertThat(base.toString())
                .contains("enabled=true")
                .contains("minIntervalMs=42")
                .contains("maxVelocityPxPerSec=3200.0");
    }

    @Test
    public void builderValidatesCorruptedStateInBuildAndZeroLimits() throws Exception {
        final HapticDetentConfig zeroLimits =
                new HapticDetentConfig.Builder()
                        .setMinIntervalMs(0L)
                        .setMaxVelocityPxPerSec(0f)
                        .build();
        assertThat(zeroLimits.getMinIntervalMs()).isZero();
        assertThat(zeroLimits.getMaxVelocityPxPerSec()).isZero();

        final HapticDetentConfig.Builder badInterval = new HapticDetentConfig.Builder();
        final Field intervalField =
                HapticDetentConfig.Builder.class.getDeclaredField("mMinIntervalMs");
        intervalField.setAccessible(true);
        intervalField.setLong(badInterval, -5L);
        assertThatIllegalArgumentException().isThrownBy(badInterval::build);

        final Field velocityField =
                HapticDetentConfig.Builder.class.getDeclaredField("mMaxVelocityPxPerSec");
        velocityField.setAccessible(true);

        final HapticDetentConfig.Builder nanVelocity = new HapticDetentConfig.Builder();
        velocityField.setFloat(nanVelocity, Float.NaN);
        assertThatIllegalArgumentException().isThrownBy(nanVelocity::build);

        final HapticDetentConfig.Builder negVelocity = new HapticDetentConfig.Builder();
        velocityField.setFloat(negVelocity, -1f);
        assertThatIllegalArgumentException().isThrownBy(negVelocity::build);
    }
}
