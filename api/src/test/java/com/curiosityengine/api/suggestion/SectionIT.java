package com.curiosityengine.api.suggestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.DiscoveryProperties;
import com.curiosityengine.api.support.ApiTestBase;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.json.JsonCompareMode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The section of most requests reaches from -122.4 to -122.2 and from 47.5 to 47.7, so one of its 4 by 4 fields is 0.05
 * degrees wide and high.
 */
class SectionIT extends ApiTestBase {

    private static final String ALL = "/api/v1/suggestions";

    private static final String SECTION = ALL + "?west=-122.4&south=47.5&east=-122.2&north=47.7";

    /** So often that an answer which only sometimes breaks a rule does not get through. */
    private static final int TIMES = 20;

    @Autowired
    private JdbcClient jdbc;

    @BeforeEach
    void emptyTheGraph() {
        graph.clear();
    }

    @Test
    void sixWithAHookAndTwoWithout() throws Exception {
        withAHook(100, 12, 47.6, -122.3);
        littleKnown(200, 12, 47.6, -122.3);

        for (int i = 0; i < TIMES; i++) {
            List<JsonNode> places = places(ok(SECTION));

            assertThat(places).hasSize(8);
            assertThat(places).filteredOn(place -> place.get("hook").isNull()).hasSize(2);
        }
    }

    @Test
    void howManyAreLittleKnownIsASetting() {
        withAHook(100, 12, 47.6, -122.3);
        littleKnown(200, 12, 47.6, -122.3);

        assertThat(littleKnownWithShare(0)).isZero();
        assertThat(littleKnownWithShare(0.5)).isEqualTo(4);
        assertThat(littleKnownWithShare(1)).isEqualTo(8);
    }

    /** The places without a hook have the IDs from Q200 on. */
    private long littleKnownWithShare(double share) {
        List<String> qids = new SectionRepository(jdbc, new DiscoveryProperties(share))
                .pick(new Section(-122.4, 47.5, -122.2, 47.7), null, List.of())
                .qids();
        assertThat(qids).hasSize(8);
        return qids.stream().filter(qid -> qid.startsWith("Q2")).count();
    }

    @Test
    void oneKindFillsInForTheOther() throws Exception {
        withAHook(100, 10, 47.6, -122.3);
        assertThat(places(ok(SECTION))).hasSize(8);

        littleKnown(200, 1, 47.6, -122.3);
        assertThat(places(ok(SECTION))).hasSize(8).filteredOn(place -> place.get("hook").isNull()).hasSize(1);

        graph.clear();
        littleKnown(200, 10, 47.6, -122.3);
        assertThat(places(ok(SECTION))).hasSize(8);
    }

    /** The crowd does not push out the ones that stand alone. */
    @Test
    void everyFieldGetsItsTurn() throws Exception {
        withAHook(100, 20, 47.51, -122.39);
        withAHook(201, 1, 47.56, -122.34);
        withAHook(202, 1, 47.61, -122.29);
        withAHook(203, 1, 47.66, -122.24);
        withAHook(204, 1, 47.51, -122.24);
        withAHook(205, 1, 47.66, -122.39);

        for (int i = 0; i < TIMES; i++) {
            assertThat(qids(ok(SECTION))).hasSize(8).contains("Q201", "Q202", "Q203", "Q204", "Q205");
        }
    }

    /**
     * There are more fields than places, so their order is random. One field is left out of an answer half of the time,
     * so by chance this fails less than once in a billion runs.
     */
    @Test
    void noFieldIsAlwaysLast() throws Exception {
        for (int field = 0; field < 16; field++) {
            withAHook(100 + field, 1, 47.525 + (field / 4) * 0.05, -122.375 + (field % 4) * 0.05);
        }
        Set<String> seen = new HashSet<>();

        for (int i = 0; i < 40; i++) {
            seen.addAll(qids(ok(SECTION)));
        }

        assertThat(seen).hasSize(16);
    }

    @Test
    void edgesBelongToTheSection() throws Exception {
        withAHook(100, 1, 47.5, -122.4);
        withAHook(200, 1, 47.7, -122.2);
        withAHook(300, 1, 47.7001, -122.3);

        JsonNode answer = ok(SECTION);

        assertThat(qids(answer)).containsExactlyInAnyOrder("Q100", "Q200");
        assertThat(answer.get("total").asInt()).isEqualTo(2);
    }

