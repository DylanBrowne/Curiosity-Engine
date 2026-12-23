package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.HttpFetcher;
import com.curiosityengine.pipeline.wikidata.HttpProperties;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExtractDownloaderTest {

    private static final String LATEST = "/us/washington-latest.osm.pbf";
    private static final String DATED_NAME = "washington-261221.osm.pbf";
    private static final String DATED = "/us/" + DATED_NAME;
    private static final String CONTENT = "pretend this is 350 MB";
    private static final String CONTENT_MD5 = md5(CONTENT);

    private final FakeWikidataServer server = new FakeWikidataServer();

    @TempDir
    Path tempDir;

    private Path cacheDir;
    private ExtractDownloader downloader;

    @BeforeEach
    void setUp() {
        cacheDir = tempDir.resolve("cache"); // does not exist yet
        downloader = new ExtractDownloader(
                new HttpFetcher(new HttpProperties("TestAgent/1.0 (test)", 0, 3)),
                new OsmProperties(
                        cacheDir, Duration.ofSeconds(10), List.of("unused"), Duration.ofSeconds(10), 10000, 250));
        server.on(LATEST, r -> Response.status(301).withHeader("Location", server.uri(DATED).toString()));
        server.on(DATED + ".md5", r -> Response.ok(CONTENT_MD5 + "  " + DATED_NAME + "\n"));
        server.on(DATED, r -> r.method().equals("HEAD") ? Response.status(200) : Response.ok(CONTENT));
    }

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void downloadsDatedExtract() {
        Instant before = Instant.now();

        ExtractFile extract = downloader.fetch(server.uri(LATEST));

        assertThat(extract.path()).isEqualTo(cacheDir.resolve(DATED_NAME)).hasContent(CONTENT);
        assertThat(extract.sourceUrl()).isEqualTo(server.uri(DATED));
        assertThat(extract.md5()).isEqualTo(CONTENT_MD5);
        assertThat(extract.obtainedAt()).isBetween(before, Instant.now());
        assertThat(cachedFiles()).containsExactly(DATED_NAME);
    }

    @Test
    void reusesCachedExtract() throws IOException {
        cache(DATED_NAME, CONTENT);
        Instant before = Instant.now();

        ExtractFile extract = downloader.fetch(server.uri(LATEST));

        assertThat(extract.path()).isEqualTo(cacheDir.resolve(DATED_NAME)).hasContent(CONTENT);
        assertThat(extract.sourceUrl()).isEqualTo(server.uri(DATED));
        assertThat(extract.md5()).isEqualTo(CONTENT_MD5);
        assertThat(extract.obtainedAt()).isBetween(before, Instant.now());
        assertThat(downloads()).isEmpty();
    }

    @Test
    void replacesACachedFileWithTheWrongChecksum() throws IOException {
        cache(DATED_NAME, "damaged");

        ExtractFile extract = downloader.fetch(server.uri(LATEST));

        assertThat(extract.path()).hasContent(CONTENT);
        assertThat(downloads()).hasSize(1);
        assertThat(cachedFiles()).containsExactly(DATED_NAME);
    }

    @Test
    void checksumComparisonIgnoresLetterCase() {
        server.on(DATED + ".md5", r -> Response.ok(CONTENT_MD5.toUpperCase(Locale.ROOT) + "  " + DATED_NAME));

        assertThat(downloader.fetch(server.uri(LATEST)).md5()).isEqualTo(CONTENT_MD5);
    }

    @Test
    void checksumMismatchFails() {
        String published = md5("something else");
        server.on(DATED + ".md5", r -> Response.ok(published + "  " + DATED_NAME));

        assertThatThrownBy(() -> downloader.fetch(server.uri(LATEST)))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining(published)
                .hasMessageContaining(CONTENT_MD5);

        assertThat(cachedFiles()).isEmpty();
    }

    @Test
    void checksumFileWithoutAChecksumFails() {
        server.on(DATED + ".md5", r -> Response.ok("<html>try again later</html>"));

        assertThatThrownBy(() -> downloader.fetch(server.uri(LATEST)))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining(DATED + ".md5")
                .hasMessageContaining("no MD5");

        assertThat(downloads()).isEmpty();
    }

    @Test
    void undatedRedirectFails() {
        server.on(LATEST, r -> Response.status(200)); // no redirect

        assertThatThrownBy(() -> downloader.fetch(server.uri(LATEST)))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("did not lead to a dated extract");

        assertThat(server.requests()).extracting(Request::method).containsOnly("HEAD");
    }

    @Test
    void redirectCannotChooseAPathOutsideTheCache() {
        String hostile = "/us/..%5C..%2Fwashington-261221.osm.pbf";
        server.on(LATEST, r -> Response.status(301).withHeader("Location", hostile));
        server.on("/us/", r -> Response.status(200));

        assertThatThrownBy(() -> downloader.fetch(server.uri(LATEST)))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("did not lead to a dated extract");

        assertThat(server.requests()).extracting(Request::method).containsOnly("HEAD");
    }

    @Test
    void brokenDownloadLeavesNoExtract() throws IOException {
        // The fake server only sends complete bodies, so this one breaks off after 10 of 1,000 bytes.
        HttpServer breaking = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        breaking.createContext(DATED, exchange -> {
            if (exchange.getRequestMethod().equals("HEAD")) {
                exchange.sendResponseHeaders(200, -1);
            } else {
                exchange.sendResponseHeaders(200, 1000);
                exchange.getResponseBody().write(new byte[10]);
                exchange.getResponseBody().flush();
            }
            exchange.close();
        });
        breaking.createContext(DATED + ".md5", exchange -> {
            byte[] body = CONTENT_MD5.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        breaking.start();
        try {
            URI dated = URI.create("http://127.0.0.1:" + breaking.getAddress().getPort() + DATED);

            assertThatThrownBy(() -> downloader.fetch(dated))
                    .isInstanceOf(UpstreamException.class)
                    .hasCauseInstanceOf(IOException.class);
        } finally {
            breaking.stop(0);
        }

        assertThat(cachedFiles()).isEmpty();
    }

    @Test
    void deleteCachedRemovesOnlyThatFile() throws IOException {
        cache(DATED_NAME, CONTENT);
        cache("washington-261220.osm.pbf", "older");
        cache("notes.txt", "mine");

        downloader.deleteCached(server.uri(DATED));

        assertThat(cachedFiles()).containsExactlyInAnyOrder("washington-261220.osm.pbf", "notes.txt");
        assertThatCode(() -> downloader.deleteCached(server.uri(DATED))).as("already gone").doesNotThrowAnyException();
    }

    @Test
    void deleteCachedRejectsAnythingButADatedExtract() throws IOException {
        cache("notes.txt", "mine");

        for (String url : List.of("https://example.test/notes.txt", "https://example.test/..%2Fx-261221.osm.pbf",
                "https://example.test/", "https://example.test", "mailto:x-261221.osm.pbf")) {
            assertThatThrownBy(() -> downloader.deleteCached(URI.create(url))).as(url)
                    .isInstanceOf(IllegalArgumentException.class);
        }

        assertThat(cachedFiles()).containsExactly("notes.txt");
    }

    private void cache(String name, String content) throws IOException {
        Files.createDirectories(cacheDir);
        Files.writeString(cacheDir.resolve(name), content);
    }

    /** Names of everything in the cache directory, so a leftover {@code download.part} is noticed too. */
    private List<String> cachedFiles() {
        String[] names = cacheDir.toFile().list();
        return names == null ? List.of() : List.of(names);
    }

    /** Requests for the extract itself, as opposed to its checksum or the HEAD request. */
    private List<Request> downloads() {
        return server.requestsTo(DATED).stream().filter(r -> r.method().equals("GET")).toList();
    }

    private static String md5(String text) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
