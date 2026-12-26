package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Which ways of 2 or 3 links a page offers, and in which order. The page is always that of {@code Q1}, and a trail is
 * written here as the items its steps lead to, such as {@code "Q2 Q3"}.
 */
class TrailsIT extends ApiTestBase {

    @MockitoSpyBean
    private JdbcClient jdbc;

    @BeforeEach
    void start() {
        graph.clear();
        places("Q1");
    }

    @Test
    void twoAndThreeLinks() throws Exception {
        places("Q2", "Q4", "Q5");
        suggested("Q3", "Q6");
        link("Q1", "Q2");
        link("Q2", "Q3");
        link("Q1", "Q4");
        link("Q4", "Q5");
        link("Q5", "Q6");

        assertThat(trails()).containsExactly("Q2 Q3", "Q4 Q5 Q6");
    }

    @Test
    void stepsSayHowTheItemsAreLinked() throws Exception {
        graph.topic("Q2", "An architect");
        suggested("Q3", "Q4");
        graph.edge("Q1", "Q2", "architect", "P84", null);
        graph.edge("Q3", "Q2", "creator", "P170", null);
        near("Q3", "Q4");

        JsonNode steps = page().at("/trails/1/steps");

        assertThat(steps.size()).isEqualTo(3);
        assertStep(steps.get(0), "architect", "out", "Q2", "Q1");
        // Read from the architect: the other building states the link, so the source is its page.
        assertStep(steps.get(1), "creator", "in", "Q3", "Q3");
        assertStep(steps.get(2), "nearby", "out", "Q4", "Q3");
        assertThat(steps.at("/0/item/label").asString()).isEqualTo("An architect");
        assertThat(steps.at("/0/item/kind").asString()).isEqualTo("topic");
    }

    @Test
    void neverFourLinks() throws Exception {
        places("Q2", "Q3", "Q4");
        suggested("Q5");
        link("Q1", "Q2");
        link("Q2", "Q3");
        link("Q3", "Q4");
        link("Q4", "Q5");

        assertThat(trails()).isEmpty();
    }

    @Test
    void nearbyAtMostOnce() throws Exception {
        places("Q2", "Q4", "Q5", "Q7");
        suggested("Q3", "Q6", "Q8");
        near("Q1", "Q2");
        near("Q2", "Q3");
        near("Q1", "Q4");
        link("Q4", "Q5");
        near("Q5", "Q6");
        near("Q1", "Q7");
        link("Q7", "Q8");

        assertThat(trails()).containsExactly("Q7 Q8");
    }

    @Test
    void nearbyOnlyAsStored() throws Exception {
        places("Q2");
        suggested("Q3");
        // Q2 counts the start among its nearest, the start does not count Q2.
        near("Q2", "Q1");
        link("Q2", "Q3");

        assertThat(trails()).isEmpty();
    }

    @Test
    void noItemTwice() throws Exception {
        places("Q2");
        graph.suggestion("Q1");
        graph.edge("Q1", "Q2", "named_after", null, null);
        graph.edge("Q2", "Q1", "part_of", null, null);

        // There and back would be two links that end at the start.
        assertThat(trails()).isEmpty();
    }

    @Test
    void noExceptionOnTheWay() throws Exception {
        places("Q2", "Q4");
        suggested("Q3", "Q5");
        link("Q1", "Q2");
        link("Q2", "Q3");
        graph.suggestionException("Q2");
        link("Q1", "Q4");
        link("Q4", "Q5");
        graph.suggestionException("Q5");

        assertThat(trails()).isEmpty();
    }

    /** A private home keeps its page, and the ways from it lead to places that may be shown. */
    @Test
    void trailsMayStartAtAnException() throws Exception {
        places("Q2");
        suggested("Q3");
        link("Q1", "Q2");
        link("Q2", "Q3");
        graph.suggestionException("Q1");

        assertThat(trails()).containsExactly("Q2 Q3");
    }

    @Test
    void placeThatIsNotSuggestedMayBeOnTheWay() throws Exception {
        places("Q2");
        suggested("Q3");
        link("Q1", "Q2");
        link("Q2", "Q3");

        assertThat(trails()).containsExactly("Q2 Q3");
    }

    @Test
    void endMustBeSuggested() throws Exception {
        places("Q2", "Q3");
        link("Q1", "Q2");
        link("Q2", "Q3");

        assertThat(trails()).isEmpty();
    }

