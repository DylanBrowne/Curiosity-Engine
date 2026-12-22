package com.curiosityengine.pipeline.mediawiki;

import java.time.Instant;

/**
 * One MediaWiki page (a Wikipedia article or a Commons file) as received.
 *
 * @param requestedTitle the title we asked for, before the API normalized or redirected it; for
 *                       Commons, the file name without the {@code File:} prefix
 * @param sourceUrl      the first request of the batch that produced it, kept for provenance
 * @param json           the page's element of {@code query.pages}, serialized compactly; fields from
 *                       continuation responses are merged in
 */
public record FetchedPage(String requestedTitle, String sourceUrl, String json, Instant fetchedAt) {}
