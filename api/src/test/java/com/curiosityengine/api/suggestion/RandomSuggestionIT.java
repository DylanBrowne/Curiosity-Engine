package com.curiosityengine.api.suggestion;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.RequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The position is always 47.6, -122.3. The places are north of it, or east where the two must not be confused. */
@ExtendWith(OutputCaptureExtension.class)
class RandomSuggestionIT extends ApiTestBase {

    private static final String HERE = "/api/v1/suggestions/random?lat=47.6&lon=-122.3";

    private static final String ANYWHERE = "/api/v1/suggestions/random";

    @MockitoSpyBean
    private SuggestionRepository suggestions;

    @Autowired
    private SuggestionService service;

    @BeforeEach
    void emptyTheGraph() {
        graph.clear();
    }

    /** A place that may be suggested. */
    private static void suggested(String qid, double lat, double lon) {
        graph.place(qid, "Place " + qid, lat, lon);
        graph.suggestion(qid);
    }

    @Test
    void withoutAPositionDistanceIsNull() throws Exception {
        suggested("Q1", 47.7, -122.3);

        JsonNode suggestion = ok(ANYWHERE);

        assertThat(suggestion.has("distanceKm")).isTrue();
        assertThat(suggestion.get("distanceKm").isNull()).isTrue();
        assertThat(suggestion.at("/place/qid").asString()).isEqualTo("Q1");
    }

    /** The page is the whole page, the same as the one of the item. */
    @Test
    void placeIsItsPage() throws Exception {
        suggested("Q1", 47.7, -122.3);
        graph.summary("Q1", "A hill is a hill.");

        JsonNode page = json(get("/api/v1/items/Q1"));

        assertThat(ok(ANYWHERE).get("place")).isEqualTo(page);
    }

    /** 0.1 degree of longitude is about 7.5 km here, and 0.1 degree of latitude about 11.1 km. */
    @Test
    void distanceIsInKilometersWithOneDecimal() throws Exception {
        suggested("Q1", 47.6, -122.2);

        assertThat(ok(HERE).get("distanceKm").asDouble()).isEqualTo(7.5);
    }

    @Test
    void onlySuggestedPlaces() throws Exception {
        graph.place("Q1", "Not suggested", 47.6, -122.3);
        suggested("Q2", 47.7, -122.3);
        Set<String> anywhere = new HashSet<>();
        Set<String> near = new HashSet<>();

        for (int i = 0; i < 20; i++) {
            anywhere.add(ok(ANYWHERE).at("/place/qid").asString());
            near.add(ok(HERE).at("/place/qid").asString());
        }

        assertThat(anywhere).containsExactly("Q2");
        assertThat(near).containsExactly("Q2");
    }

    /** One place of the two kinds is wanted, and all of that kind have the same chance. By chance it fails less than once
     * in a million runs. */
    @Test
    void theWantedGroupComesFirstAndIsEquallyLikely() {
        suggested("Q1", 47.6, -122.3);
        suggested("Q4", 48.6, -122.3);
        graph.place("Q2", "With a hook", 47.7, -122.3);
        graph.suggestion("Q2", true);
        graph.place("Q3", "With a hook, far away", 48.6, -122.3);
        graph.suggestion("Q3", true);
        for (Range range : new Range[] {new Range(null, null, null, null), new Range(47.6, -122.3, null, null)}) {
            for (boolean littleKnown : new boolean[] {false, true}) {
                Map<String, Integer> picks = new HashMap<>();

                for (int i = 0; i < 200; i++) {
                    picks.merge(suggestions.random(range, littleKnown).orElseThrow().qid(), 1, Integer::sum);
                }

                assertThat(picks).containsOnlyKeys(littleKnown ? Set.of("Q1", "Q4") : Set.of("Q2", "Q3"));
                assertThat(picks.values()).allSatisfy(count -> assertThat(count).isGreaterThanOrEqualTo(60));
            }
        }
    }

    @Test
    void withoutTheWantedGroupTheOtherAnswers() {
        graph.place("Q1", "With a hook", 47.6, -122.3);
        graph.suggestion("Q1", true);
        suggested("Q2", 48.6, -122.3);

        assertThat(suggestions.random(new Range(47.6, -122.3, null, 20.0), true).orElseThrow().qid()).isEqualTo("Q1");
        assertThat(suggestions.random(new Range(47.6, -122.3, 20.0, null), false).orElseThrow().qid()).isEqualTo("Q2");
    }

