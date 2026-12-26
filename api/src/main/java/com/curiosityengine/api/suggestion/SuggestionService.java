package com.curiosityengine.api.suggestion;

import com.curiosityengine.api.ReadsOneGraph;
import com.curiosityengine.api.error.NoPlaceInRangeException;
import com.curiosityengine.api.error.NoSuggestionsException;
import com.curiosityengine.api.page.PageService;
import org.springframework.stereotype.Service;

/** Picks a place and puts its page next to it. Both come from the same build of the graph. */
@Service
class SuggestionService {

    private final SuggestionRepository suggestions;

    private final PageService pages;

    SuggestionService(SuggestionRepository suggestions, PageService pages) {
        this.suggestions = suggestions;
        this.pages = pages;
    }

    /**
     * @throws NoPlaceInRangeException if there are places to suggest, but none in the range
     * @throws NoSuggestionsException if there is no place to suggest at all
     */
    @ReadsOneGraph
    Suggestion random(Range range) {
        SuggestionRepository.Pick pick = suggestions.random(range).orElseThrow(() -> nothingFor(range));
        Double km = pick.km() == null ? null : Math.round(pick.km() * 10) / 10.0;
        return new Suggestion(km, pages.page(pick.qid()));
    }

    /** Why nothing was picked. Without ends every place counts, so then there is none. */
    private RuntimeException nothingFor(Range range) {
        if (range.hasEnds()) {
            var closest = suggestions.closest(range);
            if (closest.isPresent()) {
                return new NoPlaceInRangeException(range.minKm(), range.maxKm(), closest.get());
            }
        }
        return new NoSuggestionsException();
    }
}
