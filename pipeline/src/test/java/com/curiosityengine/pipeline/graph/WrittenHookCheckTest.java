package com.curiosityengine.pipeline.graph;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.graph.SuggestionRules.Review;
import com.curiosityengine.pipeline.graph.WrittenHookCheck.Problem;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class WrittenHookCheckTest {

    private static final String SUMMARY = "The Kelly Building is a landmark in Tacoma. It was built in 1906 for 1,200 "
            + "workers. Its “Sky Bar” opened on O’Dea Street in St. Paul’s old tower, 3.5 miles from Mount Rainier, "
            + "with a brick – and — tile front.";

    @ParameterizedTest
    @ValueSource(strings = {
        "Have a drink in a tower.",
        "The Sky Bar sits in a tower from 1906.",
        "Built for 1,200 workers, 3.5 miles from Mount Rainier.",
        "O'Dea Street has a bar in Paul's tower.",      // a straight apostrophe where the summary has a curly one
        "Tacoma's best known tower has a bar.",
        "A bar? Yes, in a tower: Drinks are up there.", // each sentence may begin with any word
        "Kelly's Sky Bar is in Hall Nine.",             // both from the place's name
        "Go up to number 9.",                           // a number from the place's name
        "“Drinks” are up there.",                       // a quotation mark before the first word
        "It is a “tower.” Drinks are up there."         // a quotation mark after the end of a sentence
    })
    void whatTheSummarySaysPasses(String text) {
        assertThat(problem(text, "Its “Sky Bar” opened")).isEmpty();
    }

    @Test
    void quoteMustBeInTheSummaryWordForWord() {
        assertThat(problem("A bar.", "Its \"Sky Bar\" opened")).isEmpty(); // straight quotation marks
        assertThat(problem("A bar.", "It was built in 1906 [...] 3.5 miles from Mount Rainier")).isEmpty();
        assertThat(problem("A bar.", "It was built in 1907")).contains(Problem.QUOTE);
        assertThat(problem("A bar.", "It was built in 1906 [...] by a king")).contains(Problem.QUOTE);
        assertThat(problem("A bar.", "It was built in 1906 [...] ")).contains(Problem.QUOTE);
        assertThat(problem("A bar.", " ")).contains(Problem.QUOTE);
    }

    /** An edit that only changes the white space or the kind of dash does not touch the words. */
    @ParameterizedTest
    @ValueSource(strings = {
        "in Tacoma. It was built", "in Tacoma.  It was built", "in Tacoma.\nIt was built", "in Tacoma.\u00a0It was built"
    })
    void whiteSpaceAndDashesDoNotCount(String passage) {
        assertThat(problem("A bar.", passage)).isEmpty();
        assertThat(WrittenHookCheck.problem(new WrittenHook("Q1", "A bar.", "in Tacoma. It was built", Review.SUGGEST, null), "Kelly Hall Nine",
                "A landmark " + passage + " in 1906.")).isEmpty();
        assertThat(problem("A bar.", "a brick - and - tile front")).isEmpty();
    }

    @Test
    void numbersMustBeInTheSummary() {
        assertThat(problem("A tower from 1907.", "It was built in 1906")).contains(Problem.NUMBER);
        assertThat(problem("A tower with 190 rooms.", "It was built in 1906")).contains(Problem.NUMBER); // part of 1906
        assertThat(problem("A tower for 200 workers.", "It was built in 1906")).contains(Problem.NUMBER); // of 1,200
    }

    @Test
    void namesMustBeInTheSummary() {
        assertThat(problem("A tower in Seattle.", "It was built in 1906")).contains(Problem.NAME);
        assertThat(problem("A tower like the Skyline.", "It was built in 1906")).contains(Problem.NAME); // only "Sky"
        assertThat(problem("A tower of the Paulists.", "It was built in 1906")).contains(Problem.NAME);
    }

    @Test
    void firstProblemIsReported() {
        assertThat(problem("A tower from 1907 in Seattle.", "by a king")).contains(Problem.QUOTE);
        assertThat(problem("A tower from 1907 in Seattle.", "It was built in 1906")).contains(Problem.NUMBER);
    }

    private static Optional<Problem> problem(String text, String basedOn) {
        return WrittenHookCheck.problem(new WrittenHook("Q1", text, basedOn, Review.SUGGEST, null), "Kelly Hall Nine, No. 9", SUMMARY);
    }
}
