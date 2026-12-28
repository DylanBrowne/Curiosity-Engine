package com.curiosityengine.pipeline.graph;

import com.curiosityengine.pipeline.graph.SuggestionRules.Review;
import java.time.LocalDate;

/**
 * One line of the file of written hooks (ADR 0011): what somebody found out by reading about a place on Wikipedia.
 *
 * @param text    the hook, or empty if whoever read about the place found no reason to go
 * @param basedOn the exact words of the article the hook rests on, several passages joined with {@code " [...] "}
 * @param review    whether the app may lead there (ADR 0012). A place with a hook is one to go to, or closed for now.
 * @param lookAgain when to find out whether a place that is closed for now is open again, null for every other place
 */
record WrittenHook(String qid, String text, String basedOn, Review review, LocalDate lookAgain) {

    boolean isEmpty() {
        return text.isEmpty();
    }
}
