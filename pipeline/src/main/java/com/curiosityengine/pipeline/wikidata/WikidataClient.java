package com.curiosityengine.pipeline.wikidata;

import com.curiosityengine.pipeline.region.BoundingBox;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads from Wikidata in these steps:
 *
 * <ol>
 *   <li><b>Discover</b>: one SPARQL query per tile returns the IDs (QIDs) of items with coordinates
 *       (P625) inside it, with each item's current revision. Tiling keeps each query well under the
 *       Query Service's ~60 s limit.
 *   <li><b>Fetch</b>: {@code wbgetentities} returns full entity JSON for up to {@value #MAX_BATCH}
 *       IDs per call. The entity API is cheaper and more complete than asking SPARQL for every field.
 *   <li><b>Revisions</b>: for items already known by QID (link targets), a {@code VALUES} query
 *       returns just their current revisions, so unchanged ones need no entity call.
 *   <li><b>Artists</b>: music artists are known by their MusicBrainz ID, so a {@code VALUES} query
 *       on P434 finds their items.
 * </ol>
 */
@Component
public class WikidataClient {

    /** Wikidata's per-request limit for {@code wbgetentities} for normal (non-bot) clients. */
    public static final int MAX_BATCH = 50;

    /** How many QIDs one revision query carries; keeps the GET URL well under typical length limits. */
    public static final int MAX_REVISION_BATCH = 200;

    /** How many MusicBrainz IDs one artist query carries; at 36 characters each they are long. */
    private static final int MAX_ARTIST_BATCH = 50;

    private static final String ENTITY_URI_PREFIX = "http://www.wikidata.org/entity/";
    private static final String TILE_QUERY = """
            SELECT DISTINCT ?item ?rev WHERE {
              SERVICE wikibase:box {
                ?item wdt:P625 ?coord .
                bd:serviceParam wikibase:cornerSouthWest "Point(%s %s)"^^geo:wktLiteral .
                bd:serviceParam wikibase:cornerNorthEast "Point(%s %s)"^^geo:wktLiteral .
              }
              OPTIONAL { ?item schema:version ?rev }
            }""";

    private static final String REVISION_QUERY = """
            SELECT ?item ?rev WHERE {
              VALUES ?item { %s }
              ?item schema:version ?rev
            }""";

    private static final String ARTIST_QUERY = """
            SELECT ?item ?mbid ?sitelinks ?died WHERE {
              VALUES ?mbid { %s }
              ?item wdt:P434 ?mbid .
              OPTIONAL { ?item wikibase:sitelinks ?sitelinks }
              OPTIONAL { ?item wdt:P570 ?died }
            }""";

    /** A MusicBrainz ID. Strangers edit the data these come from, and they go into a query. */
    private static final Pattern MBID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");

    /** The year of a date such as "1893-11-06T00:00:00Z", or "-0399-01-01T00:00:00Z" before year 0. */
    private static final Pattern DATE_YEAR = Pattern.compile("(-?[0-9]{4,9})-[0-9]{2}-[0-9]{2}T.*");

    private final HttpFetcher http;
    private final WikidataProperties properties;
    private final ObjectMapper mapper;

    public WikidataClient(HttpFetcher http, WikidataProperties properties, ObjectMapper mapper) {
        this.http = http;
        this.properties = properties;
        this.mapper = mapper;
    }

    /**
     * Returns every item with coordinates in the tiles, mapped to its current revision, in numeric
     * QID order. An item that appears more than once (in several tiles, or with several revision
     * rows) keeps its highest revision. The revision is null when the Query Service gave none or
     * gave something that is not a number; callers treat that as "unknown, fetch it".
     *
     * @throws UpstreamException if any tile fails, so a partial answer is never returned
     */
    public SortedMap<String, Long> discover(List<BoundingBox> tiles) {
        SortedMap<String, Long> items = new TreeMap<>(WikidataClient::compareQids);
        for (BoundingBox tile : tiles) {
            String query = TILE_QUERY.formatted(
                    plain(tile.west()), plain(tile.south()), plain(tile.east()), plain(tile.north()));
            URI uri = URI.create(properties.sparqlUrl() + "?" + form(Map.of("format", "json", "query", query)));
            JsonNode bindings = mapper.readTree(http.get(uri, "application/sparql-results+json"))
                    .path("results").path("bindings");
            for (JsonNode binding : bindings) {
                String value = binding.path("item").path("value").asString();
                if (value.startsWith(ENTITY_URI_PREFIX)) {
                    // Not Map.merge: it rejects null values, and null ("unknown") is a valid revision here.
                    String qid = value.substring(ENTITY_URI_PREFIX.length());
                    items.put(qid, maxRevision(items.get(qid), revision(binding)));
                }
            }
        }
        return items;
    }

    /**
     * Returns the current revision of each given item, {@value #MAX_REVISION_BATCH} QIDs per request.
     * An item the Query Service does not return, or returns with a non-numeric revision, is absent
     * from the map; callers treat that as "unknown, fetch it".
     *
     * @throws UpstreamException if any request fails, so a partial answer is never returned
     */
    public Map<String, Long> fetchRevisions(Collection<String> qids) {
        Map<String, Long> revisions = new HashMap<>();
        List<String> all = List.copyOf(qids);
        for (int from = 0; from < all.size(); from += MAX_REVISION_BATCH) {
            List<String> batch = all.subList(from, Math.min(from + MAX_REVISION_BATCH, all.size()));
            String values = batch.stream().map(q -> "wd:" + q).collect(Collectors.joining(" "));
            URI uri = URI.create(properties.sparqlUrl() + "?"
                    + form(Map.of("format", "json", "query", REVISION_QUERY.formatted(values))));
            JsonNode bindings = mapper.readTree(http.get(uri, "application/sparql-results+json"))
                    .path("results").path("bindings");
            for (JsonNode binding : bindings) {
                String value = binding.path("item").path("value").asString();
                Long revision = revision(binding);
                if (value.startsWith(ENTITY_URI_PREFIX) && revision != null) {
                    revisions.merge(value.substring(ENTITY_URI_PREFIX.length()), revision, Math::max);
                }
            }
        }
        return revisions;
    }

    /**
     * Returns the item of each music artist, {@value #MAX_ARTIST_BATCH} MusicBrainz IDs per request. An ID
     * is absent from the map if no item has it, or if several do, since there is no telling which is the
     * artist. Text that is not a MusicBrainz ID is not asked about.
     *
     * @throws UpstreamException if any request fails, so a partial answer is never returned
     */
    public Map<String, ArtistItem> artistItems(Collection<String> artistMbids) {
        List<String> all = artistMbids.stream().filter(id -> MBID.matcher(id).matches()).distinct().toList();
        // Per MusicBrainz ID, its items by QID: an item with two death dates comes back as two rows.
        Map<String, Map<String, ArtistItem>> found = new HashMap<>();
        for (int from = 0; from < all.size(); from += MAX_ARTIST_BATCH) {
            List<String> batch = all.subList(from, Math.min(from + MAX_ARTIST_BATCH, all.size()));
            String values = batch.stream().map(id -> "\"" + id + "\"").collect(Collectors.joining(" "));
            URI uri = URI.create(properties.sparqlUrl() + "?"
                    + form(Map.of("format", "json", "query", ARTIST_QUERY.formatted(values))));
            JsonNode bindings = mapper.readTree(http.get(uri, "application/sparql-results+json"))
                    .path("results").path("bindings");
            for (JsonNode binding : bindings) {
                String value = binding.path("item").path("value").asString();
                if (value.startsWith(ENTITY_URI_PREFIX)) {
                    String qid = value.substring(ENTITY_URI_PREFIX.length());
                    ArtistItem row = new ArtistItem(qid,
                            binding.path("sitelinks").path("value").asInt(0), diedYear(binding));
                    found.computeIfAbsent(binding.path("mbid").path("value").asString(), unused -> new HashMap<>())
                            .merge(qid, row, WikidataClient::withLaterDeath);
                }
            }
        }
        return found.entrySet().stream()
                .filter(entry -> entry.getValue().size() == 1)
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().values().iterator().next()));
    }

    /** The year the binding's artist died, or null if absent or not a date. */
    private static Integer diedYear(JsonNode binding) {
        Matcher date = DATE_YEAR.matcher(binding.path("died").path("value").asString(""));
        return date.matches() ? Integer.valueOf(date.group(1)) : null;
    }

    /** Of two rows for one item, the one with the later death, so that a doubtful date rules out the least. */
    private static ArtistItem withLaterDeath(ArtistItem a, ArtistItem b) {
        if (a.diedYear() == null) {
            return b;
        }
        return b.diedYear() == null || a.diedYear() >= b.diedYear() ? a : b;
    }

    /** The binding's revision, or null if absent or not a number. */
    private static Long revision(JsonNode binding) {
        try {
            return Long.valueOf(binding.path("rev").path("value").asString(""));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long maxRevision(Long a, Long b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : Long.valueOf(Math.max(a, b));
    }

    /**
     * Fetches full entity JSON for 1 to {@value #MAX_BATCH} QIDs in a single request. Deleted,
     * redirected, and absent QIDs are reported in {@link FetchResult#skippedQids()}.
     */
    public FetchResult fetchBatch(List<String> qids) {
        if (qids.isEmpty() || qids.size() > MAX_BATCH) {
            throw new IllegalArgumentException("Batch must hold 1-%d QIDs, got %d".formatted(MAX_BATCH, qids.size()));
        }
        String ids = String.join("|", qids);
        URI uri = URI.create(properties.apiUrl() + "?" + form(Map.of(
                "action", "wbgetentities",
                "format", "json",
                "ids", ids,
                "props", "info|labels|descriptions|claims|sitelinks")));
        JsonNode root = mapper.readTree(http.get(uri));
        // The API reports some failures as HTTP 200 with an "error" object. Treating that as
        // "every QID skipped" would let a broken batch pass as a successful run.
        if (root.has("error") || !root.path("entities").isObject()) {
            JsonNode error = root.path("error");
            throw new UpstreamException(uri, 200, "API error %s: %s".formatted(
                    error.path("code").asString("no entities in response"), error.path("info").asString("")), null);
        }
        JsonNode entities = root.path("entities");
        Instant fetchedAt = Instant.now();

        List<FetchedEntity> found = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (String qid : qids) {
            JsonNode entity = entities.path(qid);
            boolean usable = entity.isObject()
                    && !entity.has("missing")
                    && qid.equals(entity.path("id").asString());
            if (usable) {
                found.add(new FetchedEntity(qid, uri.toString(), mapper.writeValueAsString(entity), fetchedAt));
            } else {
                skipped.add(qid);
            }
        }
        return new FetchResult(found, skipped);
    }

    /** Orders Q2 before Q10 (numeric), so batches and logs are stable and readable. */
    private static int compareQids(String a, String b) {
        int byLength = Integer.compare(a.length(), b.length());
        return byLength != 0 ? byLength : a.compareTo(b);
    }

    /** Plain decimal notation: Double.toString would give "1.0E-4", which is invalid WKT. */
    private static String plain(double degrees) {
        return BigDecimal.valueOf(degrees).toPlainString();
    }

    private static String form(Map<String, String> params) {
        return params.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }
}
