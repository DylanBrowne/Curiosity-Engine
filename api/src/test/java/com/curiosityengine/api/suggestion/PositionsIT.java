package com.curiosityengine.api.suggestion;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.json.JsonCompareMode;

/** Where all suggested places are, for the dots of the map. */
class PositionsIT extends ApiTestBase {

    private static final String POSITIONS = "/api/v1/suggestions/positions";

    @BeforeEach
    void emptyTheGraph() {
        graph.clear();
    }

    /** With and without a hook. A place that is not suggested may be somebody's home, so its position stays away. */
    @Test
    void everySuggestedPlaceAndNoOther() throws Exception {
        graph.place("Q1", "A hill", 47.7, -122.3);
        graph.suggestion("Q1");
        graph.place("Q2", "A rock", 48.5, -123.25);
        graph.suggestion("Q2", false);
        graph.place("Q3", "A home", 47.6, -122.4);
        graph.topic("Q4", "An architect");

        mvc.perform(get(POSITIONS))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().json("""
                        { "places": [ { "qid": "Q1", "lat": 47.7, "lon": -122.3 },
                                      { "qid": "Q2", "lat": 48.5, "lon": -123.25 } ] }
                        """, JsonCompareMode.STRICT));
    }

    /** More digits would only make the answer longer: a dot is wider than a meter on every map of the app. */
    @Test
    void positionsAreRoundedToAMeter() throws Exception {
        graph.place("Q1", "A hill", 47.658611111111, -122.350277777777);
        graph.suggestion("Q1");

        mvc.perform(get(POSITIONS))
                .andExpect(content().json("""
                        { "places": [ { "qid": "Q1", "lat": 47.65861, "lon": -122.35028 } ] }
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void withoutAnySuggestionIs503() throws Exception {
        graph.place("Q3", "A home", 47.6, -122.4);

        mvc.perform(get(POSITIONS))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("""
                        { "title": "Service Unavailable", "status": 503,
                          "detail": "There are no places to suggest at the moment. Try again later." }
                        """));
    }
}
