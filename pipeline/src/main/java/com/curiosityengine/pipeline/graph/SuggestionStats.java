package com.curiosityengine.pipeline.graph;

import java.util.Collections;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * What the suggestion step of one graph build did with the curated places.
 *
 * @param suggested places that may be suggested
 * @param dropped   places left out, counted under the first rule that dropped each. Every rule has an entry, also
 *                  with 0, so a rule that stops catching anything can be seen.
 */
record SuggestionStats(int suggested, SortedMap<SuggestionRules.DroppedBy, Integer> dropped) {

    SuggestionStats {
        SortedMap<SuggestionRules.DroppedBy, Integer> all = new TreeMap<>(dropped);
        for (SuggestionRules.DroppedBy rule : SuggestionRules.DroppedBy.values()) {
            all.putIfAbsent(rule, 0);
        }
        dropped = Collections.unmodifiableSortedMap(all);
    }
}
