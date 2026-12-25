package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;

/** Proves the default settings bind in the real context, with the filter command split into its words. */
class OsmConfigBindingIT extends PostgresTestBase {

    @Autowired
    OsmProperties properties;

    @Test
    void defaultsBind() {
        assertThat(properties.cacheDir()).isEqualTo(Path.of(".osm-cache"));
        assertThat(properties.downloadTimeout()).isEqualTo(Duration.ofMinutes(30));
        assertThat(properties.filterCommand()).containsExactly(
                "docker", "run", "--rm", "--pull=never", "--network=none", "-v", "{cacheDir}:/data",
                "curiosity-osmium", "timeout", "--kill-after=10", "{timeoutSeconds}",
                "filter-extract", "/data/{extract}", "/data/{runDir}");
        assertThat(properties.filterTimeout()).isEqualTo(Duration.ofMinutes(15));
        assertThat(properties.maxDistanceM()).isEqualTo(10000);
        assertThat(properties.outlineToleranceM()).isEqualTo(250);
        // The first and last word of the list, and both spellings of one that NameCheck rewrites.
        assertThat(properties.genericNameWords()).contains("park", "offices", "theatre", "theater");
        assertThat(properties.nameReview()).isEqualTo(new ClassPathResource("osm/name-review.tsv"));
    }
}
