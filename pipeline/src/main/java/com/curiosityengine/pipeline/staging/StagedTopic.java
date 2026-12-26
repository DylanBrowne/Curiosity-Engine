package com.curiosityengine.pipeline.staging;

import java.util.List;

/**
 * A cleaned item that places link to (an architect, a style, ...). Unlike a place it has no
 * coordinates. {@code description}, {@code wikipediaEnTitle} and {@code imageFile} may be null.
 *
 * @param labelLang  language code of {@code label} (en, mul, or a fallback language)
 * @param instanceOf QIDs of the item's types (Wikidata P31), e.g. Q5 "human"
 * @param imageFile  Commons file name from Wikidata P18, without the {@code File:} prefix
 * @param externalIds the item's IDs in other catalogs (Open Library), without duplicates
 * @param sitelinks  how many Wikipedias and sister sites have a page about the item, a measure of how well known it is
 */
public record StagedTopic(
        String qid,
        String label,
        String labelLang,
        String description,
        List<String> instanceOf,
        String wikipediaEnTitle,
        String imageFile,
        List<ExternalId> externalIds,
        int sitelinks) {

    public StagedTopic {
        instanceOf = List.copyOf(instanceOf);
        externalIds = List.copyOf(externalIds);
    }
}
