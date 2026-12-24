package com.curiosityengine.pipeline.staging;

import java.util.List;

/**
 * A cleaned, typed place. {@code description}, {@code wikipediaEnTitle} and {@code imageFile}
 * may be null.
 *
 * @param labelLang  language code of {@code label} (en, mul, or a fallback language)
 * @param instanceOf QIDs of the item's types (Wikidata P31), e.g. Q1440300 "observation tower"
 * @param osmClaims  OpenStreetMap feature IDs Wikidata claims for the place, e.g. "r237385" (n, w or r plus
 *                   the number), without duplicates
 * @param imageFile  Commons file name from Wikidata P18, without the {@code File:} prefix
 * @param links      statements to other items for the whitelisted properties, without self-links or duplicates
 * @param externalIds the place's IDs in other catalogs (MusicBrainz, Open Library), without duplicates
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
        List<String> osmClaims,
        String imageFile,
        List<PlaceLink> links,
        List<ExternalId> externalIds) {

    public StagedPlace {
        instanceOf = List.copyOf(instanceOf);
        osmClaims = List.copyOf(osmClaims);
        links = List.copyOf(links);
        externalIds = List.copyOf(externalIds);
    }
}
