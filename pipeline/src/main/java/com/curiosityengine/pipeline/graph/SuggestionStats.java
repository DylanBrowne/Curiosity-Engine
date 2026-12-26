package com.curiosityengine.pipeline.graph;

import java.util.Collections;
import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * What the suggestion step of one graph build did with the curated places.
 *
 * @param suggested places that may be suggested
 * @param dropped   places left out, counted under the first rule that dropped each. Every rule has an entry, also
 *                  with 0, so a rule that stops catching anything can be seen.
 * @param notRead   places that only lack somebody who reads their summary, sorted
 * @param exceptionsListed         entries of {@code curiosity.suggestions.never}
 * @param exceptionsNotFound       those that match no item of the graph, sorted
 * @param exceptionsDroppedEarlier those that are places and that an earlier rule dropped
 */
record SuggestionStats(int suggested, SortedMap<SuggestionRules.DroppedBy, Integer> dropped, List<String> notRead,
        int exceptionsListed, List<String> exceptionsNotFound, int exceptionsDroppedEarlier) {

    SuggestionStats {
        SortedMap<SuggestionRules.DroppedBy, Integer> all = new TreeMap<>(dropped);
        for (SuggestionRules.DroppedBy rule : SuggestionRules.DroppedBy.values()) {
            all.putIfAbsent(rule, 0);
        }
        dropped = Collections.unmodifiableSortedMap(all);
        notRead = notRead.stream().sorted().toList();
        exceptionsNotFound = List.copyOf(exceptionsNotFound);
    }
}
