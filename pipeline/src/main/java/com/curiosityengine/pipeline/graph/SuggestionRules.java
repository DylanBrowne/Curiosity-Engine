package com.curiosityengine.pipeline.graph;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The rules that decide which places may be suggested, that is, put forward by the app on its own. Pure rules, no
 * I/O.
 */
@Component
class SuggestionRules {

    /** The rule that drops a place, in the order the rules are checked. */
    enum DroppedBy {
        NOTHING_TO_SHOW, SCHOOL, GONE, CLOSED, EXCEPTION, NO_DESTINATION, UNKNOWN, CLOSED_FOR_NOW, NOT_READ;

        /**
         * Whether a trail must go around such a place. No trail ends at a place that any rule drops, but one that is no
         * destination may link two others, as a library system links its libraries. Of the rest the app only knows too
         * little.
         */
        boolean isToBeAvoided() {
            return switch (this) {
                case SCHOOL, GONE, CLOSED, EXCEPTION, CLOSED_FOR_NOW -> true;
                case NOTHING_TO_SHOW, NO_DESTINATION, UNKNOWN, NOT_READ -> false;
            };
        }

        String dbValue() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * What somebody who read the place's summary decided (ADR 0012). {@code UNKNOWN}: nothing we know makes it
     * interesting, or nothing speaks for a way in. {@code DO_NOT_SUGGEST}: there is surely no way, or it is no place to
     * go to.
     */
    enum Review {
        NOT_READ, SUGGEST, UNKNOWN, CLOSED_FOR_NOW, DO_NOT_SUGGEST
    }

    /**
     * What the rules need to know about a place.
     *
     * @param types     its Wikidata types (P31)
     * @param summary   null if it has none
     * @param hasMoment whether it has a music moment
     * @param hasEnd    whether it has a closing date
     */
    record Candidate(String qid, List<String> types, String summary, boolean hasMoment, boolean hasEnd,
            Review review) {
    }

    private static final Pattern PARENTHESES = Pattern.compile("\\([^()]*\\)");

    /** Once for each level of parentheses inside parentheses. */
    private static final int PARENTHESES_DEPTH = 3;

    private static final Pattern WHITE_SPACE = Pattern.compile("\\s+", Pattern.UNICODE_CHARACTER_CLASS);

    /** The opening sentence of a summary says what the place is, or was. */
    private static final int OPENING_LENGTH = 600;

    private static final Pattern FIRST_VERB = Pattern.compile(
            "\\b(is|are|was|were)\\b(?: (?:also|once|originally|formerly|first))? (\\w+)",
            Pattern.UNICODE_CHARACTER_CLASS);

    private static final Set<String> PAST = Set.of("was", "were");

    /** "Was a restaurant" says that the restaurant is gone; "was built in 1894" does not. */
    private static final Set<String> NAMING_WORDS = Set.of("a", "an", "the", "one", "two", "part");

    private final SuggestionProperties props;

    SuggestionRules(SuggestionProperties props) {
        this.props = props;
    }

    /** The first rule that drops the place, or empty if it may be suggested. */
    Optional<DroppedBy> droppedBy(Candidate place) {
        boolean hasSummary = place.summary() != null && !place.summary().isBlank();
        if (!hasSummary && !place.hasMoment()) {
            return Optional.of(DroppedBy.NOTHING_TO_SHOW);
        }
        if (!Collections.disjoint(place.types(), props.schoolTypes())
                && !props.openSchools().containsKey(place.qid())) {
            return Optional.of(DroppedBy.SCHOOL);
        }
        if (readsAsGone(place.summary()) && !props.stillThere().containsKey(place.qid())) {
            return Optional.of(DroppedBy.GONE);
        }
        if (place.hasEnd()) {
            return Optional.of(DroppedBy.CLOSED);
        }
        if (props.never().containsKey(place.qid())) {
            return Optional.of(DroppedBy.EXCEPTION);
        }
        return switch (place.review()) {
            case SUGGEST -> Optional.empty();
            case DO_NOT_SUGGEST -> Optional.of(DroppedBy.NO_DESTINATION);
            case UNKNOWN -> Optional.of(DroppedBy.UNKNOWN);
            case CLOSED_FOR_NOW -> Optional.of(DroppedBy.CLOSED_FOR_NOW);
            // Without having read about a place, nobody can say that one may go there. Where music happened, one could.
            case NOT_READ -> place.hasMoment() ? Optional.empty() : Optional.of(DroppedBy.NOT_READ);
        };
    }

    /**
     * Whether the first "is" or "was" of a summary says that the place is gone. Parentheses are left out, because a
     * "was" inside them is about something else, such as a former name.
     */
    static boolean readsAsGone(String summary) {
        if (summary == null) {
            return false;
        }
        String text = summary;
        for (int i = 0; i < PARENTHESES_DEPTH; i++) {
            text = PARENTHESES.matcher(text).replaceAll("");
        }
        text = WHITE_SPACE.matcher(text).replaceAll(" ");
        Matcher verb = FIRST_VERB.matcher(text.substring(0, Math.min(text.length(), OPENING_LENGTH)));
        return verb.find() && PAST.contains(verb.group(1)) && NAMING_WORDS.contains(verb.group(2));
    }
}
