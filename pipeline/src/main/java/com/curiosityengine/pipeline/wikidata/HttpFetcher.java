package com.curiosityengine.pipeline.wikidata;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodySubscribers;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Polite HTTP client for public data sources: identifies itself, spaces requests out, and retries
 * transient failures. It reads text, resolves redirects and downloads files, all by the same rules.
 *
 * <ul>
 *   <li>Every request waits until at least {@code minDelayMs} has passed since the previous one.
 *   <li>429 (rate limited), 502 and 504 (a server in front got no good answer from the one behind it),
 *       503 (unavailable), and I/O errors (including timeouts) are retried up to
 *       {@code maxAttempts} total, with an exponential backoff. If the server sends a longer
 *       {@code Retry-After} in seconds, we wait that long (capped at
 *       {@value #MAX_RETRY_AFTER_SECONDS}s). A shorter one changes nothing, because a busy server can
 *       send "1" for minutes. A date in that header is ignored.
 *   <li>Any other non-2xx status fails immediately: retrying a 404 or 400 cannot succeed.
 * </ul>
 */
@Component
public class HttpFetcher {

    private static final Logger log = LoggerFactory.getLogger(HttpFetcher.class);
    private static final Set<Integer> RETRYABLE = Set.of(429, 502, 503, 504);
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
        HttpRequest request = requestTo(uri, accept).GET().build();
        return sendWithRetries(request,
                r -> client.send(r, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))).body();
    }

    /**
     * Follows the redirects from {@code uri} and returns the address they end at. Sends HEAD
     * requests, so nothing is downloaded.
     *
     * @throws UpstreamException on a non-retryable status, or when retries are exhausted
     */
    public URI resolve(URI uri) {
        HttpRequest request = requestTo(uri, "*/*").HEAD().build();
        return sendWithRetries(request, r -> client.send(r, HttpResponse.BodyHandlers.discarding())).uri();
    }

    /**
     * Streams the body of a successful GET to {@code target}, replacing any file there. If the
     * download fails, no file is left at {@code target}.
     *
     * @param timeout limit for one attempt, from sending the request to the last byte
     * @throws UpstreamException on a non-retryable status, or when retries are exhausted
     */
    public void download(URI uri, Path target, Duration timeout) {
        // Not REQUEST_TIMEOUT: from a later JDK on, this limit covers the body too (JDK-8208693), and
        // every download longer than that would fail.
        HttpRequest request = requestTo(uri, "*/*").timeout(timeout).GET().build();
        try {
            sendWithRetries(request, r -> sendToFile(r, target, timeout));
        } catch (RuntimeException e) {
            try {
                Files.deleteIfExists(target);
            } catch (IOException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    /**
     * One download attempt. On our JDK the request's own timeout ends when the headers arrive, so it
     * would wait forever for a body that stalls. Waiting on the whole exchange with a limit does not.
     */
    private HttpResponse<Path> sendToFile(HttpRequest request, Path target, Duration timeout)
            throws IOException, InterruptedException {
        // A cancelled attempt can live on for a moment: writing to its file, or only now opening it.
        // So every attempt gets a new file, and the response may open that file but not create one.
        Files.deleteIfExists(target);
        Files.createFile(target);
        CompletableFuture<HttpResponse<Path>> exchange = client.sendAsync(request, response ->
                isSuccess(response.statusCode())
                        ? BodySubscribers.ofFile(target, StandardOpenOption.WRITE)
                        : BodySubscribers.replacing(null));
        try {
            return exchange.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            throw new HttpTimeoutException("download not finished within " + timeout);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException ioFailure) {
                throw ioFailure;
            }
            throw new IllegalStateException("Unexpected failure downloading " + request.uri(), e.getCause());
        } finally {
            exchange.cancel(true); // stops the transfer after a timeout or interrupt; otherwise it has already ended
        }
    }

    private HttpRequest.Builder requestTo(URI uri, String accept) {
        return HttpRequest.newBuilder(uri)
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", properties.userAgent())
                .header("Accept", accept);
    }

    /** One attempt at a request. */
    @FunctionalInterface
    private interface Attempt<T> {
        HttpResponse<T> send(HttpRequest request) throws IOException, InterruptedException;
    }

    /** Returns the first successful response, applying the class's politeness and retry rules. */
    private <T> HttpResponse<T> sendWithRetries(HttpRequest request, Attempt<T> sender) {
        String method = request.method();
        URI uri = request.uri();
        for (int attempt = 1; ; attempt++) {
            boolean last = attempt >= properties.maxAttempts();
            long waitMs;
            try {
                awaitPoliteGap();
                HttpResponse<T> response = sender.send(request);
                int status = response.statusCode();
                if (isSuccess(status)) {
                    return response;
                }
                if (!RETRYABLE.contains(status) || last) {
                    throw new UpstreamException(method, uri, status,
                            "attempt %d of %d".formatted(attempt, properties.maxAttempts()), null);
                }
                long askedMs = response.headers().firstValue("Retry-After")
                        .flatMap(HttpFetcher::parseRetryAfterSeconds)
                        .map(s -> Math.min(s, MAX_RETRY_AFTER_SECONDS) * 1000)
                        .orElse(0L);
                waitMs = Math.max(askedMs, backoffMs(attempt));
                log.warn("HTTP {} from {}; retrying in {} ms (attempt {} of {})",
                        status, uri, waitMs, attempt, properties.maxAttempts());
            } catch (IOException e) {
                if (last) {
                    throw new UpstreamException(method, uri, -1, e.toString(), e);
                }
                waitMs = backoffMs(attempt);
                log.warn("I/O error from {}: {}; retrying in {} ms", uri, e.toString(), waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new UpstreamException(method, uri, -1, "interrupted", e);
            }
            sleep(waitMs);
        }
    }

    private static boolean isSuccess(int status) {
        return status >= 200 && status < 300;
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
            return java.util.Optional.empty(); // HTTP-date form: only our own backoff counts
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
