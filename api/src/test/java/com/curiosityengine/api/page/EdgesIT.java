package com.curiosityengine.api.page;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.hamcrest.Matchers.contains;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.ResultActions;

/** What a page says about the items its own item is linked to, and about the places around it. */
class EdgesIT extends ApiTestBase {

    @MockitoSpyBean
    private JdbcClient jdbc;

    @Autowired
    private EdgeRepository edges;

    @Autowired
    private DataSource dataSource;

    @BeforeEach
    void onePlace() {
        graph.clear();
        graph.place("Q1", "A hall", 47.6, -122.3);
    }

    @Test
    void bothDirections() throws Exception {
        graph.topic("Q2", "An architect");
        graph.description("Q2", "American architect");
        graph.place("Q3", "A wing", 47.6, -122.3);
        graph.edge("Q1", "Q2", "architect", "P84", null);
        graph.edge("Q3", "Q1", "part_of", "P361", null);

        page("Q1")
                .andExpect(jsonPath("$.connectedTotal").value(2))
                .andExpect(content().json("""
                        {
                          "connected": [
                            {
                              "relation": "architect",
                              "direction": "out",
                              "item": {
                                "qid": "Q2",
                                "kind": "topic",
                                "label": "An architect",
                                "description": "American architect",
                                "hasContent": false
                              },
                              "source": {
                                "name": "Wikidata",
                                "url": "https://www.wikidata.org/wiki/Q1",
                                "license": "CC0-1.0",
                                "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                              }
                            },
                            {
                              "relation": "part_of",
                              "direction": "in",
                              "item": {
                                "qid": "Q3",
                                "kind": "place",
                                "label": "A wing",
                                "description": null,
                                "hasContent": false
                              },
                              "source": {
                                "name": "Wikidata",
                                "url": "https://www.wikidata.org/wiki/Q3",
                                "license": "CC0-1.0",
                                "licenseUrl": "https://creativecommons.org/publicdomain/zero/1.0/"
                              }
                            }
                          ]
                        }
                        """, JsonCompareMode.LENIENT));
    }

    @Test
    void orderOfRelations() throws Exception {
        List<String> relations = List.of("recorded_here", "architect", "creator", "named_after", "commemorates",
                "main_subject", "genre", "architectural_style", "part_of", "a_relation_of_a_later_build");
        // Written last to first, with labels and IDs that would sort the other way round.
        for (int i = relations.size() - 1; i >= 0; i--) {
            String qid = "Q" + (100 - i);
            graph.topic(qid, "Topic " + (char) ('Z' - i));
            graph.edge("Q1", qid, relations.get(i), null, null);
        }

        page("Q1").andExpect(jsonPath("$.connected[*].relation").value(contains(relations.toArray())));
    }

    @Test
    void oneRelationIsOrderedByLabelThenId() throws Exception {
        // By code point a capital comes before every small letter. A dictionary's order puts apple first.
        graph.topic("Q2", "apple");
        graph.topic("Q4", "Zebra");
        graph.topic("Q3", "Zebra");
        graph.edge("Q1", "Q2", "genre", "P136", null);
        graph.edge("Q1", "Q4", "genre", "P136", null);
        graph.edge("Q1", "Q3", "genre", "P136", null);

        compareLabelsAs("en-x-icu");
        try {
            page("Q1").andExpect(jsonPath("$.connected[*].item.qid").value(contains("Q3", "Q4", "Q2")));
        } finally {
            compareLabelsAs("default");
        }
    }

    @Test
    void atMostTwentyButAllCounted() throws Exception {
        for (int i = 10; i < 32; i++) {
            graph.topic("Q" + i, "Topic " + i);
            graph.edge("Q1", "Q" + i, "genre", "P136", null);
        }

        page("Q1")
                .andExpect(jsonPath("$.connectedTotal").value(22))
                .andExpect(jsonPath("$.connected.length()").value(20))
                .andExpect(jsonPath("$.connected[0].item.qid").value("Q10"))
                .andExpect(jsonPath("$.connected[19].item.qid").value("Q29"));
    }

    @Test
    void twoRelationsAreTwoEntries() throws Exception {
        graph.topic("Q2", "A person");
        graph.edge("Q1", "Q2", "named_after", "P138", null);
        graph.edge("Q1", "Q2", "architect", "P84", null);

        page("Q1")
                .andExpect(jsonPath("$.connectedTotal").value(2))
                .andExpect(jsonPath("$.connected[*].relation").value(contains("architect", "named_after")))
                .andExpect(jsonPath("$.connected[*].item.qid").value(contains("Q2", "Q2")));
    }

