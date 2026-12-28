package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class EnrichmentTargetsIT extends PostgresTestBase {

    @Autowired EnrichmentTargets targets;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    StagingFixtures fx;
    long runId;

    @BeforeEach
    void setUp() {
        fx = new StagingFixtures(jdbc);
        fx.clearAll();
        runId = runs.start("enrich", null);
    }

    @Test
    void includesCurrentPlacesWithTitle() {
        fx.place("Q1", 1, 1, runId);
        fx.place("Q2", 2, 2, runId); // no title: not a target
        fx.wikipediaTitle("Q1", "Space Needle");

        assertThat(targets.wikipedia()).containsExactly(new Target("Q1", "Space Needle"));
    }

    @Test
    void excludesRetiredPlaces() {
        fx.place("Q1", 1, 1, runId);
        fx.wikipediaTitle("Q1", "Gone");
        fx.imageFile("Q1", "Gone.jpg");
        fx.retire("Q1");

        assertThat(targets.wikipedia()).isEmpty();
        assertThat(targets.images()).isEmpty();
    }

    @Test
    void includesLinkedTopicsOnly() {
        fx.place("Q1", 1, 1, runId);
        fx.topic("Q10", runId); // linked
        fx.topic("Q11", runId); // orphan
        fx.link("Q1", "P84", "Q10");
        fx.wikipediaTitle("Q10", "Architect");
        fx.wikipediaTitle("Q11", "Orphan");

        assertThat(targets.wikipedia()).containsExactly(new Target("Q10", "Architect"));
    }

    @Test
    void topicLinkedOnlyFromRetiredPlaceIsExcluded() {
        fx.place("Q1", 1, 1, runId);
        fx.topic("Q10", runId);
        fx.link("Q1", "P84", "Q10");
        fx.wikipediaTitle("Q10", "Architect");
        fx.retire("Q1");

        assertThat(targets.wikipedia()).isEmpty();
    }

    @Test
    void topicThatIsCurrentPlaceListedOnce() {
        fx.place("Q1", 1, 1, runId);
        fx.place("Q2", 2, 2, runId);
        fx.topic("Q2", runId);
        fx.link("Q1", "P84", "Q2");
        fx.link("Q1", "P138", "Q2");
        fx.wikipediaTitle("Q1", "One");
        fx.wikipediaTitle("Q2", "Two");

        assertThat(targets.wikipedia()).containsExactly(new Target("Q1", "One"), new Target("Q2", "Two"));
    }

    @Test
    void artistOfAMomentIsATarget() {
        fx.place("Q1", 1, 1, runId);
        fx.topic("Q10", runId); // linked by a moment only
        fx.topic("Q11", runId); // linked by a moment and by a Wikidata property
        fx.artistMoment("Q1", "Q10", runId);
        fx.place("Q2", 2, 2, runId);
        fx.artistMoment("Q2", "Q11", runId);
        fx.link("Q2", "P138", "Q11");
        fx.wikipediaTitle("Q10", "Artist");
        fx.wikipediaTitle("Q11", "Namesake");
        fx.imageFile("Q10", "Artist.jpg");

        assertThat(targets.wikipedia()).containsExactly(new Target("Q10", "Artist"), new Target("Q11", "Namesake"));
        assertThat(targets.images()).containsExactly(new Target("Q10", "Artist.jpg"));
    }

    @Test
    void artistOfARetiredPlaceIsNot() {
        fx.place("Q1", 1, 1, runId);
        fx.topic("Q10", runId);
        fx.artistMoment("Q1", "Q10", runId);
        fx.wikipediaTitle("Q10", "Artist");
        assertThat(targets.wikipedia()).hasSize(1);

        fx.retire("Q1");

        assertThat(targets.wikipedia()).isEmpty();
    }

    @Test
    void articlesAreForCurrentPlacesWithATitle() {
        fx.place("Q2", 2, 2, runId);
        fx.place("Q1", 1, 1, runId);
        fx.place("Q3", 3, 3, runId); // no title
        fx.place("Q4", 4, 4, runId); // retired
        fx.topic("Q10", runId);
        fx.link("Q1", "P84", "Q10");
        fx.placeTypes("Q1", "Q33506", "Q41176");
        fx.wikipediaTitle("Q1", "One");
        fx.wikipediaTitle("Q2", "Two");
        fx.wikipediaTitle("Q4", "Four");
        fx.wikipediaTitle("Q10", "Architect");
        fx.retire("Q4");

        assertThat(targets.placeArticles()).containsExactly(
                new PlaceArticle("Q1", "One", List.of("Q33506", "Q41176")), new PlaceArticle("Q2", "Two", List.of("Q1")));
    }

    @Test
    void imagesUseImageFile() {
        fx.place("Q2", 2, 2, runId);
        fx.place("Q1", 1, 1, runId);
        fx.place("Q3", 3, 3, runId); // title only
        fx.imageFile("Q2", "B.jpg");
        fx.imageFile("Q1", "A.jpg");
        fx.wikipediaTitle("Q3", "Three");

        assertThat(targets.images()).containsExactly(new Target("Q1", "A.jpg"), new Target("Q2", "B.jpg"));
    }
}