    /** The share is 0.25, so 75 of 300 on average. By chance it fails less than once in a million runs. */
    @Test
    void aboutAQuarterIsLittleKnown() {
        suggested("Q1", 47.6, -122.3);
        graph.place("Q2", "With a hook", 47.7, -122.3);
        graph.suggestion("Q2", true);
        int littleKnown = 0;

        for (int i = 0; i < 300; i++) {
            littleKnown += service.random(new Range(null, null, null, null)).place().qid().equals("Q1") ? 1 : 0;
        }

        assertThat(littleKnown).isBetween(36, 114);
    }

    @Test
    void withoutAHookInTheRangeAnyPlaceComes() {
        suggested("Q1", 47.6, -122.3);
        suggested("Q2", 47.7, -122.3);
        graph.place("Q3", "With a hook, but too far away", 48.6, -122.3);
        graph.suggestion("Q3", true);
        Set<String> picks = new HashSet<>();

        for (int i = 0; i < 40; i++) {
            picks.add(suggestions.random(new Range(47.6, -122.3, null, 20.0), false).orElseThrow().qid());
        }

        assertThat(picks).containsExactlyInAnyOrder("Q1", "Q2");
    }

    /** Fails by chance less than once in a million runs. */
    @Test
    void placesWithoutAHookAreEquallyLikely() {
        suggested("Q1", 47.6, -122.3);
        suggested("Q2", 47.7, -122.3);
        suggested("Q3", 48.6, -122.3);
        for (Range range : new Range[] {new Range(null, null, null, null), new Range(47.6, -122.3, null, null)}) {
            Map<String, Integer> picks = new HashMap<>();

            for (int i = 0; i < 300; i++) {
                picks.merge(suggestions.random(range, false).orElseThrow().qid(), 1, Integer::sum);
            }

            assertThat(picks).containsOnlyKeys("Q1", "Q2", "Q3");
            assertThat(picks.values()).allSatisfy(count -> assertThat(count).isGreaterThanOrEqualTo(50));
        }
    }

    @Test
    void pickAndPageSeeOneGraph() throws Exception {
        suggested("Q1", 47.7, -122.3);
        doAnswer(invocation -> {
            Object pick = invocation.callRealMethod();
            graph.inOneTransaction(() -> {
                graph.clear();
                suggested("Q2", 47.8, -122.3);
            });
            return pick;
        }).doCallRealMethod().when(suggestions).random(eq(new Range(47.6, -122.3, null, null)), anyBoolean());

        JsonNode old = ok(HERE);
        JsonNode next = ok(HERE);

        assertThat(old.at("/place/qid").asString()).isEqualTo("Q1");
        assertThat(old.at("/place/label").asString()).isEqualTo("Place Q1");
        assertThat(old.get("distanceKm").asDouble()).isEqualTo(11.1);
        assertThat(next.at("/place/qid").asString()).isEqualTo("Q2");
    }

    /** The distance is compared as it is, and not as the answer shows it. */
    @Test
    void bothEndsBelongToTheRange() {
        suggested("Q1", 47.7, -122.3);
        double km = suggestions.random(new Range(47.6, -122.3, null, null), false).orElseThrow().km();
        assertThat(km).isNotEqualTo(Math.round(km * 10) / 10.0);

        assertThat(service.random(new Range(47.6, -122.3, km, km)).place().qid()).isEqualTo("Q1");
        assertThat(suggestions.random(new Range(47.6, -122.3, Math.nextUp(km), null), false)).isEmpty();
        assertThat(suggestions.random(new Range(47.6, -122.3, null, Math.nextDown(km)), false)).isEmpty();
    }

    /** Q1 is 0 km away, Q2 about 11 km and Q3 about 111 km. */
    @ParameterizedTest
    @CsvSource({
            "&maxKm=1,           Q1",
            "&minKm=50,          Q3",
            "&minKm=5&maxKm=20,  Q2",
    })
    void oneEndIsEnough(String range, String only) throws Exception {
        suggested("Q1", 47.6, -122.3);
        suggested("Q2", 47.7, -122.3);
        suggested("Q3", 48.6, -122.3);

        for (int i = 0; i < 10; i++) {
            assertThat(ok(HERE + range).at("/place/qid").asString()).isEqualTo(only);
        }
    }

    /** An empty parameter is one that was not given. */
    @Test
    void emptyParametersAreMissingOnes() throws Exception {
        suggested("Q1", 47.7, -122.3);

        assertThat(ok(ANYWHERE + "?lat=&lon=&minKm=&maxKm=").get("distanceKm").isNull()).isTrue();
        assertThat(ok(HERE + "&minKm=&maxKm=").get("distanceKm").asDouble()).isEqualTo(11.1);
    }

