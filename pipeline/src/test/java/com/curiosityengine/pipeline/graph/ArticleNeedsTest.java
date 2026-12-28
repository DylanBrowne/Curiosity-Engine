package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class ArticleNeedsTest {

    private static final String HIGH_SCHOOL = "Q9826";
    private static final String INTRODUCTION = "The Mill is a museum. A bell from 1911 rings at noon.";

    private static final String LINES = """
            qid\tplace\trevision_id\thook\tbased_on\tno_hook_because\tsuggest\tlook_again\twritten_by
            Q1\tMill\t42\t\t\tthe text says little\tyes\t\ttest
            Q2\tMill\t42\t\t\tthe text says little\tunknown\t\ttest
            Q3\tMill\t42\t\t\tthe text says little\tclosed for now\t2027-06-30\ttest
            Q4\tMill\t42\t\t\ta private home\tno\t\ttest
            Q5\tMill\t42\tA bell rings at noon.\tA bell from 1911 rings at noon\t\tyes\t\ttest
            Q6\tMill\t42\tA bell rings.\tA bell from 1911 rings [...] The ringer is deaf\t\tyes\t\ttest
            Q7\tMill\t42\t\t\tthe text says little\tyes\t\ttest
            """;

    private final ArticleNeeds needs = new ArticleNeeds(
            new SuggestionRules(new SuggestionProperties(List.of(HIGH_SCHOOL), Map.of(), Map.of(),
                    Map.of("Q7", "Mill: private home"))),
            new WrittenHookFile(new GraphProperties(8, 1500, List.of(),
                    new ByteArrayResource(LINES.getBytes(StandardCharsets.UTF_8)))));

    private boolean needsArticle(String qid) {
        return needs.needsArticle(qid, List.of("Q33506"), INTRODUCTION);
    }

    @Test
    void aPlaceNobodyHasReadNeedsItsArticle() {
        assertThat(needsArticle("Q99")).isTrue();
    }

    @Test
    void aPlaceWithoutAHookNeedsItsArticle() {
        assertThat(needsArticle("Q1")).as("yes").isTrue();
        assertThat(needsArticle("Q2")).as("unknown").isTrue();
        assertThat(needsArticle("Q3")).as("closed for now").isTrue();
    }

    @Test
    void aHookNeedsTheArticleOnlyForWordsThatAreNotInTheIntroduction() {
        assertThat(needsArticle("Q5")).isFalse();
        assertThat(needsArticle("Q6")).as("one of two passages").isTrue();
        assertThat(needs.needsArticle("Q5", List.of(), "The Mill is a museum.")).as("edited").isTrue();
    }

    /** No article can change that these are not suggested. */
    @Test
    void aPlaceThatIsNotSuggestedAnywayNeedsNone() {
        assertThat(needsArticle("Q4")).as("no").isFalse();
        assertThat(needsArticle("Q7")).as("on the list of places never suggested").isFalse();
        assertThat(needs.needsArticle("Q1", List.of(HIGH_SCHOOL), INTRODUCTION)).as("school").isFalse();
        assertThat(needs.needsArticle("Q1", List.of(), "The Mill was a restaurant.")).as("gone").isFalse();
    }
}