    @Test
    void endIsNotOneLinkAway() throws Exception {
        places("Q2");
        suggested("Q3", "Q4");
        link("Q1", "Q2");
        link("Q2", "Q3");
        link("Q2", "Q4");
        link("Q3", "Q1");
        near("Q1", "Q4");

        // Both are still on a way, but the page links to them already.
        assertThat(trails()).isEmpty();
    }

    @Test
    void withoutNearbyFirst() throws Exception {
        // The two differ only in nearby: both have 2 links and an item with 2 on the way, and the QIDs favor Q2.
        places("Q2", "Q8");
        suggested("Q3", "Q9");
        graph.topic("Q90", "A style");
        near("Q1", "Q2");
        link("Q2", "Q3");
        link("Q2", "Q90");
        link("Q1", "Q8");
        link("Q8", "Q9");

        assertThat(trails()).containsExactly("Q8 Q9", "Q2 Q3");
    }

    @Test
    void withoutNearbyComesBeforeSpecial() throws Exception {
        // Two steps disagree: the way over Q2 is more special (1 link on Q2, 3 on Q8) but takes a nearby.
        places("Q2", "Q8");
        suggested("Q3", "Q9");
        near("Q1", "Q2");
        link("Q2", "Q3");
        link("Q1", "Q8");
        link("Q8", "Q9");
        widen("Q8", 1);

        assertThat(trails()).containsExactly("Q8 Q9", "Q2 Q3");
    }

    @Test
    void specialComesBeforeShorter() throws Exception {
        // Two steps disagree: the way over Q2 is shorter but less special (3 links on Q2, 2 on Q4 and Q5).
        places("Q2", "Q4", "Q5");
        suggested("Q3", "Q6");
        link("Q1", "Q2");
        link("Q2", "Q3");
        widen("Q2", 1);
        link("Q1", "Q4");
        link("Q4", "Q5");
        link("Q5", "Q6");

        assertThat(trails()).containsExactly("Q4 Q5 Q6", "Q2 Q3");
    }

    @Test
    void specialWayFirst() throws Exception {
        // The two differ only in the widest item on the way: 4 links via Q3, 3 via Q5 and Q6. The narrowest item and
        // the sum would both choose Q2 first, as would the QIDs.
        places("Q2", "Q3", "Q5", "Q6");
        suggested("Q4", "Q7");
        link("Q1", "Q2");
        link("Q2", "Q3");
        link("Q3", "Q4");
        widen("Q3", 2);
        link("Q1", "Q5");
        link("Q5", "Q6");
        link("Q6", "Q7");
        widen("Q5", 1);
        widen("Q6", 1);

        assertThat(trails()).containsExactly("Q5 Q6 Q7", "Q2 Q3 Q4");
    }

    @Test
    void nearbyDoesNotMakeAWayLessSpecial() throws Exception {
        // Q4 has 2 links and places around it in both directions, Q2 has 3 links. The QIDs favor Q2.
        places("Q2", "Q4", "Q50", "Q51");
        suggested("Q3", "Q5");
        link("Q1", "Q4");
        link("Q4", "Q5");
        near("Q4", "Q50");
        near("Q51", "Q4");
        link("Q1", "Q2");
        link("Q2", "Q3");
        widen("Q2", 1);

        assertThat(trails()).containsExactly("Q4 Q5", "Q2 Q3");
    }

    @Test
    void shorterFirst() throws Exception {
        // The two differ only in length: no nearby, at most 2 links on each item of the way, and the QIDs favor Q2.
        places("Q2", "Q3", "Q8");
        suggested("Q4", "Q9");
        link("Q1", "Q2");
        link("Q2", "Q3");
        link("Q3", "Q4");
        link("Q1", "Q8");
        link("Q8", "Q9");

        assertThat(trails()).containsExactly("Q8 Q9", "Q2 Q3 Q4");
    }

    @Test
    void thenByQid() throws Exception {
        // The two differ only in their QIDs. The way decides, not the end: Q2 before Q4, although Q9 is after Q5.
        places("Q2", "Q4");
        suggested("Q5", "Q9");
        link("Q1", "Q4");
        link("Q4", "Q5");
        link("Q1", "Q2");
        link("Q2", "Q9");

        assertThat(trails()).containsExactly("Q2 Q9", "Q4 Q5");
    }

    @Test
    void bestWayPerEnd() throws Exception {
        places("Q2", "Q3");
        suggested("Q9");
        link("Q1", "Q2");
        link("Q2", "Q9");
        widen("Q2", 1);
        link("Q1", "Q3");
        link("Q3", "Q9");

        assertThat(trails()).containsExactly("Q3 Q9");
    }

