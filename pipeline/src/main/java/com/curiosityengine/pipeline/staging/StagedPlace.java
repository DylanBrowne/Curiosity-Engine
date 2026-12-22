package com.curiosityengine.pipeline.staging;

import java.util.List;

/**
 * A cleaned, typed place. {@code description}, {@code wikipediaEnTitle}, {@code osmRelationId}
 * and {@code imageFile} may be null.
 *
 * @param labelLang  language code of {@code label} (en, mul, or a fallback language)
 * @param instanceOf QIDs of the item's types (Wikidata P31), e.g. Q1440300 "observation tower"
 * @param imageFile  Commons file name from Wikidata P18, without the {@code File:} prefix
 * @param links      statements to other items for the whitelisted properties, without self-links or duplicates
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
        String osmRelationId,
        String imageFile,
        List<PlaceLink> links) {

    public StagedPlace {
        instanceOf = List.copyOf(instanceOf);
        links = List.copyOf(links);
    }
}
