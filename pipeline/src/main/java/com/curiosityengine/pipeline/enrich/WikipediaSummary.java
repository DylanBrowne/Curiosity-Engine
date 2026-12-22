package com.curiosityengine.pipeline.enrich;

/**
 * A parsed English Wikipedia intro.
 *
 * @param title      the resolved article title (after redirects)
 * @param pageId     MediaWiki page id
 * @param revisionId revision the extract was taken from
 * @param extract    plain-text intro
 * @param sourceUrl  canonical article URL
 * @param license    always {@code CC-BY-SA-4.0}
 */
public record WikipediaSummary(
        String title, long pageId, long revisionId, String extract, String sourceUrl, String license) {}
