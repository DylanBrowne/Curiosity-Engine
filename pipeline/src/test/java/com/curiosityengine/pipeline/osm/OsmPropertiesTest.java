package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OsmPropertiesTest {

    private static final Path CACHE = Path.of("cache");
    private static final List<String> COMMAND = List.of("filter");
    private static final Duration MINUTE = Duration.ofMinutes(1);

    @Test
    void acceptsPositiveValues() {
        assertThat(new OsmProperties(CACHE, MINUTE, COMMAND, MINUTE, 10000, 250, Set.of(), null).filterCommand())
                .containsExactly("filter");
    }

    @Test
    void genericNameWordsAreEmptyIfNotSet() {
        assertThat(new OsmProperties(CACHE, MINUTE, COMMAND, MINUTE, 10000, 250, null, null).genericNameWords())
                .isEmpty();
    }

    @Test
    void rejectsEmptyFilterCommand() {
        assertThatThrownBy(() -> new OsmProperties(CACHE, MINUTE, List.of(), MINUTE, 10000, 250, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("filter-command");
        assertThatThrownBy(() -> new OsmProperties(CACHE, MINUTE, null, MINUTE, 10000, 250, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveTimeouts() {
        assertThatThrownBy(() -> new OsmProperties(CACHE, Duration.ZERO, COMMAND, MINUTE, 10000, 250, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("download-timeout");
        assertThatThrownBy(
                () -> new OsmProperties(CACHE, MINUTE, COMMAND, MINUTE.negated(), 10000, 250, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("filter-timeout");
    }

    @Test
    void rejectsNonPositiveDistances() {
        assertThatThrownBy(() -> new OsmProperties(CACHE, MINUTE, COMMAND, MINUTE, 0, 250, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-distance-m");
        assertThatThrownBy(() -> new OsmProperties(CACHE, MINUTE, COMMAND, MINUTE, Double.NaN, 250, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OsmProperties(CACHE, MINUTE, COMMAND, MINUTE, 10000, 0, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outline-tolerance-m");
        assertThatThrownBy(() -> new OsmProperties(CACHE, MINUTE, COMMAND, MINUTE, 10000, Double.NaN, Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