    @Test
    void nearbyIsNotConnected() throws Exception {
        graph.place("Q2", "A house", 47.601, -122.3);
        graph.edge("Q1", "Q2", "nearby", null, 111.0);
        graph.edge("Q2", "Q1", "nearby", null, 111.0);

        page("Q1")
                .andExpect(jsonPath("$.connected").isEmpty())
                .andExpect(jsonPath("$.connectedTotal").value(0));
    }

    @Test
    void nearbyIsClosestFirst() throws Exception {
        graph.place("Q2", "Far", 47.61, -122.3);
        graph.place("Q4", "Near, later ID", 47.601, -122.3);
        graph.place("Q3", "Near, earlier ID", 47.601, -122.3);
        graph.edge("Q1", "Q2", "nearby", null, 1112.4);
        graph.edge("Q1", "Q4", "nearby", null, 111.5);
        graph.edge("Q1", "Q3", "nearby", null, 111.5);

        page("Q1")
                .andExpect(jsonPath("$.nearby[*].item.qid").value(contains("Q3", "Q4", "Q2")))
                .andExpect(jsonPath("$.nearby[*].distanceMeters").value(contains(112, 112, 1112)))
                .andExpect(jsonPath("$.nearby[0].item.label").value("Near, earlier ID"));
    }

    @Test
    void atMostEightNearby() throws Exception {
        for (int i = 10; i < 19; i++) {
            graph.place("Q" + i, "Place " + i, 47.601, -122.3);
            graph.edge("Q1", "Q" + i, "nearby", null, (double) i);
        }

        page("Q1")
                .andExpect(jsonPath("$.nearby.length()").value(8))
                .andExpect(jsonPath("$.nearby[7].item.qid").value("Q17"));
    }

    @Test
    void nearbyIsReadFromThePlacesOwnSide() throws Exception {
        graph.place("Q2", "A house", 47.601, -122.3);
        // Q2 counts the hall among its nearest, the hall does not count Q2.
        graph.edge("Q2", "Q1", "nearby", null, 111.0);

        page("Q1").andExpect(jsonPath("$.nearby").isEmpty());
    }

    @Test
    void hasContentForEachKind() throws Exception {
        List<String> labels = List.of("a summary", "b picture", "c moment", "d book", "e none");
        for (int i = 0; i < labels.size(); i++) {
            graph.place("Q" + (i + 2), labels.get(i), 47.6, -122.3);
            graph.edge("Q" + (i + 2), "Q1", "part_of", "P361", null);
            graph.edge("Q1", "Q" + (i + 2), "nearby", null, (double) i);
        }
        graph.summary("Q2", "A summary.");
        graph.image("Q3");
        graph.musicMoment("Q4", 1, null);
        graph.book("OL1W", "A book");
        graph.bookLink("Q5", "OL1W", "about_place", 1);

        page("Q1")
                .andExpect(jsonPath("$.connected[*].item.hasContent").value(contains(true, true, true, true, false)))
                .andExpect(jsonPath("$.nearby[*].item.hasContent").value(contains(true, true, true, true, false)));
    }

    @Test
    void artistLinkPointsToTheMoment() throws Exception {
        graph.topic("Q2", "An artist");
        graph.topic("Q3", "Another artist");
        // The moment with the lowest position is of another artist.
        graph.musicMoment("Q1", 1, "Q3");
        graph.musicMoment("Q1", 3, "Q2");
        graph.musicMomentSource("Q1", 3, "https://musicbrainz.org/release/third");
        graph.musicMoment("Q1", 2, "Q2");
        graph.musicMomentSource("Q1", 2, "https://musicbrainz.org/release/second");
        graph.edge("Q1", "Q2", "recorded_here", null, null);

        page("Q1")
                .andExpect(jsonPath("$.connected[0].source.name").value("MusicBrainz"))
                .andExpect(jsonPath("$.connected[0].source.url").value("https://musicbrainz.org/release/second"))
                .andExpect(jsonPath("$.connected[0].source.license").value("CC0-1.0"));
        // On the artist's page the same link leads the other way, and has the same source.
        page("Q2")
                .andExpect(jsonPath("$.connected[0].direction").value("in"))
                .andExpect(jsonPath("$.connected[0].item.qid").value("Q1"))
                .andExpect(jsonPath("$.connected[0].source.url").value("https://musicbrainz.org/release/second"));
    }

