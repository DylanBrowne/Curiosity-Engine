package com.curiosityengine.pipeline.story;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class SentenceSplitterTest {

    @Test
    void sentencesEndAtTheirPunctuation() {
        assertThat(SentenceSplitter.split("It burned in 1889. Who did it? Nobody knows! 1890 was quiet."))
                .containsExactly("It burned in 1889.", "Who did it?", "Nobody knows!", "1890 was quiet.");
    }

    @Test
    void abbreviationsDoNotEndASentence() {
        for (String sentence : List.of(
                "The choir of St. Mark's sings on Sundays.",
                "It was rated by the A.M.A. Committee in 1910.",
                "The land belongs to the U.S. Army today.",
                "The road to Mt. Rainier starts here.",
                "The outlaw J. D. Howard hid in the cellar.",
                "Engine House No. 1 still stands.",
                "It was built for Gov. Elisha P. Ferry by Dr. Smith.",
                "The mill of Smith & Co. Lumber closed.",
                "The fort (est. 1856) guarded the bay.",
                "Some trees, e.g. Douglas firs, are older.",
                "A statue of Martin Luther King Jr. Way walkers know stands here.",
                "Chateau Ste. Michelle is a winery.",
                "The sculpture is by Lee Kelly (b. 1932) of Oregon.",
                "Msgr. O'Dea and Cmdr. Perry met at the Univ. Library.",
                "The Dept. Store on Rt. Nine faces Aurora Pkwy. North.",
                "It is Batman v. The Joker at the park.",
                "The match of Seattle vs. The World drew crowds.",
                "They met Mr. When and Mrs. Now at Mt. Si.",
                "Ask for Dr. He at the desk.")) {
            assertThat(SentenceSplitter.split(sentence)).containsExactly(sentence);
        }
    }

    /** Each was broken in a real summary. */
    @Test
    void marksInsideASentenceDoNotEndIt() {
        assertThat(List.of(
                "Much of the session was issued in 1971 by Impulse! Records as Live in Seattle.",
                "It carries Morning Edition, Wait Wait... Don't Tell Me! and Fresh Air.",
                "Its full address is 5810 Cowen Pl. N.E., Seattle, WA 98105.",
                "The work measures 246 x 132 x 126 in. (624.8 x 335.3 x 320 cm).",
                "The owner had intended to expand the 8oz. Burger Bar chain.",
                "The show is Wait… Don't Tell Me."))
                .allSatisfy(sentence -> assertThat(SentenceSplitter.split(sentence)).containsExactly(sentence));
    }

    @Test
    void exclamationOrEllipsisStillEndsASentence() {
        assertThat(SentenceSplitter.split(
                "It was issued by Impulse! The label closed... It moved… He said \"Wait...\" Nobody did."))
                .containsExactly("It was issued by Impulse!", "The label closed...", "It moved…",
                        "He said \"Wait...\"", "Nobody did.");
    }

    @Test
    void sentenceEndingInAnAbbreviationStillEnds() {
        assertThat(SentenceSplitter.split("It is the oldest in the U.S. The park opened later."))
                .containsExactly("It is the oldest in the U.S.", "The park opened later.");
        assertThat(SentenceSplitter.split("He moved to Washington, D.C. In 1901 he returned."))
                .containsExactly("He moved to Washington, D.C.", "In 1901 he returned.");
        assertThat(SentenceSplitter.split("It was run by Boeing Co. It closed."))
                .containsExactly("It was run by Boeing Co.", "It closed.");
    }

    @Test
    void quotesAndBracketsStayWithTheirSentence() {
        assertThat(SentenceSplitter.split(
                "They call it \"The Rock.\" It is old (very old.) He said “no.” 'Fine.' Done."))
                .containsExactly("They call it \"The Rock.\"", "It is old (very old.)", "He said “no.”",
                        "'Fine.'", "Done.");
        assertThat(SentenceSplitter.split("It is a museum. \"Old Ironsides\" is inside. (It floats.)"))
                .containsExactly("It is a museum.", "\"Old Ironsides\" is inside.", "(It floats.)");
    }

    @Test
    void quotationIsNotBrokenApart() {
        for (String sentence : List.of(
                "A critic wrote, \"It may be young. It is not modern.\"",
                "The chief said: “Enough is enough. We need to get back.”",
                "Their slogans read \"Built Green? Nope black!\" on the fence.")) {
            assertThat(SentenceSplitter.split(sentence + " It closed."))
                    .containsExactly(sentence, "It closed.");
        }
    }

    /** Wikipedia has some, and one must not join everything after it. */
    @Test
    void quoteWithoutItsPartnerDoesNotJoinSentences() {
        assertThat(SentenceSplitter.split("It hosted a Party\" in June. It was part of \"Fire Stations. It closed."))
                .containsExactly("It hosted a Party\" in June.", "It was part of \"Fire Stations.", "It closed.");
        assertThat(SentenceSplitter.split("It is “flattened. It is square. Then “Fine.” Done."))
                .containsExactly("It is “flattened.", "It is square.", "Then “Fine.”", "Done.");
    }

    @Test
    void lowerCaseAfterAPeriodDoesNotEndASentence() {
        assertThat(SentenceSplitter.split("The show Jeopardy! was taped at approx. noon."))
                .containsExactly("The show Jeopardy! was taped at approx. noon.");
    }

    @Test
    void lineBreakAfterClosingPunctuationEndsASentence() {
        assertThat(SentenceSplitter.split("A park in the U.S.\nIts pond is deep!\r\n\r\n(It floats.)\nDone…"))
                .containsExactly("A park in the U.S.", "Its pond is deep!", "(It floats.)", "Done…");
    }

    /** Neither half of it may be offered. */
    @Test
    void sentenceCutByALineBreakIsLeftOut() {
        assertThat(SentenceSplitter.split(
                "It is old. It is a high school in Seattle,\n \n located in Mount Baker. It is big.\nIt is open."))
                .containsExactly("It is old.", "It is big.", "It is open.");
        for (String cut : List.of("the", "Seattle,", "are:", "Arts;", "(Tacoma City Theaters)", "\"patterns of")) {
            assertThat(SentenceSplitter.split("It closed. It was near " + cut + "\nthe bay. It burned."))
                    .as(cut)
                    .containsExactly("It closed.", "It burned.");
        }
    }

    /** The line after them is left out too: it may be the other half of the last one. */
    @Test
    void headingsAndListItemsAreNotSentences() {
        assertThat(SentenceSplitter.split("History")).isEmpty();
        assertThat(SentenceSplitter.split(
                "The buildings include:\nKing County Courthouse (1916)\nSeattle City Hall (2005)\nAll are downtown."))
                .isEmpty();
        assertThat(SentenceSplitter.split("It is a museum.\n\nCollections\nIt has grown. It is free."))
                .containsExactly("It is a museum.", "It is free.");
    }

    @Test
    void unfinishedLastPieceOfTheTextIsLeftOut() {
        assertThat(SentenceSplitter.split("It is a park. The boundaries of the area are"))
                .containsExactly("It is a park.");
    }

    @Test
    void everySentenceIsInTheText() {
        String text = "  Port Townsend  is a city.\u00a0 It has 10,148 people.\n\u00a0In 1.5 miles, see Mt. Baker.  ";

        List<String> sentences = SentenceSplitter.split(text);

        assertThat(sentences).containsExactly(
                "Port Townsend  is a city.", "It has 10,148 people.", "In 1.5 miles, see Mt. Baker.");
        assertThat(sentences).allSatisfy(sentence -> assertThat(text).contains(sentence));
    }

    @Test
    void emptyTextGivesNothing() {
        assertThat(SentenceSplitter.split("")).isEmpty();
        assertThat(SentenceSplitter.split(" \n\u00a0\n ")).isEmpty();
    }
}
