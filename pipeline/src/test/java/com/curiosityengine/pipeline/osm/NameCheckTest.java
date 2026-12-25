package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NameCheckTest {

    private static final Set<String> GENERIC = Set.of("park", "center", "tower", "art", "arts", "fire",
            "station", "st");
    private static final Set<String> REGION = Set.of("seattle");

    private final NameCheck check = new NameCheck(new OsmProperties(Path.of("cache"), Duration.ofMinutes(1),
            List.of("filter"), Duration.ofMinutes(1), 10000, 250, GENERIC));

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

    private boolean fits(String ours, String theirs) {
        return check.fits(List.of(ours), List.of(theirs), REGION);
    }
}
