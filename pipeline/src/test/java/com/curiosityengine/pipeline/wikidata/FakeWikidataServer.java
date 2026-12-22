package com.curiosityengine.pipeline.wikidata;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

/**
 * A tiny in-process HTTP server standing in for Wikidata in tests, built on the JDK's own
 * {@link HttpServer} so no mocking library is needed. Each path gets a handler that turns a
 * recorded request into a scripted response; every request is recorded for assertions.
 */
public final class FakeWikidataServer implements AutoCloseable {

    /**
     * @param query    the query string, decoded into a map
     * @param rawQuery the query string exactly as sent, for asserting on its encoding
     */
    public record Request(String method, String path, Map<String, String> query, String userAgent, String rawQuery) {}

    public record Response(int status, String body, Map<String, String> headers) {
        public static Response ok(String body) {
            return new Response(200, body, Map.of("Content-Type", "application/json; charset=utf-8"));
        }

        public static Response status(int status) {
            return new Response(status, "", Map.of());
        }

        public Response withHeader(String name, String value) {
            var copy = new java.util.HashMap<>(headers);
            copy.put(name, value);
            return new Response(status, body, Map.copyOf(copy));
        }
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();

    public FakeWikidataServer() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.start();
    }

    /** Registers (or replaces) the handler for an exact path, e.g. {@code /sparql}. */
    public FakeWikidataServer on(String path, Function<Request, Response> handler) {
        try {
            server.removeContext(path);
        } catch (IllegalArgumentException notRegistered) {
            // first registration for this path
        }
        server.createContext(path, exchange -> {
            Request request = new Request(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    parseQuery(exchange.getRequestURI().getRawQuery()),
                    exchange.getRequestHeaders().getFirst("User-Agent"),
                    exchange.getRequestURI().getRawQuery());
            requests.add(request);
            Response response = handler.apply(request);
            byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
            response.headers().forEach((k, v) -> exchange.getResponseHeaders().add(k, v));
            exchange.sendResponseHeaders(response.status(), body.length == 0 ? -1 : body.length);
            if (body.length > 0) {
                exchange.getResponseBody().write(body);
            }
            exchange.close();
        });
        return this;
    }

    public URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    public List<Request> requestsTo(String path) {
        return requests.stream().filter(r -> r.path().equals(path)).toList();
    }

    public static String fixture(String name) {
        try (InputStream in = FakeWikidataServer.class.getResourceAsStream("/wikidata/" + name)) {
            if (in == null) {
                throw new IllegalArgumentException("No fixture " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        if (rawQuery == null || rawQuery.isEmpty()) {
            return Map.of();
        }
        var map = new java.util.HashMap<String, String>();
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            String key = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            map.put(key, value);
        }
        return Map.copyOf(map);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
