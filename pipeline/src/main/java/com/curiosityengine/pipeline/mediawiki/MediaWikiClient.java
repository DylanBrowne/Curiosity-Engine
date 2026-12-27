package com.curiosityengine.pipeline.mediawiki;

import com.curiosityengine.pipeline.enrich.EnrichProperties;
import com.curiosityengine.pipeline.wikidata.HttpFetcher;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads English Wikipedia and Wikimedia Commons through the MediaWiki Action API
 * ({@code action=query}, {@code formatversion=2}).
 *
 * <p><b>Title mapping.</b> The API answers with canonical titles, not the ones we sent: it
 * normalizes them ({@code Space_Needle} becomes {@code Space Needle}) and, with
 * {@code redirects=1}, follows redirects ({@code Seattle Space Needle} becomes {@code Space Needle}).
 * Every method maps each response page back to the title we requested by applying the response's
 * {@code query.normalized} list and then its {@code query.redirects} list. Without this, an item
 * whose sitelink is a redirect or a non-canonical file name would silently get nothing.
 *
 * <p><b>Batch limits</b> are the API's limits for normal (non-bot) clients; a batch outside
 * {@code 1..limit} is rejected with {@link IllegalArgumentException} before any request.
 */
@Component
public class MediaWikiClient {

    /** Titles per {@code prop=info} revision check: the API's {@code titles} limit. */
    public static final int REVISION_BATCH = 50;

    /** Titles per extracts request: TextExtracts' {@code exlimit} maximum with {@code exintro}. */
    public static final int EXTRACT_BATCH = 20;

    /** Files per Commons {@code imageinfo} request: the API's {@code titles} limit. */
    public static final int FILE_BATCH = 50;

    private static final Logger log = LoggerFactory.getLogger(MediaWikiClient.class);
    private static final String FILE_PREFIX = "File:";
    private static final String METADATA_KEYS =
            "License|LicenseShortName|LicenseUrl|Artist|Credit|AttributionRequired|UsageTerms";

    private final HttpFetcher http;
    private final WikipediaProperties wikipedia;
    private final CommonsProperties commons;
    private final EnrichProperties enrich;
    private final ObjectMapper mapper;

    public MediaWikiClient(HttpFetcher http, WikipediaProperties wikipedia, CommonsProperties commons,
            EnrichProperties enrich, ObjectMapper mapper) {
        this.http = http;
        this.wikipedia = wikipedia;
        this.commons = commons;
        this.enrich = enrich;
        this.mapper = mapper;
    }

    /**
     * Returns each requested title's current revision ({@code lastrevid}), keyed by the requested
     * title. Missing and invalid titles are absent from the map.
     */
    public Map<String, Long> wikipediaRevisions(List<String> titles) {
        checkBatch(titles, REVISION_BATCH);
        QueryResult result = query(wikipedia.apiUrl(), Map.of(
                "prop", "info",
                "redirects", "1",
                "titles", String.join("|", titles)));
        Map<String, Long> revisions = new LinkedHashMap<>();
        for (String title : titles) {
            ObjectNode page = result.pageFor(title);
            if (exists(page) && page.path("lastrevid").isIntegralNumber()) {
                revisions.put(title, page.path("lastrevid").asLong());
            }
        }
        return revisions;
    }

    /**
     * Returns the plain-text intro, current revision and Wikidata item of each requested article,
     * one page per requested title that exists, in request order. TextExtracts may answer part of
     * a batch and hand back a {@code continue} token; it is followed until the batch is complete.
     */
    public List<FetchedPage> wikipediaExtracts(List<String> titles) {
        checkBatch(titles, EXTRACT_BATCH);
        QueryResult result = query(wikipedia.apiUrl(), Map.of(
                "prop", "extracts|info|pageprops",
                "exintro", "1",
                "explaintext", "1",
                "exlimit", String.valueOf(EXTRACT_BATCH),
                "ppprop", "wikibase_item",
                "redirects", "1",
                "titles", String.join("|", titles)));
        List<FetchedPage> pages = new ArrayList<>();
        for (String title : titles) {
            ObjectNode page = result.pageFor(title);
            if (exists(page)) {
                pages.add(fetched(title, page, result));
            }
        }
        return pages;
    }

    /**
     * Returns one whole article as plain text, introduction included, with its current revision and Wikidata item,
     * or empty if there is no such page. One title per request: TextExtracts gives several extracts only with
     * {@code exintro}. Tables, infoboxes and references are not in the text; section headings are, as {@code == Name ==}.
     */
    public Optional<FetchedPage> wikipediaArticle(String title) {
        QueryResult result = query(wikipedia.apiUrl(), Map.of(
                "prop", "extracts|info|pageprops",
                "explaintext", "1",
                "exlimit", "1",
                "ppprop", "wikibase_item",
                "redirects", "1",
                "titles", title));
        ObjectNode page = result.pageFor(title);
        return exists(page) ? Optional.of(fetched(title, page, result)) : Optional.empty();
    }

