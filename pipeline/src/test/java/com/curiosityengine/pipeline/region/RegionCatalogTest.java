package com.curiosityengine.pipeline.region;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;

class RegionCatalogTest {

    private final RegionCatalog catalog = new RegionCatalog(new RegionProperties(Map.of(
            "puget-sound", new RegionProperties.RegionConfig(
                    "Puget Sound, WA", new BoundingBox(46.90, -123.30, 48.45, -121.80), 0.25))));

    @Test
    void returnsConfiguredRegion() {
        Region region = catalog.get("puget-sound");

        assertThat(region.code()).isEqualTo("puget-sound");
        assertThat(region.displayName()).isEqualTo("Puget Sound, WA");
        assertThat(region.bounds()).isEqualTo(new BoundingBox(46.90, -123.30, 48.45, -121.80));
        assertThat(region.tileDegrees()).isEqualTo(0.25);
    }

    @Test
    void unknownRegionListsKnownCodes() {
        assertThatThrownBy(() -> catalog.get("atlantis"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("atlantis")
                .hasMessageContaining("puget-sound");
    }
}
