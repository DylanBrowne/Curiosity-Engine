package com.curiosityengine.pipeline.books;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for calls to Open Library ({@code curiosity.openlibrary.*}). The User-Agent is the shared one,
 * {@code curiosity.http.user-agent}.
 *
 * @param baseUrl     root of the site. A trailing slash is removed, so that requests do not get two.
 * @param minDelayMs  minimum gap between consecutive requests
 * @param maxAttempts total attempts per request, including the first
 */
@ConfigurationProperties("curiosity.openlibrary")
record OpenLibraryProperties(
        @DefaultValue("https://openlibrary.org") URI baseUrl,
        @DefaultValue("1000") long minDelayMs,
        @DefaultValue("3") int maxAttempts) {

    OpenLibraryProperties {
        if (baseUrl == null || !baseUrl.isAbsolute()) {
            throw new IllegalArgumentException("curiosity.openlibrary.base-url must be an absolute URL");
        }
        baseUrl = URI.create(baseUrl.toString().replaceFirst("/+$", ""));
        if (minDelayMs < 0) {
            throw new IllegalArgumentException("curiosity.openlibrary.min-delay-ms must be >= 0");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("curiosity.openlibrary.max-attempts must be >= 1");
        }
    }
}
