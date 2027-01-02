package com.curiosityengine.api.suggestion;

import com.curiosityengine.api.DiscoveryProperties;
import com.curiosityengine.api.ReadsOneGraph;
import com.curiosityengine.api.error.NoPlaceInRangeException;
import com.curiosityengine.api.error.NoSuggestionsException;
import com.curiosityengine.api.page.PageService;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Picks places and puts their pages or cards next to them. Both come from the same build of the graph. */
@Service
class SuggestionService {

    private final SuggestionRepository suggestions;

    private final SectionRepository sections;

    private final PageService pages;

    private final DiscoveryProperties discovery;

    SuggestionService(SuggestionRepository suggestions, SectionRepository sections, PageService pages,
            DiscoveryProperties discovery) {
        this.suggestions = suggestions;
        this.sections = sections;
        this.pages = pages;
        this.discovery = discovery;
    }

    /**
     * A place with a hook, or for a share of the requests a lesser-known one.
     *
     * @throws NoPlaceInRangeException if there are places to suggest, but none in the range
     * @throws NoSuggestionsException if there is no place to suggest at all
     */
    @ReadsOneGraph
    Suggestion random(Range range) {
        boolean littleKnown = ThreadLocalRandom.current().nextDouble() < discovery.littleKnownShare();
        SuggestionRepository.Pick pick = suggestions.random(range, littleKnown).orElseThrow(() -> nothingFor(range));
        Double km = pick.km() == null ? null : Math.round(pick.km() * 10) / 10.0;
        return new Suggestion(km, pages.page(pick.qid()));
    }

    /**
     * Places in the section, spread over it, without the excluded ones and with the wanted one first. A section without
     * places is an empty list.
     *
     * @throws NoSuggestionsException if there is no place to suggest at all
     */
    @ReadsOneGraph
    Places inSection(Section section, @Nullable String include, List<String> exclude) {
        SectionRepository.Picks picks = sections.pick(section, include, exclude);
        if (!picks.anySuggested()) {
            throw new NoSuggestionsException();
        }
        return new Places(pages.cards(picks.qids()), picks.total(), picks.open() - picks.qids().size());
    }

    /**
     * Where all places are that may be suggested.
     *
     * @throws NoSuggestionsException if there is no place to suggest at all
     */
    @ReadsOneGraph
    PlacePositions positions() {
        List<PlacePosition> positions = suggestions.positions();
        if (positions.isEmpty()) {
            throw new NoSuggestionsException();
        }
        return new PlacePositions(positions);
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
