package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class GraphPropertiesTest {

    @Test
    void acceptsPositiveValues() {
        assertThat(new GraphProperties(8, 1500)).isEqualTo(new GraphProperties(8, 1500.0));
    }

    @Test
    void rejectsNonPositiveK() {
        assertThatThrownBy(() -> new GraphProperties(0, 1500)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nearby-k");
    }

    @Test
    void rejectsNonPositiveRadius() {
        assertThatThrownBy(() -> new GraphProperties(8, 0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nearby-radius-m");
        assertThatThrownBy(() -> new GraphProperties(8, Double.NaN)).isInstanceOf(IllegalArgumentException.class);
    }
}
