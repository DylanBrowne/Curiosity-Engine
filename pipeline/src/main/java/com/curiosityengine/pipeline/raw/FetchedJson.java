package com.curiosityengine.pipeline.raw;

import java.time.Instant;

/**
 * One JSON record as received from a source without revision numbers.
 *
 * @param key  what we asked for, which the record itself need not repeat
 * @param json the response body, unchanged
 */
public record FetchedJson(String key, String json, String sourceUrl, Instant fetchedAt) {}
