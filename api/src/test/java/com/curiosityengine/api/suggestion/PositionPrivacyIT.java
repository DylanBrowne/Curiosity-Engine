package com.curiosityengine.api.suggestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.api.support.ApiTestBase;
import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * A position must not reach the log or the text of an error. The server is a real one, with the log levels of
 * {@code application.yml}: Tomcat reads an address before any code of ours does.
 */
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.hikari.maximum-pool-size=4")
class PositionPrivacyIT extends ApiTestBase {

    private static final String PATH = "/api/v1/suggestions/random";

    /** Digits that nothing else in this test holds. */
    private static final String HERE = PATH + "?lat=47.6123456&lon=-122.3398765";

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    @Test
    void positionIsNotLogged(CapturedOutput output) throws Exception {
        graph.clear();
        // Nothing to suggest.
        expect(503, "no places to suggest", HERE);

        graph.place("Q1", "A hill", 47.7, -122.3);
        graph.suggestion("Q1");
        expect(200, "\"qid\":\"Q1\"", HERE);
        expect(400, "must not be negative", HERE + "&minKm=-1");
        expect(400, "'lat' must be a number", PATH + "?lat=47.6123456x&lon=-122.3398765");
        expect(400, "'lon' must be a number", PATH + "?lat=47.6123456&lon=-122.3398765x");
        expect(400, "belong together", PATH + "?lat=47.6123456");
        expect(404, "No place within", HERE + "&maxKm=0.001");
        // The query with the position fails, and its failure is logged.
        graph.whileSuggestionsAreLocked(() -> expect(503, "cannot be read", HERE));

        // Addresses that no client library would send as they are.
        expectRaw("400", PATH + "?lat=47.6123456&lon=-122.3398765{");
        expectRaw("400", PATH + "?lat=47.6123456%zz&lon=-122.3398765%zz");
        expectRaw("400", PATH + "?lat=47.6123456%&lon=-122.3398765%");
        expectRaw("400", PATH + "?lat=47.6123456%ff&lon=-122.3398765%ff");

        // Also where no code of ours asks for a position.
        expectRaw("200", "/api/v1/items/Q1?lat=47.6123456%zz&lon=-122.3398765%zz");
        expectRaw("404", "/api/v1/nothing?lat=47.6123456%zz&lon=-122.3398765%zz");

        // A position in the path, where no parameter is: an encoded "?", a path made up, and one Spring warns about.
        String nothing = "There is nothing at this address.";
        String encoded = PATH + "%3Flat=47.6123456&lon=-122.3398765";
        String inThePath = PATH + "/47.6123456/-122.3398765";
        expect(404, nothing, encoded);
        expect(404, nothing, inThePath);
        expect("POST", 404, nothing, inThePath);
        expect(404, nothing, "/url:47.6123456");
        // Also under the addresses of the documentation, which the library answers.
        for (String documentation : List.of("/swagger-ui", "/swagger-ui.html", "/v3/api-docs", "/v3/api-docs.yaml",
                "/v3/api-docs/swagger-config", "/webjars", "/webjars/swagger-ui")) {
            expect(404, nothing, documentation + "/47.6123456");
            expect(404, nothing, documentation + "/47.6123456/-122.3398765");
        }
        expectRaw("400", "/swagger-ui.html?lat=47.6123456%zz&lon=-122.3398765%zz");

        // Answered by Spring Boot's own error page: an address that the server keeps to itself, and a TRACE request.
        expectRaw("404", "/WEB-INF/47.6123456/-122.3398765");
        expectRaw("TRACE", "405", PATH + "/47.6123456/-122.3398765");

        assertThat(output).contains("The data could not be read", "st_distance");
        assertThat(output).doesNotContain("6123456").doesNotContain("3398765");
    }

    /** The sides of a part of the map are as private as a position: whoever asks may be in the middle of it. */
    @Test
    void sidesAreNotLogged(CapturedOutput output) throws Exception {
        String path = "/api/v1/suggestions?";
        String southAndNorth = "&south=47.6123456&north=47.7123456";
        String sides = path + "west=-122.3398765&east=-122.2398765" + southAndNorth;
        graph.clear();
        graph.place("Q1", "A hill", 47.65, -122.3);
        graph.suggestion("Q1");

        expect(200, "\"qid\":\"Q1\"", sides);
        expect(400, "'west' must be less than 'east'",
                path + "west=-122.2398765&east=-122.3398765" + southAndNorth);
        expect(400, "'south' must be a number",
                path + "west=-122.3398765&east=-122.2398765&south=47.6123456x&north=47.7123456");
        // The query with the sides fails, and its failure is logged.
        graph.whileSuggestionsAreLocked(() -> expect(503, "cannot be read", sides));
        expectRaw("400", path + "west=-122.3398765%zz&east=-122.2398765%zz&south=47.6123456%zz&north=47.7123456%zz");

        assertThat(output).contains("The data could not be read", "st_x");
        assertThat(output).doesNotContain("6123456").doesNotContain("3398765")
                .doesNotContain("7123456").doesNotContain("2398765");
    }

    private void expect(int status, String text, String address) {
        expect("GET", status, text, address);
    }

    private void expect(String method, int status, String text, String address) {
        try {
            HttpResponse<String> response = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + address))
                            .method(method, HttpRequest.BodyPublishers.noBody())
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(status);
            assertThat(response.body()).contains(text).doesNotContain("6123456").doesNotContain("3398765")
                    .doesNotContain("7123456").doesNotContain("2398765");
        } catch (IOException | InterruptedException e) {
            throw new AssertionError(e);
        }
    }

    private void expectRaw(String status, String address) throws IOException {
        expectRaw("GET", status, address);
    }

    private void expectRaw(String method, String status, String address) throws IOException {
        try (var socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write((method + " " + address + " HTTP/1.1\r\nHost: localhost\r\n"
                    + "Connection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(response).startsWith("HTTP/1.1 " + status)
                    .doesNotContain("6123456").doesNotContain("3398765")
                    .doesNotContain("7123456").doesNotContain("2398765");
        }
    }
}