    /**
     * Returns the image URLs and license metadata of each requested Commons file, given by name
     * without the {@code File:} prefix. Every page the response holds for a requested name is
     * returned, in request order, including missing files, whose JSON carries {@code "missing": true}.
     * Names with no usable file in this response are also listed in {@link CommonsBatch#missing()}:
     * a missing or invalid page, a page without {@code imageinfo}, or no page at all. A name with no
     * page is reported, not thrown, so one odd file name cannot fail every run.
     */
    public CommonsBatch commonsFiles(List<String> fileNames) {
        checkBatch(fileNames, FILE_BATCH);
        QueryResult result = query(commons.apiUrl(), Map.of(
                "prop", "imageinfo|info",
                "iiprop", "url|extmetadata",
                "iiurlwidth", String.valueOf(enrich.thumbWidth()),
                "iiextmetadatafilter", METADATA_KEYS,
                "titles", fileNames.stream().map(name -> FILE_PREFIX + name).collect(Collectors.joining("|"))));
        List<FetchedPage> pages = new ArrayList<>();
        Set<String> missing = new LinkedHashSet<>();
        for (String name : fileNames) {
            ObjectNode page = result.pageFor(FILE_PREFIX + name);
            if (page == null) {
                log.warn("Commons response from {} has no page for requested file {}; treating it as missing",
                        result.uri(), name);
                missing.add(name);
                continue;
            }
            if (!exists(page) || !page.path("imageinfo").path(0).isObject()) {
                missing.add(name);
            }
            pages.add(fetched(name, page, result));
        }
        return new CommonsBatch(pages, missing);
    }

    /**
     * Sends one {@code action=query} request and follows MediaWiki continuation: every key of the
     * response's {@code continue} object is sent back with the original parameters until a
     * response has none. Pages from all responses are merged by title.
     *
     * @throws UpstreamException if a 200 response is not JSON, carries {@code error} or lacks
     *     {@code query.pages}, or if the API returns the same continuation twice; {@code warnings}
     *     are logged, not thrown
     */
    private QueryResult query(String apiUrl, Map<String, String> params) {
        Map<String, String> base = new HashMap<>(params);
        base.put("action", "query");
        base.put("format", "json");
        base.put("formatversion", "2");

        URI firstUri = null;
        Map<String, ObjectNode> pages = new LinkedHashMap<>();
        Map<String, String> normalized = new HashMap<>();
        Map<String, String> redirects = new HashMap<>();
        Map<String, String> continuation = Map.of();
        do {
            Map<String, String> request = new HashMap<>(base);
            request.putAll(continuation);
            URI uri = URI.create(apiUrl + "?" + form(request));
            if (firstUri == null) {
                firstUri = uri;
            }
            JsonNode root = readJson(uri, http.get(uri));
            // The API reports some failures as HTTP 200 with an "error" object; treating that as
            // "no pages" would let a broken batch pass as a successful run.
            if (root.has("error") || !root.path("query").path("pages").isArray()) {
                JsonNode error = root.path("error");
                throw new UpstreamException(uri, 200, "API error %s: %s".formatted(
                        error.path("code").asString("no query.pages in response"), error.path("info").asString("")), null);
            }
            // Warnings do not fail the request, but can mean the API quietly did less than asked
            // (for example a lowered exlimit).
            if (root.has("warnings")) {
                log.warn("MediaWiki warnings from {}: {}", uri, root.path("warnings"));
            }
            JsonNode query = root.path("query");
            for (JsonNode page : query.path("pages")) {
                pages.merge(page.path("title").asString(), (ObjectNode) page.deepCopy(), ObjectNode::setAll);
            }
            collectMappings(query.path("normalized"), normalized);
            collectMappings(query.path("redirects"), redirects);

            Map<String, String> next = new HashMap<>();
            root.path("continue").properties().forEach(e -> next.put(e.getKey(), e.getValue().asString()));
            if (!next.isEmpty() && next.equals(continuation)) {
                throw new UpstreamException(uri, 200, "API repeated continuation " + next, null);
            }
            continuation = next;
        } while (!continuation.isEmpty());
        return new QueryResult(firstUri, Instant.now(), pages, normalized, redirects);
    }

    /**
     * Parses a 200 body. A proxy or maintenance page can answer 200 with HTML; that is an upstream
     * failure of this request, reported like the others rather than as a bare parser exception.
     */
    private JsonNode readJson(URI uri, String body) {
        try {
            return mapper.readTree(body);
        } catch (JacksonException e) {
            throw new UpstreamException(uri, 200, "response is not valid JSON: " + e.getOriginalMessage(), e);
        }
    }

    private static void collectMappings(JsonNode list, Map<String, String> into) {
        for (JsonNode mapping : list) {
            into.put(mapping.path("from").asString(), mapping.path("to").asString());
        }
    }

    private FetchedPage fetched(String requestedTitle, ObjectNode page, QueryResult result) {
        return new FetchedPage(requestedTitle, result.sourceUrl(), mapper.writeValueAsString(page), result.fetchedAt());
    }

    /** A page that is present: neither {@code missing} nor {@code invalid}. */
    private static boolean exists(ObjectNode page) {
        return page != null && !page.has("missing") && !page.has("invalid");
    }

    private static void checkBatch(List<String> titles, int limit) {
        if (titles.isEmpty() || titles.size() > limit) {
            throw new IllegalArgumentException("Batch must hold 1-%d titles, got %d".formatted(limit, titles.size()));
        }
    }

    private static String form(Map<String, String> params) {
        return params.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    /** The merged pages of one batch, plus the title mappings needed to find them. */
    private record QueryResult(URI uri, Instant fetchedAt, Map<String, ObjectNode> pagesByTitle,
            Map<String, String> normalized, Map<String, String> redirects) {

        String sourceUrl() {
            return uri.toString();
        }

        /**
         * The page for a title as we requested it: normalized first, then redirected, as the API
         * resolves it. Null if the response has no such page.
         */
        ObjectNode pageFor(String requestedTitle) {
            String title = normalized.getOrDefault(requestedTitle, requestedTitle);
            title = redirects.getOrDefault(title, title);
            return pagesByTitle.get(title);
        }
    }
}
