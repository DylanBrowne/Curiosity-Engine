package com.curiosityengine.pipeline.music;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for calls to MusicBrainz ({@code curiosity.musicbrainz.*}). The User-Agent is the shared one,
 * {@code curiosity.http.user-agent}.
 *
 * @param apiUrl      root of the web service. A trailing slash is removed: with one, every request would go to an
 *                    address that does not exist, and every venue would look as if it were gone.
 * @param minDelayMs  minimum gap between consecutive requests. MusicBrainz allows one a second; we leave
 *                    twice that.
 * @param maxAttempts total attempts per request, including the first. More than for other sources,
 *                    because the service often answers 503 when busy.
 */
@ConfigurationProperties("curiosity.musicbrainz")
record MusicBrainzProperties(
        @DefaultValue("https://musicbrainz.org/ws/2") URI apiUrl,
        @DefaultValue("2000") long minDelayMs,
        @DefaultValue("5") int maxAttempts) {

    MusicBrainzProperties {
        if (apiUrl == null || !apiUrl.isAbsolute()) {
            throw new IllegalArgumentException("curiosity.musicbrainz.api-url must be an absolute URL");
        }
        apiUrl = URI.create(apiUrl.toString().replaceFirst("/+$", ""));
        if (minDelayMs < 0) {
            throw new IllegalArgumentException("curiosity.musicbrainz.min-delay-ms must be >= 0");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("curiosity.musicbrainz.max-attempts must be >= 1");
        }
    }
}
