package com.curiosityengine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DiscoveryPropertiesTest {

    @Test
    void noneAndAllAreShares() {
        assertThat(new DiscoveryProperties(0).littleKnownShare()).isZero();
        assertThat(new DiscoveryProperties(1).littleKnownShare()).isOne();
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.01, 1.01, 25, Double.NaN})
    void anythingElseStopsTheProgram(double share) {
        assertThatThrownBy(() -> new DiscoveryProperties(share))
                .hasMessage("curiosity.api.little-known-share must be from 0 to 1");
    }
}