    /**
     * Q1 is 11.12 km away and Q2 111.2 km. The distance in the text is rounded away from the range, so that a range
     * that reaches it holds the place.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            &maxKm=2            | No place within 2 km of this position. The closest one is 11.2 km away.
            &maxKm=11.1         | No place within 11.1 km of this position. The closest one is 11.2 km away.
            &minKm=200          | No place at least 200 km from this position. The farthest one is 111.1 km away.
            &minKm=111.25       | No place at least 111.25 km from this position. The farthest one is 111.1 km away.
            &minKm=20&maxKm=30  | No place between 20 and 30 km from this position. The one closest to that range is \
            11.1 km away.
            &minKm=50.5&maxKm=60 | No place between 50.5 and 60 km from this position. The one closest to that range is \
            11.1 km away.
            &minKm=90&maxKm=100 | No place between 90 and 100 km from this position. The one closest to that range is \
            111.2 km away.
            &maxKm=0            | No place within 0 km of this position. The closest one is 11.2 km away.
            """)
    void emptyRangeSaysHowFarTheClosestIs(String range, String detail) throws Exception {
        suggested("Q1", 47.7, -122.3);
        suggested("Q2", 48.6, -122.3);
        graph.place("Q3", "Not suggested", 47.6, -122.3);

        mvc.perform(get(HERE + range))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"title": "Not Found", "status": 404, "detail": "%s"}
                        """.formatted(detail), JsonCompareMode.STRICT));
    }

    @ParameterizedTest
    @CsvSource({"''", "?lat=47.6&lon=-122.3", "?lat=47.6&lon=-122.3&maxKm=5"})
    void emptyGraphIs503(String query, CapturedOutput output) throws Exception {
        graph.place("Q1", "Not suggested", 47.6, -122.3);

        mvc.perform(get(ANYWHERE + query))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {
                          "title": "Service Unavailable",
                          "status": 503,
                          "detail": "There are no places to suggest at the moment. Try again later."
                        }
                        """, JsonCompareMode.STRICT));

        // A build went wrong, so somebody should see it. Nothing of the request follows the text on its line.
        assertThat(output.getAll().lines().filter(line -> line.contains("No place may be suggested")))
                .singleElement()
                .asString()
                .endsWith("No place may be suggested. Check the last build of the graph.");
    }

    @Test
    void answerIsNotCached() throws Exception {
        suggested("Q1", 47.7, -122.3);

        mvc.perform(get(ANYWHERE)).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(HERE)).andExpect(header().string("Cache-Control", "no-store"));
    }

    /** The whole body, so that no field repeats what was sent. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ?lat=NaN&lon=-122.3              | The parameter 'lat' must be a finite number.
            ?lat=47.6&lon=Infinity           | The parameter 'lon' must be a finite number.
            ?lat=47.6&lon=-122.3&maxKm=Infinity | The parameter 'maxKm' must be a finite number.
            ?lat=abc&lon=-122.3              | The parameter 'lat' must be a number.
            ?lat=47.6&lon=abc                | The parameter 'lon' must be a number.
            ?lat=47.6&lon=-122.3&minKm=abc   | The parameter 'minKm' must be a number.
            ?lat=47.6&lon=-122.3&maxKm=abc   | The parameter 'maxKm' must be a number.
            ?lat=47,6&lon=-122.3             | The parameter 'lat' must be a number.
            ?lat=47.6&maxKm=abc              | The parameter 'maxKm' must be a number.
            ?lat=47.6                        | The parameters 'lat' and 'lon' belong together. Give both or neither.
            ?lat=91&lon=-122.3               | The parameter 'lat' must be between -90 and 90.
            ?lat=47.6&lon=181                | The parameter 'lon' must be between -180 and 180.
            ?lat=47.6&lon=-122.3&minKm=-1    | The parameter 'minKm' must not be negative.
            ?maxKm=5                         | A distance range needs a position. Give 'lat' and 'lon' with it.
            ?lat=47.6&lon=-122.3&minKm=2&maxKm=1 | The parameter 'minKm' must not be greater than 'maxKm'.
            """)
    void numbersThatMakeNoSenseAreRefused(String query, String detail) throws Exception {
        suggested("Q1", 47.7, -122.3);

        mvc.perform(get(ANYWHERE + query))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        {"title": "Bad Request", "status": 400, "detail": "%s"}
                        """.formatted(detail), JsonCompareMode.STRICT));
    }

    /** Errors that are older than this request, ours and Spring's. */
    @Test
    void noErrorIsCached() throws Exception {
        mvc.perform(get("/api/v1/items/Q9"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/v1/items/nine"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get("/api/v1/nothing"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value(404));
    }

    private JsonNode ok(String address) throws Exception {
        return json(get(address));
    }

    private JsonNode json(RequestBuilder request) throws Exception {
        return JsonMapper.shared().readTree(mvc.perform(request)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
    }
}
