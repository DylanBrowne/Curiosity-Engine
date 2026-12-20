package com.curiosityengine.pipeline.wikidata;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Politeness settings shared by every outbound HTTP call ({@code curiosity.http.*}).
 *
 * @param userAgent   sent on every request. Wikimedia asks automated clients to identify themselves
 *                    with contact info; set your own in local config, never commit a personal email.
 * @param minDelayMs  minimum gap between consecutive requests
 * @param maxAttempts total attempts per request, including the first, for retryable failures
 */
@ConfigurationProperties("curiosity.http")
public record HttpProperties(
        @DefaultValue("CuriosityEngine/0.1 (development build; set curiosity.http.user-agent)") String userAgent,
        @DefaultValue("1000") long minDelayMs,
        @DefaultValue("3") int maxAttempts) {

    public HttpProperties {
        if (userAgent == null || userAgent.isBlank()) {
            throw new IllegalArgumentException("curiosity.http.user-agent must not be blank");
        }
        if (minDelayMs < 0) {
            throw new IllegalArgumentException("curiosity.http.min-delay-ms must be >= 0");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("curiosity.http.max-attempts must be >= 1");
        }
    }
}