    @Test
    void artistLinkWithoutAMomentPointsToThePlace() throws Exception {
        graph.topic("Q2", "An artist");
        graph.edge("Q1", "Q2", "recorded_here", null, null);

        page("Q2")
                .andExpect(jsonPath("$.connected[0].source.name").value("Wikidata"))
                .andExpect(jsonPath("$.connected[0].source.url").value("https://www.wikidata.org/wiki/Q1"));
    }

    @Test
    void wikidataLinkPointsToTheItemThatStatesIt() throws Exception {
        graph.topic("Q2", "An architect");
        graph.edge("Q1", "Q2", "architect", "P84", null);

        page("Q2")
                .andExpect(jsonPath("$.connected[0].direction").value("in"))
                .andExpect(jsonPath("$.connected[0].source.name").value("Wikidata"))
                .andExpect(jsonPath("$.connected[0].source.url").value("https://www.wikidata.org/wiki/Q1"));
    }

    /** A trail also takes {@code nearby} steps, which a page of its own never gives a source. */
    @Test
    void sourcesOfSeveralEdgesAtOnce() {
        graph.place("Q2", "A house", 47.601, -122.3);
        graph.topic("Q3", "An artist");
        graph.musicMoment("Q1", 1, "Q3");
        graph.edge("Q1", "Q3", "recorded_here", null, null);
        graph.edge("Q2", "Q1", "nearby", null, 111.0);
        var artist = new EdgeRepository.Edge("Q1", "Q3", "recorded_here");
        var nearby = new EdgeRepository.Edge("Q2", "Q1", "nearby");

        // Two trails may share a step, so one edge can be asked for twice.
        assertThat(edges.sources(List.of(artist, nearby, artist)))
                .containsOnly(
                        entry(artist, Sources.musicBrainz("https://musicbrainz.org/place/Q1", "CC0-1.0")),
                        entry(nearby, Sources.wikidata("Q2", "CC0-1.0")));
        assertThat(edges.sources(List.of())).isEmpty();
    }

    @Test
    void smallItemsOfSeveralIdsAtOnce() {
        graph.topic("Q3", "An artist");
        graph.summary("Q3", "An artist is an artist.");

        assertThat(edges.smallItems(List.of("Q3", "Q1", "Q3", "Q404")))
                .containsExactlyInAnyOrder(
                        new SmallItem("Q1", "place", "A hall", null, false),
                        new SmallItem("Q3", "topic", "An artist", null, true));
        assertThat(edges.smallItems(List.of())).isEmpty();
    }

    @Test
    void queriesDoNotGrowWithLinks() throws Exception {
        link(2);
        int withOneOfEach = queries();
        for (int i = 3; i < 8; i++) {
            link(i);
        }

        assertThat(queries()).isEqualTo(withOneOfEach);
    }

    /** A connection keeps its query plans, and Postgres refuses a plan made before a column changed. */
    private void compareLabelsAs(String collation) throws SQLException {
        graph.labelCollation(collation);
        dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().softEvictConnections();
    }

    /** An artist the hall is linked to, and a place next to it. */
    private static void link(int i) {
        graph.topic("Q" + i, "Artist " + i);
        graph.edge("Q1", "Q" + i, "recorded_here", null, null);
        graph.place("Q10" + i, "Place " + i, 47.6, -122.3);
        graph.edge("Q1", "Q10" + i, "nearby", null, (double) i);
    }

    /** How many statements the page of the hall takes. Every query of the API starts with {@code sql}. */
    private int queries() throws Exception {
        clearInvocations(jdbc);
        page("Q1");
        List<String> statements = new ArrayList<>();
        mockingDetails(jdbc).getInvocations().stream()
                .filter(call -> call.getMethod().getName().equals("sql"))
                .forEach(call -> statements.add(call.getArgument(0)));
        assertThat(statements).isNotEmpty();
        return statements.size();
    }

    private ResultActions page(String qid) throws Exception {
        return mvc.perform(get("/api/v1/items/{qid}", qid)).andExpect(status().isOk());
    }
}
