// SPDX-License-Identifier: Apache-2.0
// Copyright (C) 2014 Emir Hasanbegovic and Parchment contributors.

package mobi.parchment.domain.tv;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.Test;

public final class TvAudioPolicyTest {
    @Test
    public void playbackRequiresBothSettingsAndAtLeastOneVisibleScreen() {
        final TvAudioPolicy policy = new TvAudioPolicy(false, true);
        policy.startScreen();
        assertThat(policy.isActive()).isFalse();
        policy.setUserEnabled(true);
        assertThat(policy.isActive()).isTrue();
        policy.startScreen();
        policy.stopScreen();
        assertThat(policy.isActive()).isTrue();
        policy.setSystemEnabled(false);
        assertThat(policy.isActive()).isFalse();
        policy.setSystemEnabled(true);
        policy.stopScreen();
        assertThat(policy.isActive()).isFalse();
        assertThat(policy.canTick(1_000L)).isFalse();
    }

    @Test
    public void focusTicksAllowFirstSoundAndWaitForACompleteCooldownAfterPlayback() {
        final TvAudioPolicy policy = new TvAudioPolicy(true, true);
        policy.startScreen();
        assertThat(policy.canTick(0L)).isTrue();
        policy.recordTick(10L);
        assertThat(policy.canTick(64L)).isFalse();
        assertThat(policy.canTick(65L)).isTrue();
        policy.recordTick(70L);
        assertThat(policy.canTick(71L)).isFalse();
    }
}
