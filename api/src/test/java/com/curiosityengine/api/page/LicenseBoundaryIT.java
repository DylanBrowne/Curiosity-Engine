package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * OpenStreetMap data is under the ODbL, so it may not mix with the rest of a page (ADR 0004), and every part of a page
 * must say where it comes from. Both are checked on one page that has all its parts.
 */
class LicenseBoundaryIT extends ApiTestBase {

    /** Part of every text that only OpenStreetMap's tables hold. */
    private static final String MARKER = "osm-marker";

    /**
     * Every part of a page that has a source of its own, as a path into the JSON; {@code *} is each entry of a list.
     * The empty path is the page itself. A new part is one more line here, and its rows in {@link #fullPage}.
     */
    private static final List<String> SOURCED_PARTS = List.of(
            "",
            "/hook",
            "/summary",
            "/image",
            "/visit",
            "/music/*",
            "/books/*",
            "/connected/*",
            "/nearby/*/hook",
            "/trails/*/steps/*");

    @BeforeEach
    void fullPage() {
        graph.clear();
        graph.place("Q1", "A hall", 47.6, -122.3);
        graph.placeHook("Q1", "music", "An artist played here.");
        graph.summary("Q1", "A hall is a hall.");
        graph.image("Q1");
        graph.musicMoment("Q1", 1, null);
        graph.book("OL1W", "A book");
        graph.bookLink("Q1", "OL1W", "about_place", 1);
        markedFeature("Q1", "n1");
        // The items a page names are places with OpenStreetMap features of their own.
        graph.place("Q2", "A wing", 47.6, -122.3);
        graph.edge("Q2", "Q1", "part_of", "P361", null);
        markedFeature("Q2", "n2");
        graph.place("Q3", "A house", 47.601, -122.3);
        graph.suggestion("Q3", true);
        graph.placeHook("Q3", "written", "A house with a slide.");
        markedFeature("Q3", "n3");
        // A place two links away, so that the page has a trail.
        graph.place("Q4", "A tower", 47.61, -122.3);
        graph.edge("Q4", "Q2", "part_of", "P361", null);
        graph.suggestion("Q4");
        markedFeature("Q4", "n4");
        graph.osmExtract(MARKER + "-region", Instant.parse("2026-12-01T20:00:00Z"));
        graph.osmExtractUrl(MARKER + "-region", "https://" + MARKER + "-extract.example/");
    }

    @Test
    void openStreetMapDataIsOnlyUnderVisit() throws Exception {
        List<String> marked = new ArrayList<>();
        findMarked(page(), "", marked);

        assertThat(marked).containsExactlyInAnyOrder(
                "/visit/name",
                "/visit/address/houseNumber",
                "/visit/address/street",
                "/visit/address/unit",
                "/visit/address/city",
                "/visit/address/state",
                "/visit/address/postcode",
                "/visit/website",
                "/visit/source/url");
    }

    @Test
    void theLinkedItemsAreOnThePage() throws Exception {
        JsonNode page = page();

        // Else their OpenStreetMap data could not leak, whatever the code did.
        assertThat(page.at("/connected/0/item/qid").asString()).isEqualTo("Q2");
        assertThat(page.at("/nearby/0/item/qid").asString()).isEqualTo("Q3");
        assertThat(page.at("/trails/0/steps/1/item/qid").asString()).isEqualTo("Q4");
    }

    /** A neighbor's location is the item's, from Wikidata. The other request for neighbors has no {@code visit}. */
    @Test
    void neighborsHoldNoOpenStreetMapData() throws Exception {
        assertThat(page().at("/nearby/0/location").toString()).isEqualTo("{\"lat\":47.601,\"lon\":-122.3}");

        String other = mvc.perform(get("/api/v1/items/Q1/nearby"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(other).contains("\"Q3\"").doesNotContain(MARKER);
    }

    @Test
    void everyPartNamesItsSource() throws Exception {
        JsonNode page = page();

        for (String part : SOURCED_PARTS) {
            List<JsonNode> nodes = nodesAt(page, part);
            assertThat(nodes).as("part '%s'", part).isNotEmpty();
            for (JsonNode node : nodes) {
                for (String field : new String[] {"name", "url", "license"}) {
                    JsonNode value = node.at("/source/" + field);
                    assertThat(value.isString() && !value.asString().isBlank())
                            .as("%s of the source of '%s'", field, part)
                            .isTrue();
                }
            }
        }
    }

    /** A main feature that may be shown, with the marker in every column that takes free text. */
    private static void markedFeature(String qid, String featureId) {
        graph.osmFeature(featureId, "https://" + MARKER + "-website.example/");
        for (String column : new String[] {"name", "opening_hours", "addr_housenumber", "addr_street", "addr_unit",
                "addr_city", "addr_state", "addr_postcode"}) {
            graph.osmValue(featureId, column, MARKER + "-" + column);
        }
        graph.osmValue(featureId, "osm_url", "https://www.openstreetmap.org/" + MARKER);
        graph.osmLink(qid, featureId, true, true);
    }

    private JsonNode page() throws Exception {
        String body = mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        // Opening hours are never read, so not even visit may hold them.
        assertThat(body).doesNotContain(MARKER + "-opening_hours");
        return JsonMapper.shared().readTree(body);
    }

    /** Adds the path of every text value that holds the marker. */
    private static void findMarked(JsonNode node, String path, List<String> found) {
        if (node.isString() && node.asString().contains(MARKER)) {
            found.add(path);
        }
        if (node.isObject()) {
            node.properties().forEach(field -> findMarked(field.getValue(), path + "/" + field.getKey(), found));
        }
        if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                findMarked(node.get(i), path + "/" + i, found);
            }
        }
    }

    /** The nodes a path leads to. A part that is missing or an empty list gives none. */
    private static List<JsonNode> nodesAt(JsonNode page, String path) {
        List<JsonNode> nodes = List.of(page);
        for (String step : path.split("/")) {
            if (step.isEmpty()) {
                continue;
            }
            List<JsonNode> next = new ArrayList<>();
            for (JsonNode node : nodes) {
                if (step.equals("*")) {
                    node.forEach(next::add);
                } else if (node.hasNonNull(step)) {
                    next.add(node.get(step));
                }
            }
            nodes = next;
        }
        return nodes;
    }
}
