package com.curiosityengine.pipeline.staging;

import java.util.List;

/**
 * A cleaned, typed place. {@code description}, {@code wikipediaEnTitle} and {@code osmRelationId}
 * may be null.
 *
 * @param labelLang  language code of {@code label} (en, mul, or a fallback language)
 * @param instanceOf QIDs of the item's types (Wikidata P31), e.g. Q1440300 "observation tower"
 */
public record StagedPlace(
        String qid,
        String label,
        String labelLang,
        String description,
        double latitude,
        double longitude,
        List<String> instanceOf,
        String wikipediaEnTitle,
        String osmRelationId) {

    public StagedPlace {
        instanceOf = List.copyOf(instanceOf);
    }
}
