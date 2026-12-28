package com.curiosityengine.pipeline.wikidata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HttpFetcherTest {

    private final FakeWikidataServer server = new FakeWikidataServer();
    private final HttpFetcher fetcher = new HttpFetcher(new HttpProperties("TestAgent/1.0 (test)", 0, 3));

    @TempDir
    Path dir;

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void sendsUserAgent() {
        server.on("/x", r -> Response.ok("{}"));

        fetcher.get(server.uri("/x"));

        assertThat(server.requests()).singleElement()
                .extracting(FakeWikidataServer.Request::userAgent).isEqualTo("TestAgent/1.0 (test)");
    }

    @Test
    void retriesOn429HonoringRetryAfter() {
        AtomicInteger calls = new AtomicInteger();
        server.on("/x", r -> calls.incrementAndGet() == 1
                ? Response.status(429).withHeader("Retry-After", "0")
                : Response.ok("{\"ok\":true}"));

        String body = fetcher.get(server.uri("/x"));

        assertThat(body).isEqualTo("{\"ok\":true}");
        assertThat(server.requests()).hasSize(2);
    }

    @Test
    void shortRetryAfterDoesNotReplaceTheBackoff() {
        // MusicBrainz sends "Retry-After: 1" while it is busy, for a minute or more. Coming back that soon spends
        // every attempt within the same busy spell.
        HttpFetcher patient = new HttpFetcher(new HttpProperties("TestAgent/1.0 (test)", 100, 3));
        AtomicInteger calls = new AtomicInteger();
        server.on("/x", r -> calls.incrementAndGet() < 3
                ? Response.status(503).withHeader("Retry-After", "0")
                : Response.ok("{}"));

        long start = System.nanoTime();
        patient.get(server.uri("/x"));

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(200 + 400));
    }

    @Test
    void waitsAsLongAsTheServerAsks() {
        AtomicInteger calls = new AtomicInteger();
        server.on("/x", r -> calls.incrementAndGet() == 1
                ? Response.status(503).withHeader("Retry-After", "1")
                : Response.ok("{}"));

        long start = System.nanoTime();
        fetcher.get(server.uri("/x")); // its own backoff is 0 ms

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofSeconds(1));
    }

    @Test
    void throwsAfterMaxAttempts() {
        server.on("/x", r -> Response.status(503));

        assertThatThrownBy(() -> fetcher.get(server.uri("/x")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("503");
        assertThat(server.requests()).hasSize(3);
    }

    /** 502 and 504 come from the server in front when the one behind it is gone or slow for a moment. */
    @ParameterizedTest
    @ValueSource(ints = {429, 502, 503, 504})
    void retriesWhatPassesByItself(int status) {
        AtomicInteger calls = new AtomicInteger();
        server.on("/x", r -> calls.incrementAndGet() < 3 ? Response.status(status) : Response.ok("{\"ok\":true}"));

        assertThat(fetcher.get(server.uri("/x"))).isEqualTo("{\"ok\":true}");
        assertThat(server.requests()).hasSize(3);
    }

    /** The Wikidata Query Service answers 500 to a query that is too slow. Sending it again would only add load. */
    @Test
    void throwsImmediatelyOn500() {
        server.on("/x", r -> Response.status(500));

        assertThatThrownBy(() -> fetcher.get(server.uri("/x")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("500");
        assertThat(server.requests()).hasSize(1);
    }

    @Test
    void throwsImmediatelyOn404() {
        server.on("/x", r -> Response.status(404));

        assertThatThrownBy(() -> fetcher.get(server.uri("/x")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("404");
        assertThat(server.requests()).hasSize(1);
    }

    @Test
    void rejectsBlankUserAgent() {
        assertThatThrownBy(() -> new HttpProperties(" ", 0, 3)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void resolveReturnsRedirectTarget() {
        server.on("/latest", r -> Response.status(301).withHeader("Location", "/dated"));
        server.on("/dated", r -> Response.status(200));

        assertThat(fetcher.resolve(server.uri("/latest"))).isEqualTo(server.uri("/dated"));
        assertThat(server.requests()).hasSize(2).allSatisfy(r -> {
            assertThat(r.method()).isEqualTo("HEAD");
            assertThat(r.userAgent()).isEqualTo("TestAgent/1.0 (test)");
        });
    }

    @Test
    void failedResolveSaysItWasAHeadRequest() {
        server.on("/latest", r -> Response.status(404));

        assertThatThrownBy(() -> fetcher.resolve(server.uri("/latest")))
                .isInstanceOf(UpstreamException.class)
                .hasMessage("HEAD " + server.uri("/latest") + " failed with HTTP 404: attempt 1 of 3");
    }

    @Test
    void downloadWritesBodyToFile() {
        server.on("/x", r -> Response.ok("the extract"));
        Path target = dir.resolve("x.part");

        fetcher.download(server.uri("/x"), target, Duration.ofSeconds(10));

        assertThat(target).hasContent("the extract");
        assertThat(server.requests()).singleElement().satisfies(r -> {
            assertThat(r.method()).isEqualTo("GET");
            assertThat(r.userAgent()).isEqualTo("TestAgent/1.0 (test)");
        });
    }

    @Test
    void downloadReplacesALongerLeftoverFile() throws IOException {
        server.on("/x", r -> Response.ok("new"));
        Path target = Files.writeString(dir.resolve("x.part"), "left over from a crash");

        fetcher.download(server.uri("/x"), target, Duration.ofSeconds(10));

        assertThat(target).hasContent("new");
    }

    @Test
    void downloadRetriesOn503() {
        AtomicInteger calls = new AtomicInteger();
        server.on("/x", r -> calls.incrementAndGet() == 1 ? Response.status(503) : Response.ok("the extract"));
        Path target = dir.resolve("x.part");

        fetcher.download(server.uri("/x"), target, Duration.ofSeconds(10));

        assertThat(target).hasContent("the extract");
        assertThat(server.requests()).hasSize(2);
    }

    @Test
    void errorBodyIsNotWritten() {
        server.on("/x", r -> new Response(404, "<html>not here</html>", Map.of()));
        Path target = dir.resolve("x.part");

        assertThatThrownBy(() -> fetcher.download(server.uri("/x"), target, Duration.ofSeconds(10)))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("404");

        assertThat(target).doesNotExist();
        assertThat(server.requests()).hasSize(1);
    }

    @Test
    void retryAfterABrokenTransferStartsFromAnEmptyFile() throws IOException {
        AtomicInteger calls = new AtomicInteger();
        Path target = dir.resolve("x.part");
        HttpServer broken = startServer(exchange -> {
            if (calls.incrementAndGet() == 1) {
                sendTenOfAThousandBytes(exchange);
            } else {
                exchange.sendResponseHeaders(200, 3);
                exchange.getResponseBody().write("new".getBytes(StandardCharsets.UTF_8));
            }
            exchange.close();
        });
        try {
            fetcher.download(uri(broken), target, Duration.ofSeconds(10));
        } finally {
            broken.stop(0);
        }

        assertThat(target).hasContent("new");
        assertThat(calls).hasValue(2);
    }

    @Test
    @Timeout(5)
    void stalledBodyTimesOut() throws Exception {
        HttpFetcher oneAttempt = new HttpFetcher(new HttpProperties("TestAgent/1.0 (test)", 0, 1));
        CountDownLatch timedOut = new CountDownLatch(1);
        CountDownLatch connectionClosed = new CountDownLatch(1);
        Path target = dir.resolve("x.part");
        HttpServer stalling = startServer(exchange -> {
            sendTenOfAThousandBytes(exchange);
            await(timedOut);
            sendSlowlyUntilTheClientHangsUp(exchange, connectionClosed);
        });
        try {
            assertThatThrownBy(() -> oneAttempt.download(uri(stalling), target, Duration.ofSeconds(1)))
                    .isInstanceOf(UpstreamException.class)
                    .hasCauseInstanceOf(HttpTimeoutException.class);

            assertThat(target).doesNotExist();
            timedOut.countDown();
            assertThat(connectionClosed.await(2, TimeUnit.SECONDS)).as("transfer stopped").isTrue();
        } finally {
            timedOut.countDown();
            stalling.stop(0);
        }
    }

    @Test
    @Timeout(20)
    void interruptDuringTheBodyStopsTheTransfer() throws Exception {
        Thread downloading = Thread.currentThread();
        CountDownLatch connectionClosed = new CountDownLatch(1);
        Path target = dir.resolve("x.part");
        HttpServer slow = startServer(exchange -> {
            sendTenOfAThousandBytes(exchange);
            // Until the bytes are in the file, the client may not have opened it. It would then fail to
            // open the deleted file and hang up by itself, which would prove nothing about cancelling.
            for (int i = 0; i < 500 && Files.size(target) < 10; i++) {
                pause();
            }
            downloading.interrupt();
            sendSlowlyUntilTheClientHangsUp(exchange, connectionClosed);
        });
        try {
            assertThatThrownBy(() -> fetcher.download(uri(slow), target, Duration.ofSeconds(10)))
                    .isInstanceOf(UpstreamException.class)
                    .hasMessageContaining("interrupted");

            assertThat(Thread.interrupted()).as("interrupt flag").isTrue(); // also clears it for later tests
            assertThat(connectionClosed.await(5, TimeUnit.SECONDS)).as("transfer stopped").isTrue();
            assertThat(target).doesNotExist();
        } finally {
            slow.stop(0);
        }
    }

    /** What a cancelled attempt runs into when it reaches its file only after the cleanup. */
    @Test
    void responseDoesNotBringBackADeletedFile() {
        Path target = dir.resolve("x.part");
        server.on("/x", r -> {
            target.toFile().delete();
            return Response.ok("too late");
        });

        assertThatThrownBy(() -> fetcher.download(server.uri("/x"), target, Duration.ofSeconds(10)))
                .isInstanceOf(UpstreamException.class)
                .hasCauseInstanceOf(NoSuchFileException.class);

        assertThat(target).doesNotExist();
        assertThat(server.requests()).hasSize(3); // a file error is retried like any other I/O error
    }

    /**
     * The interrupt comes as early as possible here, so it races with the client opening the file,
     * which must not bring the file back. Repeated because either side can win.
     */
    @RepeatedTest(10)
    @Timeout(20)
    void interruptedDownloadStopsAndKeepsTheInterruptFlag() throws Exception {
        Thread downloading = Thread.currentThread();
        CountDownLatch connectionClosed = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Path target = dir.resolve("x.part");
        HttpServer slow = startServer(exchange -> {
            calls.incrementAndGet();
            sendTenOfAThousandBytes(exchange);
            downloading.interrupt();
            sendSlowlyUntilTheClientHangsUp(exchange, connectionClosed);
        });
        try {
            assertThatThrownBy(() -> fetcher.download(uri(slow), target, Duration.ofSeconds(10)))
                    .isInstanceOf(UpstreamException.class)
                    .hasMessageContaining("interrupted");

            assertThat(Thread.interrupted()).as("interrupt flag").isTrue(); // also clears it for later tests
            assertThat(connectionClosed.await(5, TimeUnit.SECONDS)).as("transfer ended").isTrue();
            assertThat(target).doesNotExist();
            assertThat(calls).hasValue(1);
        } finally {
            slow.stop(0);
        }
    }

    /** A server for incomplete bodies, which {@link FakeWikidataServer} cannot send. */
    private static HttpServer startServer(HttpHandler handler) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", handler);
        server.start();
        return server;
    }

    private static URI uri(HttpServer server) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/x");
    }

    private static void sendTenOfAThousandBytes(HttpExchange exchange) throws IOException {
        exchange.sendResponseHeaders(200, 1000);
        exchange.getResponseBody().write(new byte[10]);
        exchange.getResponseBody().flush();
    }

    /** Continues a body of 1,000 bytes. Counts down only if the client closes the connection before the end. */
    private static void sendSlowlyUntilTheClientHangsUp(HttpExchange exchange, CountDownLatch connectionClosed) {
        try {
            for (int i = 0; i < 900; i++) {
                pause();
                exchange.getResponseBody().write(0);
                exchange.getResponseBody().flush();
            }
        } catch (IOException clientHungUp) {
            connectionClosed.countDown();
        }
    }

    private static void pause() {
        try {
            Thread.sleep(10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
