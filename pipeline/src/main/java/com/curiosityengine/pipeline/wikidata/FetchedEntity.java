package com.curiosityengine.pipeline.wikidata;

import java.time.Instant;

/**
 * One Wikidata entity as received.
 *
 * @param json      the entity's JSON object exactly as Wikidata returned it, serialized compactly
 * @param sourceUrl the request that produced it, kept for provenance
 */
public record FetchedEntity(String qid, String sourceUrl, String json, Instant fetchedAt) {}
