package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class SourcesTest {

    private static final String CC0 = "https://creativecommons.org/publicdomain/zero/1.0/";
    private static final String CC_BY_SA = "https://creativecommons.org/licenses/by-sa/4.0/";

    @Test
    void everyLicenseHasAnAddress() {
        assertThat(Sources.wikidata("Q1", "CC0-1.0"))
                .isEqualTo(new Source("Wikidata", "https://www.wikidata.org/wiki/Q1", "CC0-1.0", CC0));
        assertThat(Sources.wikipedia("u", "CC-BY-SA-4.0"))
                .isEqualTo(new Source("Wikipedia", "u", "CC-BY-SA-4.0", CC_BY_SA));
        assertThat(Sources.musicBrainz("u", "CC0-1.0"))
                .isEqualTo(new Source("MusicBrainz", "u", "CC0-1.0", CC0));
        assertThat(Sources.commons("u", "Public domain", null))
                .isEqualTo(new Source("Wikimedia Commons", "u", "Public domain", null));
    }

    @Test
    void licenseWithoutATextToLinkHasNoAddress() {
        assertThat(Sources.openLibrary("u", "none-named"))
                .isEqualTo(new Source("Open Library", "u", "none-named", null));
        assertThat(Sources.wikipedia("u", "unknown").licenseUrl()).isNull();
    }
}
