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

    private static final String ARTICLE = SUMMARY + "\n\n\n== Inside ==\nIt has 40 rooms. The Red Door is in the cellar.\n"
            + "A whale hangs over the stairs.";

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
                "A landmark " + passage + " in 1906.", null)).isEmpty();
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

    @Test
    void passageMayBeInTheArticle() {
        assertThat(problemWithArticle("A whale.", "A whale hangs over the stairs")).isEmpty();
        assertThat(problemWithArticle("A whale.", "It was built in 1906 [...] A whale hangs over the stairs")).isEmpty();
        assertThat(problemWithArticle("A whale.", "A whale hangs under the stairs")).contains(Problem.QUOTE);
        assertThat(problem("A whale.", "A whale hangs over the stairs")).contains(Problem.QUOTE);
        assertThat(problem("A whale.", "It was built in 1906 [...] A whale hangs over the stairs")).contains(Problem.QUOTE);
    }

    /** In a long article almost any number and name can be found somewhere. */
    @Test
    void theRestOfTheArticleProvesNothing() {
        assertThat(problemWithArticle("A whale and 40 rooms.", "A whale hangs over the stairs")).contains(Problem.NUMBER);
        assertThat(problemWithArticle("See the whale by the Red Door.", "A whale hangs over the stairs"))
                .contains(Problem.NAME);
    }

    @Test
    void quotedWordsProveNumbersAndNames() {
        assertThat(problemWithArticle("A whale and 40 rooms.", "It has 40 rooms [...] A whale hangs over the stairs"))
                .isEmpty();
        assertThat(problemWithArticle("See the whale by the Red Door.",
                "The Red Door is in the cellar [...] A whale hangs over the stairs")).isEmpty();
        assertThat(problemWithArticle("A whale in Tacoma since 1906.", "A whale hangs over the stairs"))
                .as("both from the introduction").isEmpty();
    }

    @Test
    void aPassageMayRunOverALineBreakOfTheArticle() {
        assertThat(problemWithArticle("A whale.", "in the cellar. A whale hangs")).isEmpty();
    }

    /** Otherwise the quoted words would prove a number that the text does not have: 200 out of 1,200. */
    @Test
    void aPassageMustNotCutANumberOrAWord() {
        assertThat(problem("A tower for 200 workers.", "200 workers. Its \"Sky Bar\"")).contains(Problem.QUOTE);
        assertThat(problem("A tower from 190.", "It was built in 190")).contains(Problem.QUOTE);
        assertThat(problem("A tower 3 miles away.", "in St. Paul's old tower, 3")).contains(Problem.QUOTE); // of 3.5
        assertThat(problem("A tower like the Rain.", "miles from Mount Rain")).contains(Problem.QUOTE);
        assertThat(problemWithArticle("A tower with 0 rooms.", "0 rooms. The Red Door")).contains(Problem.QUOTE);
        assertThat(problem("A tower for 1,200 workers.", "for 1,200 workers")).isEmpty();
    }

    /** Dea is not the name of the street. Only a possessive may be left off. */
    @Test
    void aPassageMustNotCutAWordAtAnApostrophe() {
        assertThat(problem("A bar on Dea Street.", "Dea Street in St. Paul's")).contains(Problem.QUOTE);
        assertThat(problem("A bar.", "\"Sky Bar\" opened on O")).contains(Problem.QUOTE);
        assertThat(problem("A tower.", "s old tower, 3.5 miles")).contains(Problem.QUOTE);
        assertThat(problem("A bar on O'Dea Street.", "O'Dea Street in St. Paul")).isEmpty();
    }

    /** A single number or name is somewhere in almost any long article, so quoting it alone would prove nothing. */
    @Test
    void aPassageNeedsThreeWords() {
        String whale = "A whale hangs over the stairs [...] ";

        assertThat(problemWithArticle("A whale over 40 rooms.", whale + "40")).contains(Problem.QUOTE);
        assertThat(problemWithArticle("The whale of the Red Door.", whale + "Red Door")).contains(Problem.QUOTE);
        assertThat(problem("A brick front.", "a brick -")).contains(Problem.QUOTE); // a dash is no word
        assertThat(problemWithArticle("A whale over 40 rooms.", whale + "It has 40")).isEmpty();
    }

    /** Nobody wrote such a sentence: it is the end of the introduction and the start of the article. */
    @Test
    void aPassageMustNotRunFromOneTextIntoTheOther() {
        String end = SUMMARY.substring(SUMMARY.indexOf("with a brick"));

        assertThat(problemWithArticle("A front.", end)).isEmpty();
        assertThat(problemWithArticle("A front.", end + " " + SUMMARY.substring(0, 10))).contains(Problem.QUOTE);
    }

    @Test
    void restsOnATextThatHasEveryPassage() {
        assertThat(WrittenHookCheck.restsOn("It was built in 1906 [...] 3.5 miles from Mount Rainier", SUMMARY)).isTrue();
        assertThat(WrittenHookCheck.restsOn("It was built in 1906 [...] It has 40 rooms", SUMMARY)).isFalse();
        assertThat(WrittenHookCheck.restsOn("It was built in 1906 [...] It has 40 rooms", ARTICLE)).isTrue();
    }

    private static Optional<Problem> problem(String text, String basedOn) {
        return problem(text, basedOn, null);
    }

    private static Optional<Problem> problemWithArticle(String text, String basedOn) {
        return problem(text, basedOn, ARTICLE);
    }

    private static Optional<Problem> problem(String text, String basedOn, String article) {
        return WrittenHookCheck.problem(new WrittenHook("Q1", text, basedOn, Review.SUGGEST, null), "Kelly Hall Nine, No. 9",
                SUMMARY, article);
    }
}
