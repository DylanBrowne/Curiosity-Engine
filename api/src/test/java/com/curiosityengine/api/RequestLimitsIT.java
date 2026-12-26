package com.curiosityengine.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.api.support.ApiTestBase;
import java.io.IOException;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.web.server.context.WebServerApplicationContext;

/**
 * How much a client may send, and how long it may be silent. The server is a real one with the limits of {@code application.yml}. None
 * of these requests is answered by our own code, so none of them may put a position into the log either.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.hikari.maximum-pool-size=4")
class RequestLimitsIT extends ApiTestBase {

    private static final String HERE = "/api/v1/suggestions/random?lat=47.6123456&lon=-122.3398765";

    @LocalServerPort
    private int port;

    @Autowired
    private WebServerApplicationContext context;

    /** The address and the headers share 8 KB. */
    @Test
    void longAddressIsRefused(CapturedOutput output) throws IOException {
        graph.clear();

        assertThat(answer(get(HERE + "&x=" + "a".repeat(7_000)), 5)).startsWith("HTTP/1.1 503");
        assertThat(answer(get(HERE + "&x=" + "a".repeat(9_000)), 5)).startsWith("HTTP/1.1 400")
                .doesNotContain("6123456").doesNotContain("3398765");

        assertThat(output).doesNotContain("6123456").doesNotContain("3398765");
    }

    /** No request has a body. The server does not wait for the rest of one. */
    @Test
    void restOfABodyIsNotAwaited() throws IOException {
        assertThat(answer(post(1) + "x", 5)).startsWith("HTTP/1.1 405");
        assertThat(answer(post(1_000_000) + "x", 5)).startsWith("HTTP/1.1 405");
    }

    /** Two clients go silent: one in the middle of its address, one before the body that it announced. */
    @Test
    void silentClientIsGivenUp(CapturedOutput output) throws Exception {
        try (var clients = Executors.newFixedThreadPool(2)) {
            Future<String> halfAnAddress = clients.submit(() -> answer("GET " + HERE, 15));
            Future<String> noBody = clients.submit(() -> answer(post(1_000_000), 15));

            assertThat(halfAnAddress.get()).doesNotContain("6123456").doesNotContain("3398765");
            assertThat(noBody.get()).startsWith("HTTP/1.1 405");
        }
        assertThat(output).doesNotContain("6123456").doesNotContain("3398765");
    }

    /** A proxy in front of the API has to count with this number (ADR 0008). */
    @Test
    void idleConnectionStaysOpenForAMinute() {
        var server = (TomcatWebServer) context.getWebServer();

        assertThat(server.getTomcat().getConnector().getProperty("keepAliveTimeout")).isEqualTo(60_000);
    }

    private static String post(int announced) {
        return "POST /api/v1/items/Q1 HTTP/1.1\r\nHost: localhost\r\nContent-Length: " + announced + "\r\n\r\n";
    }

    private static String get(String address) {
        return "GET " + address + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n";
    }

    /** All that the server sends until it closes the connection. Fails if it is still open after so many seconds. */
    private String answer(String request, int seconds) throws IOException {
        try (var socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(seconds * 1000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