    @Test
    void twoRelationsOnTheSameWayAreOneTrail() throws Exception {
        places("Q2");
        suggested("Q3");
        graph.edge("Q1", "Q2", "named_after", "P138", null);
        graph.edge("Q1", "Q2", "architect", "P84", null);
        link("Q2", "Q3");

        assertThat(trails()).containsExactly("Q2 Q3");
        assertThat(page().at("/trails/0/steps/0/relation").asString()).isEqualTo("architect");
    }

    @Test
    void atMostTwoWithTheSameStart() throws Exception {
        places("Q2", "Q6");
        suggested("Q3", "Q4", "Q5", "Q7");
        link("Q1", "Q2");
        link("Q2", "Q3");
        link("Q2", "Q4");
        link("Q2", "Q5");
        link("Q1", "Q6");
        link("Q6", "Q7");
        // So that the way over Q6 comes after all those over Q2.
        widen("Q6", 3);

        assertThat(trails()).containsExactly("Q2 Q3", "Q2 Q4", "Q6 Q7");
    }

    @Test
    void atMostFive() throws Exception {
        for (int i = 2; i < 8; i++) {
            places("Q" + i);
            suggested("Q1" + i);
            link("Q1", "Q" + i);
            link("Q" + i, "Q1" + i);
        }

        assertThat(trails()).containsExactly("Q2 Q12", "Q3 Q13", "Q4 Q14", "Q5 Q15", "Q6 Q16");
    }

    @Test
    void noTrailIsAnEmptyList() throws Exception {
        assertThat(trails()).isEmpty();
    }

    @Test
    void queriesDoNotGrowWithTrails() throws Exception {
        int without = queries();
        for (int i = 2; i < 5; i++) {
            places("Q" + i);
            suggested("Q1" + i);
            link("Q1", "Q" + i);
            link("Q" + i, "Q1" + i);
        }
        assertThat(trails()).hasSize(3);

        assertThat(queries()).isEqualTo(without);
    }

    private static void places(String... qids) {
        for (String qid : qids) {
            graph.place(qid, "Place " + qid, 47.6, -122.3);
        }
    }

    private static void suggested(String... qids) {
        places(qids);
        for (String qid : qids) {
            graph.suggestion(qid);
        }
    }

    private static void link(String src, String dst) {
        graph.edge(src, dst, "part_of", "P361", null);
    }

    private static void near(String src, String dst) {
        graph.edge(src, dst, "nearby", null, 100.0);
    }

    /** Gives an item more links, to topics that lead nowhere else. They point to it, as buildings to their style. */
    private static void widen(String qid, int links) {
        for (int i = 0; i < links; i++) {
            String topic = qid + "00" + i;
            graph.topic(topic, "Topic " + topic);
            link(topic, qid);
        }
    }

    private static void assertStep(JsonNode step, String relation, String direction, String qid, String statedBy) {
        assertThat(step.at("/relation").asString()).isEqualTo(relation);
        assertThat(step.at("/direction").asString()).isEqualTo(direction);
        assertThat(step.at("/item/qid").asString()).isEqualTo(qid);
        assertThat(step.at("/source/url").asString()).isEqualTo("https://www.wikidata.org/wiki/" + statedBy);
    }

    /** The trails of the page in their order. */
    private List<String> trails() throws Exception {
        JsonNode trails = page().get("trails");
        assertThat(trails).as("trails").isNotNull();
        assertThat(trails.isArray()).as("trails is a list").isTrue();
        List<String> written = new ArrayList<>();
        for (JsonNode trail : trails) {
            List<String> qids = new ArrayList<>();
            trail.get("steps").forEach(step -> qids.add(step.at("/item/qid").asString()));
            written.add(String.join(" ", qids));
        }
        return written;
    }

    /** How many statements the page takes. Every query of the API starts with {@code sql}. */
    private int queries() throws Exception {
        clearInvocations(jdbc);
        page();
        int statements = (int) mockingDetails(jdbc).getInvocations().stream()
                .filter(call -> call.getMethod().getName().equals("sql"))
                .count();
        assertThat(statements).isPositive();
        return statements;
    }

    private JsonNode page() throws Exception {
        return JsonMapper.shared().readTree(mvc.perform(get("/api/v1/items/Q1"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString(StandardCharsets.UTF_8));
    }
}
