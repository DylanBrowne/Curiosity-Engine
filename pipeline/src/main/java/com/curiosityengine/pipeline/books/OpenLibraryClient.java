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
 * Reads lists of works from Open Library's search. Only the fields we use are asked for: never descriptions
 * or covers, which are more than facts, and no license covers them.
 */
@Component
class OpenLibraryClient {

    private static final Pattern AUTHOR_ID = Pattern.compile("OL[0-9]+A");
    private static final String PLACE_PREFIX = "place:";
    private static final String FIELDS = "key,title,author_name,author_key,first_publish_year,edition_count";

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
        return PLACE_PREFIX + (label + " " + suffix).toLowerCase(Locale.ROOT).replace(' ', '_');
    }

    /**
     * The works about a place, most editions first. A place nobody has written about has no works. The search
     * is asked, not the subject page: that one also says who has borrowed what and until when, so it changes
     * all the time.
     *
     * @param subjectKey a place subject, such as {@code place:port_townsend_(wash.)}
     * @throws UpstreamException if the list could not be fetched
     */
    FetchedJson subject(String subjectKey) {
        String name = subjectKey.startsWith(PLACE_PREFIX) ? subjectKey.substring(PLACE_PREFIX.length()) : "";
        if (name.isBlank()) {
            throw new IllegalArgumentException("Not an Open Library place subject: " + subjectKey);
        }
        // The name comes from data that strangers edit, and goes into a query: escaped, it cannot end the
        // quoted value, and encoded, it cannot add a parameter.
        String query = "place_key:\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        // URLEncoder is for forms, where a space is "+".
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8).replace("+", "%20");
        return search("subject:" + subjectKey, encoded, 50);
    }

    /** The works of an author, most editions first. Same failures as {@link #subject}. */
    FetchedJson author(String authorId) {
        // The ID comes from data that strangers edit, and goes into a URL.
        if (!AUTHOR_ID.matcher(authorId).matches()) {
            throw new IllegalArgumentException("Not an Open Library author ID: " + authorId);
        }
        return search("author:" + authorId, "author_key:" + authorId, 10);
    }

    private FetchedJson search(String key, String encodedQuery, int limit) {
        URI uri = URI.create("%s/search.json?q=%s&fields=%s&sort=editions&limit=%d"
                .formatted(baseUrl, encodedQuery, FIELDS, limit));
        String body = http.get(uri);
        requireList(uri, body);
        return new FetchedJson(key, body, uri.toString(), Instant.now());
    }

    /** An error object or a maintenance page can come with HTTP 200, and must not be stored as a list. */
    private void requireList(URI uri, String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (JacksonException e) {
            throw new UpstreamException(uri, 200, "not valid JSON", e);
        }
        if (!root.path("docs").isArray()) {
            throw new UpstreamException(uri, 200, "no \"docs\" array in response", null);
        }
    }
}
