package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.DiscoveryProperties;
import com.curiosityengine.api.support.ApiTestBase;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.json.JsonCompareMode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The page is always the one of Q1, at 47.6, -122.3. The places are north of it: 0.001 degree is about 111 m. */
class NearbyIT extends ApiTestBase {

    /** So often that a list which only sometimes breaks a rule does not get through. */
    private static final int TIMES = 20;

    @Autowired
    private PageService pages;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private EdgeRepository edges;

    @Autowired
    private ContentRepository content;

    @BeforeEach
    void aPlace() {
        graph.clear();
        graph.place("Q1", "The place of the page", 47.6, -122.3);
    }

    @Test
    void sixWithAHookAndTwoWithout() {
        withAHook(100, 12, 0.5);
        littleKnown(200, 12, 0.5);

        for (int i = 0; i < TIMES; i++) {
            List<Neighbor> nearby = nearby();

            assertThat(nearby).hasSize(8);
            assertThat(nearby).filteredOn(neighbor -> neighbor.hook() == null).hasSize(2);
        }
    }

    @Test
    void howManyAreLittleKnownIsASetting() {
        withAHook(100, 12, 0.5);
        littleKnown(200, 12, 0.5);

        assertThat(littleKnownWithShare(0)).isZero();
        assertThat(littleKnownWithShare(0.5)).isEqualTo(4);
        assertThat(littleKnownWithShare(1)).isEqualTo(8);
    }

    private long littleKnownWithShare(double share) {
        List<Neighbor> nearby = new NearbyRepository(jdbc, edges, content, new DiscoveryProperties(share))
                .nearby("Q1", List.of())
                .places();
        assertThat(nearby).hasSize(8);
        return nearby.stream().filter(neighbor -> neighbor.hook() == null).count();
    }

    /** Four places are farther away, one in each kilometer. All of them come before a second one from the first. */
    @Test
    void oneOfEachKilometerFirst() {
        withAHook(100, 12, 0.5);
        withAHook(300, 1, 1.5);
        withAHook(400, 1, 2.5);
        withAHook(500, 1, 3.5);
        withAHook(600, 1, 4.5);

        for (int i = 0; i < TIMES; i++) {
            assertThat(qids(nearby())).hasSize(8).contains("Q300", "Q400", "Q500", "Q600");
        }
    }

    /** Not everybody shall see the same, also from the same place. */
    @Test
    void differsBetweenRequests() {
        withAHook(100, 12, 0.5);
        Set<Set<String>> seen = new HashSet<>();

        for (int i = 0; i < TIMES; i++) {
            seen.add(Set.copyOf(qids(nearby())));
        }

        assertThat(seen).hasSizeGreaterThan(1);
    }

    @Test
    void isShownClosestFirst() {
        withAHook(100, 1, 4.5);
        littleKnown(200, 1, 2.5);
        withAHook(300, 1, 0.5);

        assertThat(qids(nearby())).containsExactly("Q300", "Q200", "Q100");
        assertThat(nearby()).isSortedAccordingTo(Comparator.comparingInt(Neighbor::distanceMeters));
        assertThat(nearby().getFirst().distanceMeters()).isBetween(490, 510);
    }

    /** A place at the very same spot belongs to the first kilometer. */
    @Test
    void placeAtTheSameSpotIsNearby() {
        withAHook(100, 1, 0);

        assertThat(nearby()).singleElement().extracting(Neighbor::distanceMeters).isEqualTo(0);
    }

    @Test
    void nothingWithinFiveKilometersIsAnEmptyList() throws Exception {
        withAHook(100, 1, 5.1);

        mvc.perform(get("/api/v1/items/Q1")).andExpect(status().isOk()).andExpect(jsonPath("$.nearby").isEmpty());
    }

    @Test
    void oneGroupFillsInForTheOther() {
        withAHook(100, 10, 0.5);
        assertThat(nearby()).hasSize(8);

        littleKnown(200, 1, 0.5);
        assertThat(nearby()).hasSize(8).filteredOn(neighbor -> neighbor.hook() == null).hasSize(1);

        graph.clear();
        graph.place("Q1", "The place of the page", 47.6, -122.3);
        littleKnown(200, 10, 0.5);
        assertThat(nearby()).hasSize(8);
    }

    /** Such as a school. It has a page, and that page leads on. */
    @Test
    void aPlaceThatIsNotSuggestedIsNoNeighborButHasSome() {
        graph.place("Q2", "A school", 47.601, -122.3);
        graph.edge("Q1", "Q2", "nearby", null, 111.0);
        graph.suggestion("Q1");

        assertThat(nearby()).isEmpty();
        assertThat(qids(pages.page("Q2").nearby())).containsExactly("Q1");
    }

    @Test
    void aTopicHasNone() {
        graph.topic("Q2", "An architect");
        withAHook(100, 1, 0.5);

        assertThat(pages.page("Q2").nearby()).isEmpty();
    }

    @Test
    void neighborsCarryTheirHookWithItsSource() {
        withAHook(100, 1, 0.5);

        assertThat(nearby()).singleElement().extracting(Neighbor::hook).isEqualTo(new Hook("written", "Reason 100",
                Sources.hook("written", "https://example.org/Q100", "CC-BY-SA-4.0")));
    }

