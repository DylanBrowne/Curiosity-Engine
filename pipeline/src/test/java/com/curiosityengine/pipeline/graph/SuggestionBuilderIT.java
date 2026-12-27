package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;

/** Builds the whole graph each time, because the suggestions need what the other steps wrote. */
@TestPropertySource(properties = "curiosity.suggestions.never.Q1006=an invented private home")
class SuggestionBuilderIT extends PostgresTestBase {

    @Autowired GraphBuilder builder;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired SuggestionProperties properties;

    private StagingFixtures fixtures;
    private long runId;

    @BeforeEach
    void setUp() {
        fixtures = new StagingFixtures(jdbc);
        fixtures.clearAll();
        runId = runs.start("build-graph", null);
    }

    @Test
    void onlyPlacesThatPassAreSuggested() {
        showable("Q1001", 10.0, "");
        fixtures.place("Q1002", 11.0, 20.0, runId); // nothing to show
        showable("Q1003", 12.0, "");
        jdbc.sql("update staging.place set instance_of = array['Q3914'] where qid = 'Q1003'").update();
        showable("Q1004", 13.0, ". It was a theater.");
        showable("Q1005", 14.0, "");
        fixtures.venueEnd("Q1005", "1968", runId);
        showable("Q1006", 15.0, "");
        fixtures.place("Q1007", 16.0, 20.0, runId); // a moment alone is enough
        fixtures.moment("Q1007", 1, "event", null, null, runId);
        showable("Q1008", 17.0, ""); // the file says that it is no destination
        showable("Q1009", 19.0, ""); // that nobody knows what is there
        showable("Q1010", 21.0, ""); // and that this one is closed for now
        showable("Q1099", 18.0, ""); // not in the file, so nobody has read it

        GraphStats stats = rebuild();

        assertThat(suggested()).containsExactly("Q1001", "Q1007");
        assertThat(stats.suggestions().suggested()).isEqualTo(2);
        assertThat(stats.suggestions().dropped()).containsExactlyEntriesOf(new TreeMap<>(Map.of(
                DroppedBy.NOTHING_TO_SHOW, 1, DroppedBy.SCHOOL, 1, DroppedBy.GONE, 1, DroppedBy.CLOSED, 1,
                DroppedBy.EXCEPTION, 1, DroppedBy.NO_DESTINATION, 1, DroppedBy.UNKNOWN, 1,
                DroppedBy.CLOSED_FOR_NOW, 1, DroppedBy.NOT_READ, 1)));
        assertThat(stats.writtenHooks().withoutLine()).containsExactly("Q1099");
    }

    /** No trail may lead through them, and the API knows them only from this table. */
    @Test
    void placesNobodyShouldBeSentToBlockTrails() {
        showable("Q1001", 10.0, "");
        fixtures.place("Q1002", 11.0, 20.0, runId); // nothing to show is no reason to go around it
        showable("Q1003", 12.0, "");
        jdbc.sql("update staging.place set instance_of = array['Q3914'] where qid = 'Q1003'").update();
        showable("Q1004", 13.0, ". It was a theater.");
        showable("Q1005", 14.0, "");
        fixtures.venueEnd("Q1005", "1968", runId);
        showable("Q1006", 15.0, "");
        showable("Q1008", 17.0, ""); // nor is being no destination: a library system may link two libraries
        showable("Q1099", 18.0, ""); // nor is not having been read
        showable("Q1009", 19.0, ""); // nor is not knowing what is there
        showable("Q1010", 21.0, ""); // closed for now

        SuggestionStats stats = rebuild().suggestions();

        assertThat(exceptions()).containsExactly("Q1003", "Q1004", "Q1005", "Q1006", "Q1010");
        assertThat(stats.closedForNow()).containsExactly(Map.entry("Q1010", LocalDate.of(2027, 6, 30)));
        assertThat(stats.exceptionsNotFound()).doesNotContain("Q1006").hasSize(properties.never().size() - 1);
    }

    @Test
    void topicIsNeverSuggested() {
        showable("Q1001", 10.0, "");
        fixtures.topic("Q2001", runId);
        fixtures.link("Q1001", "P84", "Q2001");
        fixtures.summary("Q2001", "", runId);
        fixtures.image("Q2001", "pd", runId);

        GraphStats stats = rebuild();

        assertThat(suggested()).containsExactly("Q1001");
        assertThat(stats.suggestions().dropped().values()).as("a topic is not left out either").containsOnly(0);
    }

    @Test
    void retiredPlaceIsNeverSuggested() {
        showable("Q1001", 10.0, "");
        showable("Q1002", 11.0, "");
        fixtures.retire("Q1002");
        // It stays in the graph, as a topic.
        fixtures.topic("Q1002", runId);
        fixtures.link("Q1001", "P361", "Q1002");

        GraphStats stats = rebuild();

        assertThat(suggested()).containsExactly("Q1001");
        assertThat(stats.suggestions().suggested()).isEqualTo(1);
    }

    /** The configuration lists the real exceptions too, and none of them is in this graph. */
    @Test
    void exceptionsInTheGraphAreStored() {
        showable("Q1001", 10.0, "");
        showable("Q1006", 15.0, "");

        SuggestionStats stats = rebuild().suggestions();

        assertThat(exceptions()).containsExactly("Q1006");
        assertThat(stats.exceptionsListed()).isEqualTo(properties.never().size());
        assertThat(stats.exceptionsNotFound())
                .containsExactlyElementsOf(properties.never().keySet().stream()
                        .filter(qid -> !qid.equals("Q1006")).sorted().toList())
                .isNotEmpty();
        assertThat(stats.exceptionsDroppedEarlier()).isZero();
    }

    @Test
    void exceptionThatIsATopicIsStored() {
        showable("Q1001", 10.0, "");
        fixtures.topic("Q1006", runId);
        fixtures.link("Q1001", "P84", "Q1006");

        SuggestionStats stats = rebuild().suggestions();

        assertThat(exceptions()).containsExactly("Q1006");
        assertThat(stats.exceptionsNotFound()).doesNotContain("Q1006");
        assertThat(stats.dropped().get(DroppedBy.EXCEPTION)).isZero();
        assertThat(stats.exceptionsDroppedEarlier()).isZero();
    }

    @Test
    void exceptionDroppedByAnEarlierRuleIsStoredToo() {
        fixtures.place("Q1006", 15.0, 20.0, runId); // no summary and no picture

        SuggestionStats stats = rebuild().suggestions();

        assertThat(exceptions()).containsExactly("Q1006");
        assertThat(stats.dropped()).containsEntry(DroppedBy.NOTHING_TO_SHOW, 1)
                .containsEntry(DroppedBy.EXCEPTION, 0);
        assertThat(stats.exceptionsDroppedEarlier()).isEqualTo(1);
    }

    /** A place with a summary. It has no picture, because none is needed. */
    private void showable(String qid, double lat, String summarySuffix) {
        fixtures.place(qid, lat, 20.0, runId);
        fixtures.summary(qid, summarySuffix, runId);
    }

    private GraphStats rebuild() {
        return tx.execute(status -> builder.rebuild(runId));
    }

    private List<String> suggested() {
        return jdbc.sql("select qid from curated.suggestion order by qid").query(String.class).list();
    }

    private List<String> exceptions() {
        return jdbc.sql("select qid from curated.suggestion_exception order by qid").query(String.class).list();
    }
}
