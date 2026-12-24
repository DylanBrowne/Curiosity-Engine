package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class StoryTargetsIT extends PostgresTestBase {

    @Autowired StoryTargets targets;
    @Autowired StoryProperties props;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    private StagingFixtures staging;
    private long run;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        run = runs.start("pick-stories", "story-test");
    }

    @Test
    void targetCarriesThePlaceAndItsSentences() {
        place("Q2");
        place("Q10");
        jdbc.sql("update staging.place set description = 'An old mill' where qid = 'Q10'").update();
        jdbc.sql("update staging.wikipedia_summary set extract = 'It burned. It was rebuilt.' where qid = 'Q10'")
                .update();

        assertThat(targets.all()).containsExactly(
                new StoryTarget("Q10", "Label Q10", "An old mill", 42, "https://en.wikipedia.org/wiki/Title_Q10",
                        List.of("It burned.", "It was rebuilt.")),
                new StoryTarget("Q2", "Label Q2", null, 42, "https://en.wikipedia.org/wiki/Title_Q2",
                        List.of("Extract Q2.")));
    }

    @Test
    void defaultListIsBound() {
        assertThat(props.notADestination()).startsWith("Q14350", "Q43229", "Q163740", "Q192611",
                "Q104146934", "Q7972581", "Q398141", "Q15726209", "Q180958").hasSize(83).doesNotHaveDuplicates();
        assertThat(props.maxAttempts()).isEqualTo(2);
    }

    @Test
    void typesOnTheListAreLeftOut() {
        place("Q1", "Q14350");
        place("Q2", "Q163740", "Q43229");
        place("Q3", "Q33506");

        assertThat(targets.all()).extracting(StoryTarget::qid).containsExactly("Q3");
    }

    /** The sentences picked for businesses were mostly no reason to go there (ADR 0007). */
    @Test
    void businessesAreLeftOut() {
        place("Q1", "Q11707"); // restaurant
        place("Q2", "Q11315", "Q1021645"); // shopping center and office building
        place("Q3", "Q483110"); // stadium
        place("Q4", "Q33506"); // museum
        place("Q5", "Q132510"); // market
        place("Q6", "Q187456", "Q8719053"); // bar and music venue

        assertThat(targets.all()).extracting(StoryTarget::qid).containsExactly("Q4", "Q5", "Q6");
    }

    /** An aquarium or a zoo is often a nonprofit organization too. */
    @Test
    void placeWithAnotherTypeIsKept() {
        place("Q1", "Q163740", "Q2281788");

        assertThat(targets.all()).extracting(StoryTarget::qid).containsExactly("Q1");
    }

    @Test
    void placeWithoutATypeIsKept() {
        place("Q1", new String[0]);

        assertThat(targets.all()).extracting(StoryTarget::qid).containsExactly("Q1");
    }

    @Test
    void retiredPlacesAreLeftOut() {
        place("Q1");
        place("Q2");
        staging.retire("Q1");

        assertThat(targets.all()).extracting(StoryTarget::qid).containsExactly("Q2");
    }

    @Test
    void placeWithoutASentenceIsNotATarget() {
        staging.place("Q1", 47.6, -122.3, run); // no summary
        place("Q2");
        jdbc.sql("update staging.wikipedia_summary set extract = E' \\n ' where qid = 'Q2'").update();
        staging.topic("Q3", run); // a summary, but not a place
        staging.summary("Q3", ".", run);

        assertThat(targets.all()).isEmpty();
    }

    /** A place with a summary, of the fixtures' type {@code Q1}. */
    private void place(String qid) {
        staging.place(qid, 47.6, -122.3, run);
        staging.summary(qid, ".", run);
    }

    private void place(String qid, String... types) {
        place(qid);
        jdbc.sql("update staging.place set instance_of = cast(:types as text[]) where qid = :qid")
                .param("types", types).param("qid", qid).update();
    }
}
