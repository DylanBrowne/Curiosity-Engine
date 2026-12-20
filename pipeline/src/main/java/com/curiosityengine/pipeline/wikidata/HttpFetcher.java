package com.curiosityengine.pipeline.wikidata;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Polite HTTP GET for public data sources: identifies itself, spaces requests out, and retries
 * transient failures.
 *
 * <ul>
 *   <li>Every request waits until at least {@code minDelayMs} has passed since the previous one.
 *   <li>429 (rate limited), 503 (unavailable), and I/O errors (including timeouts) are retried up to
 *       {@code maxAttempts} total, waiting {@code Retry-After} seconds when the server sends it
 *       (capped at {@value #MAX_RETRY_AFTER_SECONDS}s), otherwise an exponential backoff.
 *   <li>Any other non-2xx status fails immediately: retrying a 404 or 400 cannot succeed.
 * </ul>
 */
@Component
public class HttpFetcher {

    private static final Logger log = LoggerFactory.getLogger(HttpFetcher.class);
    private static final Set<Integer> RETRYABLE = Set.of(429, 503);
    static final long MAX_RETRY_AFTER_SECONDS = 60;
    // Above WDQS's own ~60 s query limit, so a hopeless query ends with the server's 500 (not
    // retried) rather than a client timeout (retried as I/O), which would re-send a heavy query.
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(75);

    private final HttpProperties properties;
    private final HttpClient client;
    private long lastRequestNanos = Long.MIN_VALUE;

    public HttpFetcher(HttpProperties properties) {
        this.properties = properties;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /**
     * Returns the response body of a successful GET.
     *
     * @throws UpstreamException on a non-retryable status, or when retries are exhausted
     */
    public String get(URI uri) {
        return get(uri, "application/json");
    }

    public String get(URI uri, String accept) {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", properties.userAgent())
                .header("Accept", accept)
                .GET()
                .build();

        for (int attempt = 1; ; attempt++) {
            boolean last = attempt >= properties.maxAttempts();
            long waitMs;
            try {
                awaitPoliteGap();
                HttpResponse<String> response =
                        client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    return response.body();
                }
                if (!RETRYABLE.contains(status) || last) {
                    throw new UpstreamException(uri, status, "attempt %d of %d".formatted(attempt, properties.maxAttempts()), null);
                }
                waitMs = response.headers().firstValue("Retry-After")
                        .flatMap(HttpFetcher::parseRetryAfterSeconds)
                        .map(s -> Math.min(s, MAX_RETRY_AFTER_SECONDS) * 1000)
                        .orElse(backoffMs(attempt));
                log.warn("HTTP {} from {}; retrying in {} ms (attempt {} of {})", status, uri, waitMs, attempt, properties.maxAttempts());
            } catch (IOException e) {
                if (last) {
                    throw new UpstreamException(uri, -1, e.toString(), e);
                }
                waitMs = backoffMs(attempt);
                log.warn("I/O error from {}: {}; retrying in {} ms", uri, e.toString(), waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new UpstreamException(uri, -1, "interrupted", e);
            }
            sleep(waitMs);
        }
    }

    private synchronized void awaitPoliteGap() throws InterruptedException {
        long gapNanos = properties.minDelayMs() * 1_000_000;
        if (lastRequestNanos != Long.MIN_VALUE) {
            long remaining = lastRequestNanos + gapNanos - System.nanoTime();
            if (remaining > 0) {
                Thread.sleep(Duration.ofNanos(remaining));
            }
        }
        lastRequestNanos = System.nanoTime();
    }

    /** Doubles per attempt from the politeness delay: with the 1000 ms default, 2 s then 4 s. */
    private long backoffMs(int attempt) {
        return properties.minDelayMs() * (1L << attempt);
    }

    private static java.util.Optional<Long> parseRetryAfterSeconds(String value) {
        try {
            return java.util.Optional.of(Math.max(0, Long.parseLong(value.trim())));
        } catch (NumberFormatException httpDate) {
            return java.util.Optional.empty(); // HTTP-date form: fall back to backoff
        }
    }

    private static void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while backing off", e);
        }
    }
}