    /** The page differs each time, so nobody may keep it for the next one who asks. */
    @Test
    void pageIsNotStored() throws Exception {
        mvc.perform(get("/api/v1/items/Q1")).andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void otherPlacesNearby() throws Exception {
        withAHook(100, 16, 0.5);
        littleKnown(200, 4, 0.5);
        List<String> first = qids(nearby());

        JsonNode other = json("/api/v1/items/Q1/nearby?exclude=" + String.join(",", first));

        assertThat(qids(other)).hasSize(8).doesNotHaveDuplicates().doesNotContainAnyElementsOf(first);
        assertThat(other.path("total").asInt()).isEqualTo(20);
        assertThat(other.path("remaining").asInt()).isEqualTo(4);
    }

    @Test
    void theLastOnesAndThenNone() {
        withAHook(100, 10, 0.5);
        List<String> shown = new ArrayList<>();

        NearbyPlaces first = pages.nearby("Q1", shown);
        assertThat(first.places()).hasSize(8);
        assertThat(first.total()).isEqualTo(10);
        assertThat(first.remaining()).isEqualTo(2);

        shown.addAll(qids(first.places()));
        NearbyPlaces last = pages.nearby("Q1", shown);
        assertThat(last.places()).hasSize(2);
        assertThat(last.total()).isEqualTo(10);
        assertThat(last.remaining()).isZero();

        shown.addAll(qids(last.places()));
        assertThat(pages.nearby("Q1", shown)).isEqualTo(new NearbyPlaces(List.of(), 10, 0));
    }

    /** The app also sends places that it has shown elsewhere, or that a newer build no longer has. */
    @Test
    void idsThatAreNotNearbyDoNotCount() {
        withAHook(100, 10, 0.5);
        withAHook(300, 1, 5.1);

        NearbyPlaces other = pages.nearby("Q1", List.of("Q1", "Q300", "Q999"));

        assertThat(other.total()).isEqualTo(10);
        assertThat(other.remaining()).isEqualTo(2);
    }

    @Test
    void otherPlacesOfAnUnknownItemAre404() throws Exception {
        String page = mvc.perform(get("/api/v1/items/Q404")).andReturn().getResponse().getContentAsString();

        String other = mvc.perform(get("/api/v1/items/Q404/nearby"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType("application/problem+json"))
                .andReturn().getResponse().getContentAsString();

        // Only the address of the request differs.
        assertThat(other).isEqualTo(page.replace("/api/v1/items/Q404", "/api/v1/items/Q404/nearby"));
    }

    @Test
    void otherPlacesOfATopicAreNone() throws Exception {
        graph.topic("Q2", "An architect");
        withAHook(100, 1, 0.5);

        mvc.perform(get("/api/v1/items/Q2/nearby"))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"places": [], "total": 0, "remaining": 0}
                        """, JsonCompareMode.STRICT));
    }

    @Test
    void otherPlacesAreNotCached() throws Exception {
        mvc.perform(get("/api/v1/items/Q1/nearby")).andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void wrongIdsAre400() throws Exception {
        mvc.perform(get("/api/v1/items/Q1/nearby?exclude=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("The parameter 'exclude' must hold item IDs, separated by "
                        + "commas. An item ID is a Q and a number, for example Q5317."));
        mvc.perform(get("/api/v1/items/abc/nearby"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("An item ID is a Q and a number, for example Q5317."));
    }

    @Test
    void neighborsSayWhereTheyAre() {
        graph.place("Q100", "A house", 47.601, -122.31);
        graph.suggestion("Q100");

        assertThat(nearby()).singleElement().extracting(Neighbor::location).isEqualTo(new Location(47.601, -122.31));
    }

    @Test
    void pageCountsWhatIsNearby() {
        withAHook(100, 12, 0.5);
        withAHook(300, 1, 5.1);

        assertThat(pages.page("Q1").nearbyTotal()).isEqualTo(12);
    }

    @Test
    void pageSaysWhetherThePlaceIsSuggested() {
        withAHook(100, 1, 0.5);
        graph.place("Q2", "A school", 47.601, -122.3);
        graph.topic("Q3", "An architect");

        assertThat(pages.page("Q100").suggested()).isTrue();
        assertThat(pages.page("Q2").suggested()).isFalse();
        assertThat(pages.page("Q2").nearby()).isNotEmpty();
        assertThat(pages.page("Q3").suggested()).isFalse();
    }

    /** {@code count} places at one spot, with QIDs that count up from {@code firstId}. */
    private static void withAHook(int firstId, int count, double km) {
        for (int id = firstId; id < firstId + count; id++) {
            graph.place("Q" + id, "Place " + id, 47.6 + km / 111.2, -122.3);
            graph.suggestion("Q" + id, true);
            graph.placeHook("Q" + id, "written", "Reason " + id);
        }
    }

    private static void littleKnown(int firstId, int count, double km) {
        for (int id = firstId; id < firstId + count; id++) {
            graph.place("Q" + id, "Place " + id, 47.6 + km / 111.2, -122.3);
            graph.suggestion("Q" + id);
        }
    }

    private List<Neighbor> nearby() {
        return pages.page("Q1").nearby();
    }

    private static List<String> qids(List<Neighbor> nearby) {
        return nearby.stream().map(neighbor -> neighbor.item().qid()).toList();
    }

    private static List<String> qids(JsonNode other) {
        List<String> qids = new ArrayList<>();
        other.path("places").forEach(place -> qids.add(place.at("/item/qid").asString()));
        return qids;
    }

    private JsonNode json(String address) throws Exception {
        return JsonMapper.shared().readTree(mvc.perform(get(address))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
}
