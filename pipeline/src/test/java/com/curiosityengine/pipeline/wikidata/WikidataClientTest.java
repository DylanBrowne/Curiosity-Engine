package com.curiosityengine.pipeline.wikidata;

import static com.curiosityengine.pipeline.wikidata.FakeWikidataServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.curiosityengine.pipeline.region.BoundingBox;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class WikidataClientTest {

    private final FakeWikidataServer server = new FakeWikidataServer();
    private final WikidataClient client = new WikidataClient(
            new HttpFetcher(new HttpProperties("TestAgent/1.0 (test)", 0, 3)),
            new WikidataProperties(server.uri("/sparql").toString(), server.uri("/w/api.php").toString()),
            JsonMapper.builder().build());

    private static final BoundingBox TILE_A = new BoundingBox(47.0, -123.0, 47.25, -122.75);
    private static final BoundingBox TILE_B = new BoundingBox(47.0, -122.75, 47.25, -122.5);

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void discoverDeduplicatesAcrossTiles() {
        server.on("/sparql", r -> r.query().get("query").contains("Point(-123.0 47.0)")
                ? Response.ok(fixture("sparql-tile-a.json"))
                : Response.ok(fixture("sparql-tile-b.json")));

        assertThat(client.discover(List.of(TILE_A, TILE_B)).keySet()).containsExactly("Q1", "Q2");
        assertThat(server.requestsTo("/sparql")).hasSize(2);
    }

    @Test
    void discoverReturnsRevisions() {
        server.on("/sparql", r -> r.query().get("query").contains("Point(-123.0 47.0)")
                ? Response.ok(fixture("sparql-tile-a.json"))
                : Response.ok(fixture("sparql-tile-b.json")));

        assertThat(client.discover(List.of(TILE_A, TILE_B))).containsExactly(entry("Q1", 100L), entry("Q2", 200L));
    }

    @Test
    void discoverKeepsMaxRevisionForRepeatedItem() {
        server.on("/sparql", r -> Response.ok(sparqlRows(row("Q1", "5"), row("Q1", "9"), row("Q1", "7"))));

        assertThat(client.discover(List.of(TILE_A))).containsExactly(entry("Q1", 9L));
    }

    @Test
    void discoverTreatsMissingRevisionAsNull() {
        server.on("/sparql", r -> Response.ok(sparqlRows(row("Q1", null), row("Q2", "not-a-number"))));

        Map<String, Long> found = client.discover(List.of(TILE_A));

        assertThat(found).containsOnlyKeys("Q1", "Q2");
        assertThat(found.get("Q1")).isNull();
        assertThat(found.get("Q2")).isNull();
    }

    @Test
    void discoverQueryAsksForTheRevision() {
        server.on("/sparql", r -> Response.ok(fixture("sparql-tile-b.json")));

        client.discover(List.of(TILE_A));

        assertThat(server.requestsTo("/sparql").getFirst().query().get("query"))
                .contains("OPTIONAL { ?item schema:version ?rev }");
    }

    private static String row(String qid, String rev) {
        String revBinding = rev == null ? "" : ",\"rev\":{\"type\":\"literal\",\"value\":\"" + rev + "\"}";
        return "{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/" + qid + "\"}" + revBinding + "}";
    }

    private static String sparqlRows(String... rows) {
        return "{\"head\":{\"vars\":[\"item\",\"rev\"]},\"results\":{\"bindings\":[" + String.join(",", rows) + "]}}";
    }

    @Test
    void fetchRevisionsParsesVersions() {
        server.on("/sparql", r -> Response.ok(sparqlRows(row("Q1", "5"), row("Q2", "9"), row("Q3", "x"))));

        Map<String, Long> revisions = client.fetchRevisions(List.of("Q1", "Q2", "Q3", "Q4"));

        // Q3 has a non-numeric revision and Q4 was not returned: both are absent, i.e. unknown.
        assertThat(revisions).containsOnly(entry("Q1", 5L), entry("Q2", 9L));
        String query = server.requestsTo("/sparql").getFirst().query().get("query");
        assertThat(query).contains("VALUES ?item { wd:Q1 wd:Q2 wd:Q3 wd:Q4 }").contains("?item schema:version ?rev");
    }

    @Test
    void fetchRevisionsBatchesBy200() {
        server.on("/sparql", r -> Response.ok(sparqlRows()));
        List<String> qids = IntStream.rangeClosed(1, 450).mapToObj(i -> "Q" + i).toList();

        client.fetchRevisions(qids);

        assertThat(server.requestsTo("/sparql")).hasSize(3);
    }

    @Test
    void fetchRevisionsWithNoQidsMakesNoRequest() {
        assertThat(client.fetchRevisions(List.of())).isEmpty();
        assertThat(server.requestsTo("/sparql")).isEmpty();
    }

    @Test
    void artistItemsByMusicBrainzId() {
        server.on("/sparql", r -> Response.ok(artistRows(
                artistRow("Q7346", mbid(1), "250", "1967-07-17T00:00:00Z"),
                artistRow("Q310172", mbid(2), "40", null))));

        Map<String, ArtistItem> artists = client.artistItems(List.of(mbid(1), mbid(2), mbid(3)));

        // The third ID has no item, so it is absent.
        assertThat(artists).containsOnly(
                entry(mbid(1), new ArtistItem("Q7346", 250, 1967)),
                entry(mbid(2), new ArtistItem("Q310172", 40, null)));
        assertThat(server.requestsTo("/sparql").getFirst().query().get("query"))
                .contains("VALUES ?mbid { \"%s\" \"%s\" \"%s\" }".formatted(mbid(1), mbid(2), mbid(3)))
                .contains("?item wdt:P434 ?mbid")
                .contains("?item wikibase:sitelinks ?sitelinks")
                .contains("?item wdt:P570 ?died");
    }

    @Test
    void sharedMusicBrainzIdIsLeftOut() {
        server.on("/sparql", r -> Response.ok(artistRows(
                artistRow("Q1", mbid(1), "10", null),
                artistRow("Q2", mbid(1), "90", null),
                artistRow("Q3", mbid(2), "5", null))));

        assertThat(client.artistItems(List.of(mbid(1), mbid(2)))).containsOnlyKeys(mbid(2));
    }

    @Test
    void latestDeathYearWins() {
        // One item in two rows is still one item, not a shared ID.
        server.on("/sparql", r -> Response.ok(artistRows(
                artistRow("Q1", mbid(1), "10", "1959-01-01T00:00:00Z"),
                artistRow("Q1", mbid(1), "10", "1961-03-02T00:00:00Z"),
                artistRow("Q1", mbid(1), "10", "1960-01-01T00:00:00Z"))));

        assertThat(client.artistItems(List.of(mbid(1))))
                .containsOnly(entry(mbid(1), new ArtistItem("Q1", 10, 1961)));
    }

    @Test
    void unreadableDeathDateIsUnknown() {
        // Wikidata's "unknown value" comes back as a made-up node, not a date.
        server.on("/sparql", r -> Response.ok(artistRows(
                artistRow("Q1", mbid(1), "10", "http://www.wikidata.org/.well-known/genid/abc"))));

        assertThat(client.artistItems(List.of(mbid(1))))
                .containsOnly(entry(mbid(1), new ArtistItem("Q1", 10, null)));
    }

    @Test
    void artistLookupIsBatched() {
        server.on("/sparql", r -> Response.ok(artistRows()));

        client.artistItems(IntStream.rangeClosed(1, 51).mapToObj(WikidataClientTest::mbid).toList());

        assertThat(server.requestsTo("/sparql")).hasSize(2);
        assertThat(server.requestsTo("/sparql").getLast().query().get("query"))
                .contains("VALUES ?mbid { \"" + mbid(51) + "\" }");
    }

    @Test
    void noIdsMakesNoRequest() {
        assertThat(client.artistItems(List.of())).isEmpty();
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void malformedArtistIdIsNotQueried() {
        server.on("/sparql", r -> Response.ok(artistRows()));
        String injection = "x\" } ?item ?p ?o . VALUES ?y { \"";

        client.artistItems(List.of(injection, mbid(1), "ABCDEF00-0000-0000-0000-000000000000"));

        assertThat(server.requestsTo("/sparql").getFirst().query().get("query"))
                .contains("VALUES ?mbid { \"" + mbid(1) + "\" }");
        assertThat(client.artistItems(List.of(injection))).isEmpty();
        assertThat(server.requestsTo("/sparql")).hasSize(1);
    }

    private static String mbid(int number) {
        return "00000000-0000-0000-0000-%012d".formatted(number);
    }

    private static String artistRow(String qid, String mbid, String sitelinks, String died) {
        String diedBinding = died == null ? "" : ",\"died\":{\"type\":\"literal\",\"value\":\"" + died + "\"}";
        return "{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/" + qid + "\"},"
                + "\"mbid\":{\"type\":\"literal\",\"value\":\"" + mbid + "\"},"
                + "\"sitelinks\":{\"type\":\"literal\",\"value\":\"" + sitelinks + "\"}" + diedBinding + "}";
    }

    private static String artistRows(String... rows) {
        return "{\"head\":{\"vars\":[\"item\",\"mbid\",\"sitelinks\",\"died\"]},\"results\":{\"bindings\":["
                + String.join(",", rows) + "]}}";
    }

    @Test
    void discoverQueryUsesTileCornersAndAsksForJson() {
        server.on("/sparql", r -> Response.ok(fixture("sparql-tile-b.json")));

        client.discover(List.of(TILE_A));

        var request = server.requestsTo("/sparql").getFirst();
        assertThat(request.query().get("format")).isEqualTo("json");
        assertThat(request.query().get("query"))
                .contains("wikibase:box")
                .contains("\"Point(-123.0 47.0)\"")
                .contains("\"Point(-122.75 47.25)\"");
    }

    @Test
    void fetchSkipsMissingEntities() {
        server.on("/w/api.php", r -> Response.ok(fixture("wbgetentities-missing-and-redirect.json")));

        FetchResult result = client.fetchBatch(List.of("Q1", "Q999", "Q5"));

        assertThat(result.entities()).extracting(FetchedEntity::qid).containsExactly("Q1");
        assertThat(result.skippedQids()).containsExactlyInAnyOrder("Q999", "Q5");
        FetchedEntity q1 = result.entities().getFirst();
        assertThat(q1.json()).contains("\"id\":\"Q1\"").doesNotContain("Q999");
        assertThat(q1.sourceUrl()).contains("wbgetentities").contains("Q1");
        assertThat(q1.fetchedAt()).isNotNull();
    }

    @Test
    void fetchFailsOnApiErrorBody() {
        server.on("/w/api.php", r -> Response.ok(
                "{\"error\":{\"code\":\"internal_api_error\",\"info\":\"Database query error\"}}"));

        assertThatThrownBy(() -> client.fetchBatch(List.of("Q1")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("internal_api_error");
    }

    @Test
    void fetchSkipsQidsAbsentFromResponse() {
        server.on("/w/api.php", r -> Response.ok("{\"entities\":{},\"success\":1}"));

        FetchResult result = client.fetchBatch(List.of("Q7"));

        assertThat(result.entities()).isEmpty();
        assertThat(result.skippedQids()).containsExactly("Q7");
    }

    @Test
    void fetchBatchRejectsOver50() {
        List<String> qids = IntStream.rangeClosed(1, 51).mapToObj(i -> "Q" + i).toList();

        assertThatThrownBy(() -> client.fetchBatch(qids)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchBatch(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void fetchRequestsAllQidsInOneCall() {
        server.on("/w/api.php", r -> Response.ok("{\"entities\":{},\"success\":1}"));

        client.fetchBatch(List.of("Q1", "Q2", "Q3"));

        var request = server.requestsTo("/w/api.php").getFirst();
        assertThat(request.query()).containsEntry("action", "wbgetentities").containsEntry("ids", "Q1|Q2|Q3");
    }

    @Test
    void fetchAsksForRevisionInfo() {
        // "info" adds lastrevid/modified to each payload, so a revert (a new revision with old
        // content) still hashes differently and gets its own raw row.
        server.on("/w/api.php", r -> Response.ok("{\"entities\":{},\"success\":1}"));

        client.fetchBatch(List.of("Q1"));

        assertThat(server.requestsTo("/w/api.php").getFirst().query().get("props").split("\\|")).contains("info");
    }
}
