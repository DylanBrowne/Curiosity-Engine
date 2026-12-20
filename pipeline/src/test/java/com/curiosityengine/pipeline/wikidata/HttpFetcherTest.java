package com.curiosityengine.pipeline.wikidata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HttpFetcherTest {

    private final FakeWikidataServer server = new FakeWikidataServer();
    private final HttpFetcher fetcher = new HttpFetcher(new HttpProperties("TestAgent/1.0 (test)", 0, 3));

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
    void throwsAfterMaxAttempts() {
        server.on("/x", r -> Response.status(503));

        assertThatThrownBy(() -> fetcher.get(server.uri("/x")))
                .isInstanceOf(UpstreamException.class)
                .hasMessageContaining("503");
        assertThat(server.requests()).hasSize(3);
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
}
