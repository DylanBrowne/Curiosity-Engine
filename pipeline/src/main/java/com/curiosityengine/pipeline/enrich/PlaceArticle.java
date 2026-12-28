package com.curiosityengine.pipeline.enrich;

import java.util.List;

/**
 * A current place with an English Wikipedia article.
 *
 * @param qid   Wikidata item id
 * @param title the English Wikipedia title
 * @param types its Wikidata types (P31)
 */
public record PlaceArticle(String qid, String title, List<String> types) {}
