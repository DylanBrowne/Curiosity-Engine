package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class OsmTagFieldsTest {

    @ParameterizedTest
    @ValueSource(strings = {"https://a.org", "http://a.org/path?x=1", "HTTPS://a.org", "https://a.org/page;id=1"})
    void keepsWebAddresses(String url) {
        assertThat(OsmTagFields.from(Map.of("website", url)).website()).isEqualTo(url);
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "www.a.org", "https://a.org; https://b.org",
            "https://a.org;https://b.org", "https://a.org/;https://b.org",
            "https://a.org/x; HTTP://b.org", "ftp://a.org", "https:///path", "https:a.org", " "})
    void dropsOtherWebsites(String value) {
        assertThat(OsmTagFields.from(Map.of("website", value)).website()).isNull();
    }

    @Test
    void fallsBackToContactWebsite() {
        assertThat(OsmTagFields.from(Map.of("contact:website", "https://c.org")).website())
                .isEqualTo("https://c.org");
        assertThat(OsmTagFields.from(Map.of("website", "www.a.org", "contact:website", "https://c.org")).website())
                .isEqualTo("https://c.org");
        assertThat(OsmTagFields.from(Map.of("website", "https://a.org", "contact:website", "https://c.org"))
                .website()).isEqualTo("https://a.org");
    }

    @Test
    void twoAddressesFallBackToContactWebsite() {
        assertThat(OsmTagFields.from(Map.of("website", "https://a.org/;https://b.org",
                "contact:website", "https://c.org")).website()).isEqualTo("https://c.org");
    }

    @ParameterizedTest
    @ValueSource(strings = {"yes", "no", "limited", "designated"})
    void keepsKnownWheelchairValues(String value) {
        assertThat(OsmTagFields.from(Map.of("wheelchair", value)).wheelchair()).isEqualTo(value);
    }

    @Test
    void dropsOtherWheelchairValues() {
        assertThat(OsmTagFields.from(Map.of("wheelchair", "only")).wheelchair()).isNull();
    }

    @Test
    void readsAndTrimsEveryField() {
        OsmTagFields fields = OsmTagFields.from(Map.of(
                "name", "  Invented Hall ", "opening_hours", " Mo-Fr 09:00-17:00 ", "website", " https://a.org ",
                "wheelchair", " yes ", "addr:housenumber", " 1 ", "addr:street", " Nowhere Road ",
                "addr:unit", " B ", "addr:city", " Faketown ", "addr:state", " ZZ ", "addr:postcode", " 00000 "));

        assertThat(fields).isEqualTo(new OsmTagFields("Invented Hall", "Mo-Fr 09:00-17:00", "https://a.org",
                "yes", "1", "Nowhere Road", "B", "Faketown", "ZZ", "00000"));
    }

    @Test
    void blankAndAbsentAreNull() {
        OsmTagFields empty = new OsmTagFields(null, null, null, null, null, null, null, null, null, null);

        assertThat(OsmTagFields.from(Map.of())).isEqualTo(empty);
        assertThat(OsmTagFields.from(Map.of("name", "   ", "opening_hours", "", "addr:city", "\t")))
                .isEqualTo(empty);
    }

    @Test
    void currentNamesSplitAtSemicolons() {
        assertThat(OsmTagFields.currentNames(Map.of(
                "alt_name", " Second ; Third;; ", "name", "First", "official_name", "First", "bridge:name", "Span")))
                .containsExactly("First", "Second", "Third", "Span");
        assertThat(OsmTagFields.currentNames(Map.of("name", " ; "))).isEmpty();
    }

    @Test
    void oldNameIsNotACurrentName() {
        Map<String, String> tags = Map.of("name", "Now", "old_name", "Before; Earlier", "disused:name", "Closed");

        assertThat(OsmTagFields.currentNames(tags)).containsExactly("Now");
        assertThat(OsmTagFields.oldNames(tags)).containsExactly("Before", "Earlier", "Closed");
    }

    @Test
    void openingHoursAloneAreNoVisitInfo() {
        assertThat(OsmTagFields.from(Map.of("opening_hours", "24/7", "website", "www.a.org", "addr:city", "Faketown"))
                .hasVisitInfo()).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"website, https://a.org", "wheelchair, no", "addr:street, Nowhere Road"})
    void websiteWheelchairOrStreetIsVisitInfo(String key, String value) {
        assertThat(OsmTagFields.from(Map.of(key, value)).hasVisitInfo()).isTrue();
    }
}
