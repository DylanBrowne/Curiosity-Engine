package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The part of a page that comes from OpenStreetMap. */
class VisitIT extends ApiTestBase {

    @BeforeEach
    void aPlaceAndASnapshot() {
        graph.clear();
        graph.place("Q1", "A hall", 47.6, -122.3);
        graph.osmExtract("test", Instant.parse("2026-12-01T20:00:00Z"));
    }

    @Test
    void trustedMatchIsShown() throws Exception {
        mainFeature("https://hall.example/");
        graph.osmValue("n1", "addr_unit", "2B");

        assertThat(visit()).isEqualTo(JsonMapper.shared().readTree("""
                {
                  "name": "A name",
                  "address": {
                    "houseNumber": "1",
                    "street": "Main Street",
                    "unit": "2B",
                    "city": "Seattle",
                    "state": "WA",
                    "postcode": "98101"
                  },
                  "website": "https://hall.example/",
                  "wheelchair": "yes",
                  "snapshotAt": "2026-12-01T20:00:00Z",
                  "source": {
                    "name": "© OpenStreetMap contributors",
                    "url": "https://www.openstreetmap.org/node/1",
                    "license": "ODbL-1.0",
                    "licenseUrl": "https://www.openstreetmap.org/copyright"
                  }
                }
                """));
    }

    @Test
    void linkNotToBeShownIsHidden() throws Exception {
        graph.osmFeature("n1", "https://hall.example/");
        graph.osmLink("Q1", "n1", true, false);

        assertThat(visit().isNull()).isTrue();
    }

    @Test
    void sideFeatureIsNotShown() throws Exception {
        graph.osmFeature("n1", "https://hall.example/");
        graph.osmLink("Q1", "n1", true, false);
        graph.osmFeature("w2", "https://neighbour.example/");
        graph.osmLink("Q1", "w2", false, false);

        assertThat(visit().isNull()).isTrue();
    }

    @Test
    void addressNeedsAStreet() throws Exception {
        mainFeature("https://hall.example/");
        graph.osmValue("n1", "addr_street", null);

        JsonNode visit = visit();

        assertThat(visit.get("address").isNull()).isTrue();
        assertThat(visit.get("website").asString()).isEqualTo("https://hall.example/");
    }

    @Test
    void aStreetAloneIsAnAddress() throws Exception {
        mainFeature(null);
        for (String column : new String[] {"name", "wheelchair", "addr_housenumber", "addr_city", "addr_state",
                "addr_postcode"}) {
            graph.osmValue("n1", column, null);
        }

        JsonNode visit = visit();

        assertThat(visit.get("name").isNull()).isTrue();
        assertThat(visit.at("/address/street").asString()).isEqualTo("Main Street");
        assertThat(visit.at("/address/city").isNull()).isTrue();
    }

    @Test
    void wheelchairAccessAloneIsWorthShowing() throws Exception {
        mainFeature(null);
        graph.osmValue("n1", "addr_street", null);

        assertThat(visit().get("wheelchair").asString()).isEqualTo("yes");
    }

    /** The API shows a website as it is stored, so it relies on the schema to refuse anything that is not one. */
    @Test
    void onlyWebAddressesAreShown() {
        assertThatThrownBy(() -> graph.osmFeature("n1", "javascript:alert(1)"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void nothingToSayIsNull() throws Exception {
        mainFeature(null);
        graph.osmValue("n1", "wheelchair", null);
        graph.osmValue("n1", "addr_street", null);

        assertThat(visit().isNull()).isTrue();
    }

    @Test
    void oldestSnapshotCounts() throws Exception {
        mainFeature("https://hall.example/");
        graph.osmExtract("older", Instant.parse("2026-11-05T21:30:00Z"));
        graph.osmExtract("newer", Instant.parse("2026-12-20T21:30:00Z"));

        assertThat(visit().get("snapshotAt").asString()).isEqualTo("2026-11-05T21:30:00Z");
    }

    @Test
    void openingHoursAppearNowhere() throws Exception {
        mainFeature("https://hall.example/");

        assertThat(page()).contains("Main Street").doesNotContain("Mo-Su").doesNotContainIgnoringCase("opening");
    }

    private static void mainFeature(String website) {
        graph.osmFeature("n1", website);
        graph.osmLink("Q1", "n1", true, true);
    }

    private JsonNode visit() throws Exception {
        return JsonMapper.shared().readTree(page()).get("visit");
    }

    private String page() throws Exception {
        return mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }
}
