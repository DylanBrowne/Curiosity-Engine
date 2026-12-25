package com.curiosityengine.pipeline.region;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Proves the real application.yml binds into a usable region (catches YAML / record-binding mistakes). */
class RegionConfigBindingIT extends PostgresTestBase {

    @Autowired
    RegionCatalog catalog;

    @Test
    void pugetSoundBindsFromApplicationYml() {
        Region region = catalog.get("puget-sound");

        assertThat(region.displayName()).isEqualTo("Puget Sound, WA");
        assertThat(region.bounds()).isEqualTo(new BoundingBox(46.90, -123.30, 48.45, -121.80));
        assertThat(region.tileDegrees()).isEqualTo(0.25);
        assertThat(region.bounds().tiles(region.tileDegrees())).hasSize(7 * 6);
    }

    @Test
    void pugetSoundHasAnOpenLibraryPlaceSuffix() {
        assertThat(catalog.get("puget-sound").openLibraryPlaceSuffix()).isEqualTo("(wash.)");
    }

    @Test
    void pugetSoundHasCommonNameWords() {
        assertThat(catalog.get("puget-sound").commonNameWords()).containsExactlyInAnyOrder(
                "seattle", "tacoma", "washington", "bellevue", "everett", "olympia", "kirkland", "redmond",
                "bremerton", "renton", "puget", "sound", "king", "county", "pierce", "snohomish", "kitsap", "thurston");
    }

    @Test
    void pugetSoundHasAnExtractUrl() {
        assertThat(catalog.get("puget-sound").osmExtractUrl()).isEqualTo(
                URI.create("https://download.geofabrik.de/north-america/us/washington-latest.osm.pbf"));
    }
}
