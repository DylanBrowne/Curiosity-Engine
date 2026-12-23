package com.curiosityengine.pipeline.books;

import com.curiosityengine.pipeline.raw.FetchedJson;
import com.curiosityengine.pipeline.wikidata.HttpFetcher;
import com.curiosityengine.pipeline.wikidata.HttpProperties;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads lists of works from Open Library. Descriptions and covers are never asked for: they are more than
 * facts, and no license covers them.
 */
@Component
class OpenLibraryClient {

    private static final Pattern AUTHOR_ID = Pattern.compile("OL[0-9]+A");

    private final HttpFetcher http;
    private final URI baseUrl;
    private final ObjectMapper mapper;

    OpenLibraryClient(OpenLibraryProperties properties, HttpProperties shared, ObjectMapper mapper) {
        // A fetcher of our own, so that the gap and the attempts can be set for this service alone.
        this.http = new HttpFetcher(
                new HttpProperties(shared.userAgent(), properties.minDelayMs(), properties.maxAttempts()));
        this.baseUrl = properties.baseUrl();
        this.mapper = mapper;
    }

    /** The subject key of the works about a place, such as {@code place:port_townsend_(wash.)}. */
    static String placeSubject(String label, String suffix) {
        return "place:" + (label + " " + suffix).toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    /**
     * The works of a subject, most editions first. A subject nobody has used has no works.
     *
     * @throws UpstreamException if the list could not be fetched
     */
    FetchedJson subject(String subjectKey) {
        // The key comes from data that strangers edit, and goes into a URL: encoded whole, it stays one
        // segment of the path. URLEncoder is for forms, where a space is "+", which a path does not allow.
        String segment = URLEncoder.encode(subjectKey, StandardCharsets.UTF_8).replace("+", "%20");
        return list("subject:" + subjectKey, "/subjects/" + segment + ".json?limit=50", "works");
    }

    /** The works of an author, most editions first. Same failures as {@link #subject}. */
    FetchedJson author(String authorId) {
        // The ID comes from data that strangers edit, and goes into a URL.
        if (!AUTHOR_ID.matcher(authorId).matches()) {
            throw new IllegalArgumentException("Not an Open Library author ID: " + authorId);
        }
        return list("author:" + authorId, "/search.json?q=author_key:" + authorId
                + "&fields=key,title,author_name,author_key,first_publish_year,edition_count&sort=editions&limit=10",
                "docs");
    }

    private FetchedJson list(String key, String pathAndQuery, String arrayName) {
        URI uri = URI.create(baseUrl + pathAndQuery);
        String body = http.get(uri);
        requireList(uri, body, arrayName);
        return new FetchedJson(key, body, uri.toString(), Instant.now());
    }

    /** An error object or a maintenance page can come with HTTP 200, and must not be stored as a list. */
    private void requireList(URI uri, String body, String arrayName) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (JacksonException e) {
            throw new UpstreamException(uri, 200, "not valid JSON", e);
        }
        if (!root.path(arrayName).isArray()) {
            throw new UpstreamException(uri, 200, "no \"" + arrayName + "\" array in response", null);
        }
    }
}
