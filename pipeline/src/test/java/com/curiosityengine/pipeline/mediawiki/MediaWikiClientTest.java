package com.curiosityengine.pipeline.mediawiki;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.curiosityengine.pipeline.enrich.EnrichProperties;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.HttpFetcher;
import com.curiosityengine.pipeline.wikidata.HttpProperties;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class MediaWikiClientTest {

    private static final String WIKIPEDIA = "/wikipedia/api.php";
    private static final String COMMONS = "/commons/api.php";
    private static final String METADATA_KEYS =
            "License|LicenseShortName|LicenseUrl|Artist|Credit|AttributionRequired|UsageTerms";

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final FakeWikidataServer server = new FakeWikidataServer();
    private final MediaWikiClient client = new MediaWikiClient(
            new HttpFetcher(new HttpProperties("TestAgent/1.0 (test)", 0, 3)),
            new WikipediaProperties(server.uri(WIKIPEDIA).toString()),
            new CommonsProperties(server.uri(COMMONS).toString()),
            new EnrichProperties(640, List.of("^pd$"), List.of()),
            mapper);

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void revisionsMapByRequestedTitle() {
        server.on(WIKIPEDIA, r -> Response.ok(fixture("wikipedia-info.json")));

        assertThat(client.wikipediaRevisions(List.of("Space Needle")))
                .containsExactly(entry("Space Needle", 1391502860L));

        Map<String, String> query = server.requestsTo(WIKIPEDIA).getFirst().query();
        assertThat(query).containsEntry("action", "query")
                .containsEntry("prop", "info")
                .containsEntry("redirects", "1")
                .containsEntry("format", "json")
                .containsEntry("formatversion", "2")
                .containsEntry("titles", "Space Needle");
    }

    @Test
    void missingTitleAbsentFromRevisions() {
        server.on(WIKIPEDIA, r -> Response.ok(fixture("wikipedia-info.json")));

        Map<String, Long> revisions =
                client.wikipediaRevisions(List.of("Space Needle", "Nonexistent Page Xyzzy 12345"));

        assertThat(revisions).containsOnlyKeys("Space Needle");
    }

    @Test
    void redirectedTitleMapsBackToRequestedTitle() {
        // Recorded: "Seattle Space Needle" redirects to "Space Needle".
        server.on(WIKIPEDIA, r -> Response.ok(fixture("wikipedia-info.json")));

        Map<String, Long> revisions = client.wikipediaRevisions(
                List.of("Space Needle", "Seattle Space Needle", "Nonexistent Page Xyzzy 12345"));

        assertThat(revisions).containsOnly(
                entry("Space Needle", 1391502860L), entry("Seattle Space Needle", 1391502860L));
    }

    @Test
    void normalizedFileTitleMapsBack() {
        // Recorded: Commons normalizes "File:Space_Needle_2011-07-04.jpg" to spaces.
        server.on(COMMONS, r -> Response.ok(fixture("commons-files.json")));

        List<FetchedPage> pages = client.commonsFiles(List.of("Space_Needle_2011-07-04.jpg")).pages();

        assertThat(pages).singleElement().satisfies(page -> {
            assertThat(page.requestedTitle()).isEqualTo("Space_Needle_2011-07-04.jpg");
            JsonNode json = mapper.readTree(page.json());
            assertThat(json.path("title").asString()).isEqualTo("File:Space Needle 2011-07-04.jpg");
            assertThat(json.path("imageinfo").path(0).path("extmetadata").has("License")).isTrue();
        });
    }

    @Test
    void nonAsciiTitleIsUtf8Encoded() {
        server.on(COMMONS, r -> Response.ok(fixture("commons-files.json")));

        List<FetchedPage> pages = client.commonsFiles(List.of("Children’s Museum (2891578446).jpg")).pages();

        assertThat(server.requestsTo(COMMONS).getFirst().rawQuery()).contains("Children%E2%80%99s");
        assertThat(pages).extracting(FetchedPage::requestedTitle)
                .containsExactly("Children’s Museum (2891578446).jpg");
        assertThat(mapper.readTree(pages.getFirst().json()).path("title").asString())
                .isEqualTo("File:Children’s Museum (2891578446).jpg");
    }

    @Test
    void extractsReturnPageWithExtractAndSitelink() {
        server.on(WIKIPEDIA, r -> Response.ok(fixture("wikipedia-extracts.json")));

        List<FetchedPage> pages = client.wikipediaExtracts(List.of("Space Needle"));

        assertThat(pages).singleElement().satisfies(page -> {
            assertThat(page.requestedTitle()).isEqualTo("Space Needle");
            assertThat(page.sourceUrl()).startsWith(server.uri(WIKIPEDIA).toString());
            assertThat(page.fetchedAt()).isNotNull();
            JsonNode json = mapper.readTree(page.json());
            assertThat(json.path("extract").asString()).startsWith("The Space Needle is an observation tower");
            assertThat(json.path("pageprops").path("wikibase_item").asString()).isEqualTo("Q5317");
        });
        Map<String, String> query = server.requestsTo(WIKIPEDIA).getFirst().query();
        assertThat(query).containsEntry("prop", "extracts|info|pageprops")
                .containsEntry("exintro", "1")
                .containsEntry("explaintext", "1")
                .containsEntry("exlimit", "20")
                .containsEntry("ppprop", "wikibase_item")
                .containsEntry("redirects", "1");
    }

    @Test
    void followsExtractsContinuation() {
        server.on(WIKIPEDIA, r -> r.query().containsKey("excontinue")
                ? Response.ok(fixture("wikipedia-extracts-continue-2.json"))
                : Response.ok(fixture("wikipedia-extracts-continue-1.json")));

        List<FetchedPage> pages = client.wikipediaExtracts(List.of("Space Needle"));

        assertThat(server.requestsTo(WIKIPEDIA)).hasSize(2);
        Map<String, String> second = server.requestsTo(WIKIPEDIA).get(1).query();
        assertThat(second).containsEntry("excontinue", "1")
                .containsEntry("continue", "||info|pageprops")
                .containsEntry("titles", "Space Needle");
        assertThat(pages).singleElement().satisfies(page -> {
            JsonNode json = mapper.readTree(page.json());
            // Fields from both responses are merged into one page.
            assertThat(json.path("extract").asString()).startsWith("The Space Needle");
            assertThat(json.path("lastrevid").asLong()).isEqualTo(1391502860L);
            assertThat(json.path("pageprops").path("wikibase_item").asString()).isEqualTo("Q5317");
        });
    }

    /** With {@code exintro} the answer would be the introduction again. */
    @Test
    void articleIsAskedForWithoutExintro() {
        server.on(WIKIPEDIA, r -> Response.ok(fixture("wikipedia-extracts.json")));

        assertThat(client.wikipediaArticle("Space Needle")).hasValueSatisfying(page -> {
            assertThat(page.requestedTitle()).isEqualTo("Space Needle");
            assertThat(page.sourceUrl()).startsWith(server.uri(WIKIPEDIA).toString());
            JsonNode json = mapper.readTree(page.json());
            assertThat(json.path("extract").asString()).startsWith("The Space Needle is an observation tower");
            assertThat(json.path("lastrevid").asLong()).isEqualTo(1391502860L);
        });
        assertThat(server.requestsTo(WIKIPEDIA)).singleElement().satisfies(request -> assertThat(request.query())
                .doesNotContainKey("exintro")
                .containsEntry("prop", "extracts|info|pageprops")
                .containsEntry("explaintext", "1")
                .containsEntry("exlimit", "1")
                .containsEntry("ppprop", "wikibase_item")
                .containsEntry("redirects", "1")
                .containsEntry("titles", "Space Needle"));
    }

    @Test
    void articleOfARedirectIsFound() {
        server.on(WIKIPEDIA, r -> Response.ok("""
                {"batchcomplete": true, "query": {
                  "redirects": [{"from": "The Needle", "to": "Space Needle"}],
                  "pages": [{"pageid": 1, "ns": 0, "title": "Space Needle", "extract": "A tower."}]}}"""));

        assertThat(client.wikipediaArticle("The Needle")).hasValueSatisfying(page -> {
            assertThat(page.requestedTitle()).isEqualTo("The Needle");
            assertThat(page.json()).contains("A tower.");
        });
    }

    @Test
    void missingArticleIsEmpty() {
        server.on(WIKIPEDIA, r -> Response.ok("""
                {"batchcomplete": true, "query": {"pages": [{"ns": 0, "title": "Gone", "missing": true}]}}"""));

        assertThat(client.wikipediaArticle("Gone")).isEmpty();
    }

    @Test
    void missingFileReturnedWithMissingFlag() {
        server.on(COMMONS, r -> Response.ok(fixture("commons-files.json")));

        CommonsBatch batch = client.commonsFiles(
                List.of("Space_Needle_2011-07-04.jpg", "Nonexistent Xyzzy 12345.jpg"));

        // The missing page is still returned as received, so raw can store it.
        assertThat(batch.pages()).extracting(FetchedPage::requestedTitle)
                .containsExactly("Space_Needle_2011-07-04.jpg", "Nonexistent Xyzzy 12345.jpg");
        assertThat(mapper.readTree(batch.pages().get(1).json()).path("missing").asBoolean()).isTrue();
        assertThat(batch.missing()).containsExactly("Nonexistent Xyzzy 12345.jpg");
    }

    @Test
    void requestedFileAbsentFromResponseIsMissingNotThrown() {
        server.on(COMMONS, r -> Response.ok(fixture("commons-files.json")));

        CommonsBatch batch = client.commonsFiles(List.of("Space_Needle_2011-07-04.jpg", "Not In Response.jpg"));

        // Nothing was received for the absent name, so there is no page to store for it.
        assertThat(batch.pages()).extracting(FetchedPage::requestedTitle)
                .containsExactly("Space_Needle_2011-07-04.jpg");
        assertThat(batch.missing()).containsExactly("Not In Response.jpg");
    }

    @Test
    void fileWithoutImageinfoIsMissing() {
        server.on(COMMONS, r -> Response.ok("""
                {"batchcomplete":true,"query":{"pages":[
                  {"pageid":1,"ns":6,"title":"File:Renamed.jpg","lastrevid":5}]}}"""));

        CommonsBatch batch = client.commonsFiles(List.of("Renamed.jpg"));

        assertThat(batch.pages()).extracting(FetchedPage::requestedTitle).containsExactly("Renamed.jpg");
        assertThat(batch.missing()).containsExactly("Renamed.jpg");
    }

    @Test
    void warningsIn200AreLoggedNotThrown(CapturedOutput output) {
        server.on(WIKIPEDIA, r -> Response.ok("""
                {"batchcomplete":true,
                 "warnings":{"extracts":{"warnings":"exlimit was too large, a maximum of 20 is allowed"}},
                 "query":{"pages":[{"pageid":7,"ns":0,"title":"Space Needle","lastrevid":12}]}}"""));

        assertThat(client.wikipediaRevisions(List.of("Space Needle"))).containsExactly(entry("Space Needle", 12L));
        assertThat(output).containsOnlyOnce("exlimit was too large");
        assertThat(output).contains("WARN");
    }

    @Test
    void errorIn200IsUpstreamException() {
        server.on(WIKIPEDIA, r -> Response.ok(fixture("error-in-200.json")));
        server.on(COMMONS, r -> Response.ok("{\"batchcomplete\":true}"));

        assertThatThrownBy(() -> client.wikipediaRevisions(List.of("Space Needle")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("toomanyvalues");
        assertThatThrownBy(() -> client.wikipediaExtracts(List.of("Space Needle")))
                .isInstanceOf(UpstreamException.class);
        assertThatThrownBy(() -> client.commonsFiles(List.of("Space_Needle_2011-07-04.jpg")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("no query.pages");
    }

    @Test
    void nonJson200IsUpstreamException() {
        // A proxy or maintenance page can answer 200 with HTML.
        server.on(WIKIPEDIA, r -> Response.ok("<html><body>Wikimedia maintenance</body></html>"));

        assertThatThrownBy(() -> client.wikipediaRevisions(List.of("Space Needle")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("HTTP 200")
                .hasMessageContaining("not valid JSON")
                .hasCauseInstanceOf(tools.jackson.core.JacksonException.class);
    }

    @Test
    void normalizedThenRedirectedTitleMapsBack() {
        // The API applies both steps in order: underscores normalized, then the redirect followed.
        server.on(WIKIPEDIA, r -> Response.ok("""
                {"batchcomplete":true,"query":{
                 "normalized":[{"fromencoded":false,"from":"Seattle_Space_Needle","to":"Seattle Space Needle"}],
                 "redirects":[{"from":"Seattle Space Needle","to":"Space Needle"}],
                 "pages":[{"pageid":7,"ns":0,"title":"Space Needle","lastrevid":42}]}}"""));

        assertThat(client.wikipediaRevisions(List.of("Seattle_Space_Needle")))
                .containsExactly(entry("Seattle_Space_Needle", 42L));
    }

    @Test
    void batchSizeIsEnforced() {
        assertThatThrownBy(() -> client.wikipediaExtracts(titles(MediaWikiClient.EXTRACT_BATCH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.wikipediaRevisions(titles(MediaWikiClient.REVISION_BATCH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.commonsFiles(titles(MediaWikiClient.FILE_BATCH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.wikipediaExtracts(List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void sendsConfiguredThumbWidthAndMetadataFilter() {
        server.on(COMMONS, r -> Response.ok(fixture("commons-files.json")));

        client.commonsFiles(List.of("Space_Needle_2011-07-04.jpg"));

        Map<String, String> query = server.requestsTo(COMMONS).getFirst().query();
        assertThat(query).containsEntry("iiurlwidth", "640")
                .containsEntry("iiextmetadatafilter", METADATA_KEYS)
                .containsEntry("prop", "imageinfo|info")
                .containsEntry("iiprop", "url|extmetadata")
                .containsEntry("titles", "File:Space_Needle_2011-07-04.jpg")
                .containsEntry("formatversion", "2");
    }

    private static List<String> titles(int count) {
        return IntStream.rangeClosed(1, count).mapToObj(i -> "Title " + i).toList();
    }

    private static String fixture(String name) {
        try (InputStream in = MediaWikiClientTest.class.getResourceAsStream("/mediawiki/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
