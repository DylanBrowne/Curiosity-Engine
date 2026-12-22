package com.curiosityengine.pipeline.enrich;

/**
 * One item to enrich.
 *
 * @param qid Wikidata item id
 * @param key the English Wikipedia title (summaries) or the Commons file name (images)
 */
public record Target(String qid, String key) {}
