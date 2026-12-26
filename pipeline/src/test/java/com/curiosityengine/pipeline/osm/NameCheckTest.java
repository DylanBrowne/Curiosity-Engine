package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.region.RegionProperties;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.io.ClassPathResource;

class NameCheckTest {

    private static final Set<String> GENERIC = Set.of("park", "center", "tower", "art", "arts", "fire",
            "station", "st");
    private static final Set<String> REGION = Set.of("seattle");

    private final NameCheck check = new NameCheck(new OsmProperties(Path.of("cache"), Duration.ofMinutes(1),
            List.of("filter"), Duration.ofMinutes(1), 10000, 250, GENERIC, null));

    @Test
    void sameNameFits() {
        assertThat(fits("St. Mark's", "Saint Marks")).isTrue();
        assertThat(fits("The Mount Theatre Centre", "Mt Theater Center")).isTrue();
        assertThat(fits("Green Lake", "Greenlake")).isTrue();
        // Equal names fit even if no word in them tells.
        assertThat(fits("Seattle Center", "Seattle Center")).isTrue();
    }

    @Test
    void accentsDoNotMatter() {
        assertThat(fits("Café Allégro", "CAFE ALLEGRO")).isTrue();
        // Without the accents removed, the name falls apart into other words.
        assertThat(fits("Café Allégro", "Allegro")).isTrue();
    }

    @Test
    void genericWordAloneDoesNotFit() {
        assertThat(fits("Volunteer Park", "Cowen Park")).isFalse();
        assertThat(fits("Volunteer Park", "Park")).isFalse();
    }

    @Test
    void regionWordAloneDoesNotFit() {
        assertThat(fits("Seattle Center", "Seattle Tower")).isFalse();
    }

    @Test
    void shorterNameInsideTheLongerFits() {
        assertThat(fits("Pratt Fine Arts Center", "Pratt")).isTrue();
        assertThat(fits("Pratt", "Pratt Fine Arts Center")).isTrue();
    }

    @Test
    void someSharedWordsDoNotFit() {
        assertThat(fits("Snoqualmie Falls Hydroelectric Plant", "Snoqualmie Falls Power Plant #2")).isFalse();
    }

    @Test
    void differentNumbersDoNotFit() {
        assertThat(fits("Fire Station No. 18", "Fire Station No. 25")).isFalse();
    }

    /** A short number tells, a short word does not. */
    @Test
    void shortWordsDoNotTell() {
        assertThat(fits("Fire Station No. 8", "Station 8")).isTrue();
        assertThat(fits("JX Park", "JX Tower")).isFalse();
    }

    @Test
    void namesWithoutLatinLettersNeverFit() {
        assertThat(fits("宇和島屋", "宇和島屋")).isFalse();
        assertThat(fits("宇和島屋", "パナマホテル")).isFalse();
        assertThat(fits("The", "Of the")).isFalse();
        assertThat(fits("宇和島屋", "Uwajimaya")).isFalse();
    }

    @Test
    void anyPairIsEnough() {
        assertThat(check.fits(List.of("Cowen Park", "Pratt"), List.of("宇和島屋", "Pratt Center"), REGION)).isTrue();
        assertThat(check.fits(List.of(), List.of("Pratt"), REGION)).isFalse();
        assertThat(check.fits(List.of("Pratt"), List.of(), REGION)).isFalse();
    }

    /** The pairs of live names that a person judged. A change to the steps or the word lists must not trust them. */
    @Test
    void judgedPairsNeverFitByThemselves() throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yml"))
                .forEach(sources::addLast);
        Binder binder = new Binder(ConfigurationPropertySources.from(sources));
        NameCheck shipped = new NameCheck(binder.bind("curiosity.osm", OsmProperties.class).get());
        Set<String> regionWords = binder.bind("curiosity", RegionProperties.class).get()
                .regions().get("puget-sound").commonNameWords();

        List<String[]> rows = new ClassPathResource("osm/name-review.tsv")
                .getContentAsString(StandardCharsets.UTF_8).lines()
                .skip(1)
                .map(line -> line.split("\t", -1))
                .toList();
        List<String[]> fitting = rows.stream()
                .filter(row -> shipped.fits(List.of(row[2]), List.of(row[3]), regionWords))
                .toList();

        assertThat(fitting)
                .isEqualTo(rows.stream().filter(row -> row[4].equals("names fit, but a person said no")).toList())
                .hasSize(3);
    }

    private boolean fits(String ours, String theirs) {
        return check.fits(List.of(ours), List.of(theirs), REGION);
    }
}
