package com.curiosityengine.pipeline.graph;

import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.CLOSED;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.CLOSED_FOR_NOW;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.EXCEPTION;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.GONE;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.NOTHING_TO_SHOW;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.NOT_READ;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.NO_DESTINATION;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.SCHOOL;
import static com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy.UNKNOWN;
import static com.curiosityengine.pipeline.graph.SuggestionRules.Review.DO_NOT_SUGGEST;
import static com.curiosityengine.pipeline.graph.SuggestionRules.Review.SUGGEST;
import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.graph.SuggestionRules.Candidate;
import com.curiosityengine.pipeline.graph.SuggestionRules.DroppedBy;
import com.curiosityengine.pipeline.graph.SuggestionRules.Review;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SuggestionRulesTest {

    private static final String STANDING = "It is a park.";
    private static final String GONE_TEXT = "It was a restaurant.";
    private static final String HIGH_SCHOOL = "Q9826";

    private final SuggestionRules rules = new SuggestionRules(new SuggestionProperties(
            List.of(HIGH_SCHOOL), Map.of("Q2", "Open: classes for all"), Map.of("Q3", "Fort: still stands"),
            Map.of("Q4", "House: private home")));

    private static Candidate place(String qid, List<String> types, String summary) {
        return new Candidate(qid, types, summary, false, false, SUGGEST);
    }

    @Test
    void summaryIsEnough() {
        assertThat(rules.droppedBy(place("Q1", List.of(), STANDING))).isEmpty();
    }

    @Test
    void musicMomentAloneIsEnough() {
        assertThat(rules.droppedBy(new Candidate("Q1", List.of(), null, true, false, Review.NOT_READ))).isEmpty();
    }

    @Test
    void placeNobodyHasReadIsNotSuggested() {
        assertThat(rules.droppedBy(new Candidate("Q1", List.of(), STANDING, false, false, Review.NOT_READ)))
                .contains(NOT_READ);
    }

    /** Also where music happened: the hotel where somebody famous played once is no reason to go there today. */
    @Test
    void whatSomebodyFoundOutDecides() {
        for (boolean hasMoment : List.of(false, true)) {
            assertThat(droppedAfterReading(Review.SUGGEST, hasMoment)).isEmpty();
            assertThat(droppedAfterReading(DO_NOT_SUGGEST, hasMoment)).contains(NO_DESTINATION);
            assertThat(droppedAfterReading(Review.UNKNOWN, hasMoment)).contains(UNKNOWN);
            assertThat(droppedAfterReading(Review.CLOSED_FOR_NOW, hasMoment)).contains(CLOSED_FOR_NOW);
        }
    }

    private Optional<DroppedBy> droppedAfterReading(Review review, boolean hasMoment) {
        return rules.droppedBy(new Candidate("Q1", List.of(), STANDING, hasMoment, false, review));
    }

    @Test
    void withoutSummaryAndMomentThereIsNothingToShow() {
        assertThat(rules.droppedBy(place("Q1", List.of(), null))).contains(NOTHING_TO_SHOW);
        assertThat(rules.droppedBy(place("Q1", List.of(), " "))).contains(NOTHING_TO_SHOW);
    }

    @Test
    void schoolIsDropped() {
        assertThat(rules.droppedBy(place("Q1", List.of("Q41176", HIGH_SCHOOL), STANDING))).contains(SCHOOL);
    }

    @Test
    void schoolOpenToEveryoneStays() {
        assertThat(rules.droppedBy(place("Q2", List.of(HIGH_SCHOOL), STANDING))).isEmpty();
    }

    @Test
    void closingDateDrops() {
        assertThat(rules.droppedBy(new Candidate("Q1", List.of(), STANDING, false, true, SUGGEST))).contains(CLOSED);
    }

    @Test
    void exceptionDrops() {
        assertThat(rules.droppedBy(place("Q4", List.of(), STANDING))).contains(EXCEPTION);
    }

    @Test
    void firstRuleIsReported() {
        assertThat(rules.droppedBy(place("Q1", List.of(HIGH_SCHOOL), GONE_TEXT))).contains(SCHOOL);
    }

    /** Each place breaks two neighboring rules, so that only their order decides which one is reported. */
    @Test
    void rulesAreCheckedInOrder() {
        assertThat(rules.droppedBy(place("Q1", List.of(HIGH_SCHOOL), null))).contains(NOTHING_TO_SHOW);
        assertThat(rules.droppedBy(place("Q1", List.of(HIGH_SCHOOL), GONE_TEXT))).contains(SCHOOL);
        assertThat(rules.droppedBy(new Candidate("Q1", List.of(), GONE_TEXT, false, true, SUGGEST))).contains(GONE);
        assertThat(rules.droppedBy(new Candidate("Q4", List.of(), STANDING, false, true, SUGGEST))).contains(CLOSED);
        assertThat(rules.droppedBy(new Candidate("Q4", List.of(), STANDING, false, false, DO_NOT_SUGGEST)))
                .contains(EXCEPTION);
    }

    @Test
    void placeThatStillStandsStays() {
        assertThat(rules.droppedBy(place("Q1", List.of(), GONE_TEXT))).contains(GONE);
        assertThat(rules.droppedBy(place("Q3", List.of(), GONE_TEXT))).isEmpty();
    }

    @Test
    void anExceptionBeatsOnlyItsOwnRule() {
        assertThat(rules.droppedBy(place("Q2", List.of(HIGH_SCHOOL), GONE_TEXT))).contains(GONE);
        assertThat(rules.droppedBy(place("Q3", List.of(HIGH_SCHOOL), GONE_TEXT))).contains(SCHOOL);
    }

    @Test
    void databaseValuesAreLowerCase() {
        assertThat(NOTHING_TO_SHOW.dbValue()).isEqualTo("nothing_to_show");
        assertThat(EXCEPTION.dbValue()).isEqualTo("exception");
    }

    @Test
    void textThatSaysWasReadsAsGone() {
        assertThat(SuggestionRules.readsAsGone("Tin Table was a restaurant in Seattle.")).isTrue();
        assertThat(SuggestionRules.readsAsGone("The Kingdome (officially X) was a multi-purpose stadium.")).isTrue();
        assertThat(SuggestionRules.readsAsGone("The docks were originally part of a mill.")).isTrue();
        assertThat(SuggestionRules.readsAsGone("The Kingdome (officially X (Y)) was\n\nalso  the home.")).isTrue();
        assertThat(SuggestionRules.readsAsGone("The docks were two piers.")).isTrue();
        assertThat(SuggestionRules.readsAsGone("The Coliseum was an arena.")).isTrue();
        assertThat(SuggestionRules.readsAsGone("The Blue Moon was one of the taverns.")).isTrue();
    }

    @Test
    void nonBreakingSpaceIsASpace() {
        assertThat(SuggestionRules.readsAsGone("Tin Table was\u00a0a restaurant.")).isTrue();
    }

    @Test
    void otherTextDoesNotReadAsGone() {
        assertThat(SuggestionRules.readsAsGone("It is a former hotel.")).isFalse();
        assertThat(SuggestionRules.readsAsGone("The Burton Masonic Hall was built in 1894.")).isFalse();
        assertThat(SuggestionRules.readsAsGone(null)).isFalse();
        assertThat(SuggestionRules.readsAsGone("")).isFalse();
    }

    @Test
    void onlyTheFirstVerbCounts() {
        assertThat(SuggestionRules.readsAsGone("It is a park. It was a base.")).isFalse();
    }

    @Test
    void onlyTheFirst600CharactersCount() {
        assertThat(SuggestionRules.readsAsGone("x".repeat(600) + " It was a base.")).isFalse();
    }

    @Test
    void verbInParenthesesDoesNotCount() {
        assertThat(SuggestionRules.readsAsGone("Fort Casey (it was a base) is a park")).isFalse();
        assertThat(SuggestionRules.readsAsGone("Fort Casey (it (once) was a base) is a park")).isFalse();
        // Three levels: the outer pair, with the verb, is empty of others only in the third round.
        assertThat(SuggestionRules.readsAsGone("Fort Casey (it was a base (of (the) army)) is a park")).isFalse();
    }
}
