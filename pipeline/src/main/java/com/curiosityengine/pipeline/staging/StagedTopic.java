package com.curiosityengine.pipeline.staging;

import java.util.List;

/**
 * A cleaned item that places link to (an architect, a style, ...). Unlike a place it has no
 * coordinates. {@code description} and {@code wikipediaEnTitle} may be null.
 *
 * @param labelLang  language code of {@code label} (en, mul, or a fallback language)
 * @param instanceOf QIDs of the item's types (Wikidata P31), e.g. Q5 "human"
 */
public record StagedTopic(
        String qid,
        String label,
        String labelLang,
        String description,
        List<String> instanceOf,
        String wikipediaEnTitle) {

    public StagedTopic {
        instanceOf = List.copyOf(instanceOf);
    }
}
