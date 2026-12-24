package com.curiosityengine.pipeline.music;

import com.curiosityengine.pipeline.raw.FetchedJson;
import com.curiosityengine.pipeline.wikidata.HttpFetcher;
import com.curiosityengine.pipeline.wikidata.HttpProperties;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads venue and release records from MusicBrainz. Only core data is asked for: never tags, ratings or
 * annotations, which are not CC0.
 */
@Component
class MusicBrainzClient {

    private static final Pattern MBID =
            Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    private final HttpFetcher http;
    private final URI apiUrl;
    private final ObjectMapper mapper;

    MusicBrainzClient(MusicBrainzProperties properties, HttpProperties shared, ObjectMapper mapper) {
        // A fetcher of our own, because MusicBrainz needs a longer gap and more attempts than the shared one.
        this.http = new HttpFetcher(
                new HttpProperties(shared.userAgent(), properties.minDelayMs(), properties.maxAttempts()));
        this.apiUrl = properties.apiUrl();
        this.mapper = mapper;
    }

    /**
     * The venue (a MusicBrainz "place") with what was recorded, released and held there.
     *
     * @return empty if MusicBrainz has no such record
     * @throws UpstreamException if the record could not be fetched
     */
    Optional<FetchedJson> venue(String mbid) {
        return record("place", mbid, "recording-rels+release-rels+event-rels+artist-credits");
    }

    /**
     * The release with its artists, its recordings with theirs, and the places it was made at. Same results and
     * failures as {@link #venue}.
     */
    Optional<FetchedJson> release(String mbid) {
        return record("release", mbid, "artist-credits+recordings+place-rels");
    }

    private Optional<FetchedJson> record(String type, String mbid, String includes) {
        // The ID comes from data that strangers edit, and goes into a URL.
        if (!MBID.matcher(mbid).matches()) {
            throw new IllegalArgumentException("Not a MusicBrainz ID: " + mbid);
        }
        URI uri = URI.create("%s/%s/%s?fmt=json&inc=%s".formatted(apiUrl, type, mbid, includes));
        String body;
        try {
            body = http.get(uri);
        } catch (UpstreamException e) {
            if (e.status() == 404) {
                return Optional.empty();
            }
            throw e;
        }
        requireRecord(uri, body);
        return Optional.of(new FetchedJson(mbid, body, uri.toString(), Instant.now()));
    }

    /** An error object or a maintenance page can come with HTTP 200, and must not be stored as a record. */
    private void requireRecord(URI uri, String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (JacksonException e) {
            throw new UpstreamException(uri, 200, "not valid JSON", e);
        }
        if (!root.path("id").isString()) {
            throw new UpstreamException(uri, 200, "no record ID in response", null);
        }
    }
}