    @Test
    void onlySuggestedPlaces() throws Exception {
        graph.place("Q1", "Not suggested", 47.6, -122.3);
        littleKnown(200, 1, 47.6, -122.3);

        JsonNode answer = ok(SECTION);

        assertThat(qids(answer)).containsExactly("Q200");
        assertThat(answer.get("total").asInt()).isEqualTo(1);
        assertThat(answer.get("remaining").asInt()).isZero();
    }

    @Test
    void countsWhatIsThere() throws Exception {
        withAHook(100, 12, 47.6, -122.3);

        JsonNode many = ok(SECTION);

        assertThat(many.get("total").asInt()).isEqualTo(12);
        assertThat(many.get("remaining").asInt()).isEqualTo(4);

        graph.clear();
        withAHook(100, 3, 47.6, -122.3);

        JsonNode few = ok(SECTION);

        assertThat(few.get("total").asInt()).isEqualTo(3);
        assertThat(few.get("remaining").asInt()).isZero();
        assertThat(places(few)).hasSize(3);
    }

    @Test
    void withoutSidesEveryPlaceCounts() throws Exception {
        withAHook(100, 1, 46.9, -123.2);
        littleKnown(200, 1, 48.4, -121.9);

        JsonNode answer = ok(ALL);

        assertThat(qids(answer)).containsExactlyInAnyOrder("Q100", "Q200");
        assertThat(answer.get("total").asInt()).isEqualTo(2);
    }

    /** The smallest section that holds them has no width and no height. */
    @Test
    void placesAtOnePointNeedNoWidth() throws Exception {
        withAHook(100, 3, 47.6, -122.3);

        assertThat(qids(ok(ALL))).containsExactlyInAnyOrder("Q100", "Q101", "Q102");
    }

