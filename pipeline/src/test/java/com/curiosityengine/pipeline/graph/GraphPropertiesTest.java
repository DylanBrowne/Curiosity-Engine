package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class GraphPropertiesTest {

    @Test
    void acceptsPositiveValues() {
        assertThat(new GraphProperties(8, 1500, List.of(), null)).isEqualTo(new GraphProperties(8, 1500.0, List.of(), null));
    }

    @Test
    void studioTypesAreEmptyIfNotSet() {
        var bound = new Binder(new MapConfigurationPropertySource(Map.of("curiosity.graph.nearby-k", "3")))
                .bind("curiosity.graph", GraphProperties.class).get();

        assertThat(bound.studioTypes()).isEmpty();
    }

    @Test
    void rejectsNonPositiveK() {
        assertThatThrownBy(() -> new GraphProperties(0, 1500, List.of(), null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nearby-k");
    }

    @Test
    void rejectsNonPositiveRadius() {
        assertThatThrownBy(() -> new GraphProperties(8, 0, List.of(), null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("nearby-radius-m");
        assertThatThrownBy(() -> new GraphProperties(8, Double.NaN, List.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