    @Test
    void emptySectionIsAnEmptyList() throws Exception {
        withAHook(100, 1, 48.4, -121.9);

        mvc.perform(get(SECTION))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"places": [], "total": 0, "remaining": 0}
                        """, JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @CsvSource({"''", "?west=-122.4&south=47.5&east=-122.2&north=47.7"})
    void withoutAnySuggestionIs503(String query) throws Exception {
        graph.place("Q1", "Not suggested", 47.6, -122.3);

        mvc.perform(get(ALL + query))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {
                          "title": "Service Unavailable",
                          "status": 503,
                          "detail": "There are no places to suggest at the moment. Try again later."
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void aCardHasEverythingToShow() throws Exception {
        graph.place("Q1", "A hill", 47.6, -122.3);
        graph.description("Q1", "hill in Seattle");
        graph.suggestion("Q1", true);
        graph.placeHook("Q1", "written", "A reason to go.");
        graph.image("Q1");

        mvc.perform(get(SECTION))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {
                          "places": [{
                            "qid": "Q1",
                            "label": "A hill",
                            "description": "hill in Seattle",
                            "location": {"lat": 47.6, "lon": -122.3},
                            "hook": {
                              "kind": "written",
                              "text": "A reason to go.",
                              "source": {"name": "Wikipedia", "url": "https://example.org/Q1",
                                         "license": "CC-BY-SA-4.0",
                                         "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/"}
                            },
                            "image": {
                              "thumbUrl": "https://upload.wikimedia.org/thumb/Q1.jpg",
                              "originalUrl": "https://upload.wikimedia.org/Q1.jpg",
                              "artist": "A photographer",
                              "credit": "Own work",
                              "attributionRequired": true,
                              "source": {"name": "Wikimedia Commons",
                                         "url": "https://commons.wikimedia.org/wiki/File:Q1.jpg",
                                         "license": "CC BY-SA 4.0",
                                         "licenseUrl": "https://creativecommons.org/licenses/by-sa/4.0/"}
                            },
                            "source": {"name": "Wikidata", "url": "https://www.wikidata.org/wiki/Q1",
                                       "license": "CC0-1.0",
                                       "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"}
                          }],
                          "total": 1,
                          "remaining": 0
                        }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void missingPartsAreNull() throws Exception {
        littleKnown(200, 1, 47.6, -122.3);

        JsonNode place = places(ok(SECTION)).getFirst();

        for (String field : List.of("description", "hook", "image")) {
            assertThat(place.has(field)).as(field).isTrue();
            assertThat(place.get(field).isNull()).as(field).isTrue();
        }
    }

    @Test
    void answerIsNotCached() throws Exception {
        withAHook(100, 1, 47.6, -122.3);

        mvc.perform(get(SECTION)).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(ALL)).andExpect(header().string("Cache-Control", "no-store"));
    }

    /** The whole body, so that no field repeats what was sent. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ?west=abc&south=47.5&east=-122.2&north=47.7  | The parameter 'west' must be a number.
            ?west=-122.4&south=47.5&east=-122.2&north=47,7 | The parameter 'north' must be a number.
            ?west=-122.4                                 | The parameters 'west', 'south', 'east' and 'north' belong \
            together. Give all or none.
            ?west=-122.2&south=47.5&east=-122.4&north=47.7 | The parameter 'west' must be less than 'east'.
            """)
    void wrongSidesAre400(String query, String detail) throws Exception {
        withAHook(100, 1, 47.6, -122.3);

        mvc.perform(get(ALL + query))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"title": "Bad Request", "status": 400, "detail": "%s"}
                        """.formatted(detail), JsonCompareMode.STRICT));
    }

    @Test
    void shownPlacesDoNotComeAgain() throws Exception {
        withAHook(100, 16, 47.6, -122.3);
        littleKnown(200, 4, 47.6, -122.3);
        List<String> shown = new ArrayList<>();
        List<Integer> sizes = new ArrayList<>();
        List<Integer> remaining = new ArrayList<>();

        for (int request = 0; request < 3; request++) {
            JsonNode answer = ok(SECTION + "&exclude=" + String.join(",", shown));
            shown.addAll(qids(answer));
            sizes.add(qids(answer).size());
            remaining.add(answer.get("remaining").asInt());
            assertThat(answer.get("total").asInt()).isEqualTo(20);
        }

        assertThat(sizes).containsExactly(8, 8, 4);
        assertThat(shown).doesNotHaveDuplicates();
        assertThat(remaining).containsExactly(12, 4, 0);
    }

    @Test
    void everythingShownIsAnEmptyList() throws Exception {
        withAHook(100, 3, 47.6, -122.3);

        mvc.perform(get(SECTION + "&exclude=Q100,Q101,Q102"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"places": [], "total": 3, "remaining": 0}
                        """, JsonCompareMode.STRICT));
    }

    /** IDs from outside the section, or that the graph no longer has, leave the count alone. */
    @Test
    void foreignIdsDoNotCount() throws Exception {
        withAHook(100, 10, 47.6, -122.3);
        withAHook(200, 1, 48.4, -121.9);

        JsonNode answer = ok(SECTION + "&exclude=Q100,Q200,Q999999");

        assertThat(places(answer)).hasSize(8);
        assertThat(answer.get("total").asInt()).isEqualTo(10);
        assertThat(answer.get("remaining").asInt()).isEqualTo(1);
    }

    @Test
    void wantedPlaceComesFirst() throws Exception {
        withAHook(100, 20, 47.6, -122.3);
        littleKnown(200, 1, 47.6, -122.3);

        for (int i = 0; i < TIMES; i++) {
            List<String> qids = qids(ok(SECTION + "&include=Q200"));

            assertThat(qids).hasSize(8).doesNotHaveDuplicates();
            assertThat(qids.getFirst()).isEqualTo("Q200");
        }
    }

    @Test
    void wantedPlaceComesWhateverTheShare() {
        withAHook(100, 20, 47.6, -122.3);
        littleKnown(200, 1, 47.6, -122.3);
        var sections = new SectionRepository(jdbc, new DiscoveryProperties(0));

        for (int i = 0; i < TIMES; i++) {
            List<String> qids = sections.pick(new Section(-122.4, 47.5, -122.2, 47.7), "Q200", List.of()).qids();

            assertThat(qids).hasSize(8);
            assertThat(qids.getFirst()).isEqualTo("Q200");
        }
    }

    /** The wanted place is one of the 8, so it takes the turn of one of its own kind. */
    @Test
    void wantedPlaceCountsAsOneOfItsKind() throws Exception {
        withAHook(100, 12, 47.6, -122.3);
        littleKnown(200, 12, 47.6, -122.3);

        for (String wanted : List.of("Q100", "Q200")) {
            for (int i = 0; i < TIMES; i++) {
                List<JsonNode> places = places(ok(SECTION + "&include=" + wanted));

                assertThat(places).hasSize(8);
                assertThat(places).filteredOn(place -> place.get("hook").isNull()).hasSize(2);
            }
        }
    }

    /**
     * Every field has one of each kind, so all of them have the first turn of their field. Only its place in the order of
     * its kind makes the wanted one count among the 2.
     */
    @Test
    void wantedPlaceKeepsTheMixWhenEveryFieldHasBothKinds() throws Exception {
        for (int field = 0; field < 16; field++) {
            double lat = 47.525 + (field / 4) * 0.05;
            double lon = -122.375 + (field % 4) * 0.05;
            withAHook(100 + field, 1, lat, lon);
            littleKnown(200 + field, 1, lat, lon);
        }

        for (int i = 0; i < TIMES; i++) {
            JsonNode answer = ok(SECTION + "&include=Q200");

            assertThat(qids(answer)).hasSize(8).doesNotHaveDuplicates();
            assertThat(qids(answer).getFirst()).isEqualTo("Q200");
            assertThat(places(answer)).filteredOn(place -> place.get("hook").isNull()).hasSize(2);
        }
    }

    /** "Show on the map" for a place that was already shown. */
    @Test
    void includeWinsOverExclude() throws Exception {
        withAHook(100, 10, 47.6, -122.3);

        JsonNode answer = ok(SECTION + "&include=Q100&exclude=Q100,Q101");

        assertThat(qids(answer)).hasSize(8).doesNotContain("Q101");
        assertThat(qids(answer).getFirst()).isEqualTo("Q100");
        assertThat(answer.get("total").asInt()).isEqualTo(10);
        assertThat(answer.get("remaining").asInt()).isEqualTo(1);
    }

    /** Not suggested, outside the section, or unknown. */
    @ParameterizedTest
    @CsvSource({"Q1", "Q200", "Q999999"})
    void unsuitableWantedPlaceIsIgnored(String wanted) throws Exception {
        graph.place("Q1", "Not suggested", 47.6, -122.3);
        withAHook(100, 3, 47.6, -122.3);
        withAHook(200, 1, 48.4, -121.9);

        JsonNode answer = ok(SECTION + "&include=" + wanted);

        assertThat(qids(answer)).containsExactlyInAnyOrder("Q100", "Q101", "Q102");
        assertThat(answer.get("total").asInt()).isEqualTo(3);
        assertThat(answer.get("remaining").asInt()).isZero();
    }

    /** The sides are checked first, then the IDs, and no text repeats what was sent. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ?include=x                      | The parameter 'include' must be an item ID: a Q and a number, for \
            example Q5317.
            ?exclude=Q1,47.6123456          | The parameter 'exclude' must hold item IDs, separated by commas. An \
            item ID is a Q and a number, for example Q5317.
            ?west=-122.4&include=x          | The parameters 'west', 'south', 'east' and 'north' belong together. \
            Give all or none.
            """)
    void wrongIdsAre400(String query, String detail) throws Exception {
        withAHook(100, 1, 47.6, -122.3);

        mvc.perform(get(ALL + query))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"title": "Bad Request", "status": 400, "detail": "%s"}
                        """.formatted(detail), JsonCompareMode.STRICT));
    }

    /** {@code count} places at one spot, with QIDs that count up from {@code firstId}. */
    private static void withAHook(int firstId, int count, double lat, double lon) {
        for (int id = firstId; id < firstId + count; id++) {
            graph.place("Q" + id, "Place " + id, lat, lon);
            graph.suggestion("Q" + id, true);
            graph.placeHook("Q" + id, "written", "Reason " + id);
        }
    }

    private static void littleKnown(int firstId, int count, double lat, double lon) {
        for (int id = firstId; id < firstId + count; id++) {
            graph.place("Q" + id, "Place " + id, lat, lon);
            graph.suggestion("Q" + id);
        }
    }

    private JsonNode ok(String address) throws Exception {
        return JsonMapper.shared().readTree(mvc.perform(get(address))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    }

    private static List<JsonNode> places(JsonNode answer) {
        List<JsonNode> places = new ArrayList<>();
        answer.get("places").forEach(places::add);
        return places;
    }

    private static List<String> qids(JsonNode answer) {
        return places(answer).stream().map(place -> place.get("qid").asString()).toList();
    }
}
