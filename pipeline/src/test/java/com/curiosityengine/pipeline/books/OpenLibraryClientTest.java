package com.curiosityengine.pipeline.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.raw.FetchedJson;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.HttpProperties;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OpenLibraryClientTest {

    private static final String BODY = "{\"numFound\":0,\"docs\":[]}";
    private static final String FIELDS = "key,title,author_name,author_key,first_publish_year,edition_count";

    private final FakeWikidataServer server = new FakeWikidataServer();
    private final OpenLibraryClient client = new OpenLibraryClient(
            new OpenLibraryProperties(server.uri(""), 0, 3),
            new HttpProperties("TestAgent/1.0 (test)", 0, 1),
            JsonMapper.builder().build());

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void placeSubjectFromLabel() {
        assertThat(OpenLibraryClient.placeSubject("Port Townsend", "(wash.)"))
                .isEqualTo("place:port_townsend_(wash.)");
        assertThat(OpenLibraryClient.placeSubject("SeaTac", "(wash.)")).isEqualTo("place:seatac_(wash.)");
        assertThat(OpenLibraryClient.placeSubject("Coeur d'Alene", "(Idaho)"))
                .isEqualTo("place:coeur_d'alene_(idaho)");
    }

    @Test
    void subjectRequestAsksForFiftyWorks() {
        server.on("/search.json", r -> Response.ok(BODY));

        FetchedJson fetched = client.subject("place:port_townsend_(wash.)");

        assertThat(fetched.key()).isEqualTo("subject:place:port_townsend_(wash.)");
        assertThat(fetched.json()).isEqualTo(BODY); // as received
        assertThat(fetched.sourceUrl()).startsWith(server.uri("/search.json?q=").toString());
        assertThat(fetched.fetchedAt()).isNotNull();
        assertThat(server.requests()).singleElement().satisfies(request -> {
            assertThat(request.query()).isEqualTo(Map.of("q", "place_key:\"port_townsend_(wash.)\"",
                    "fields", FIELDS, "sort", "editions", "limit", "50"));
            assertThat(request.userAgent()).isEqualTo("TestAgent/1.0 (test)");
        });
    }

    @Test
    void requestIsEncoded() {
        server.on("/search.json", r -> Response.ok(BODY));

        FetchedJson fetched = client.subject("place:o'brien \"a\" & b=c #1 \\");

        assertThat(fetched.key()).isEqualTo("subject:place:o'brien \"a\" & b=c #1 \\");
        assertThat(fetched.sourceUrl()).isEqualTo(server.uri("/search.json?q="
                + "place_key%3A%22o%27brien%20%5C%22a%5C%22%20%26%20b%3Dc%20%231%20%5C%5C%22"
                + "&fields=" + FIELDS + "&sort=editions&limit=50").toString());
        // Quotes and the backslash are escaped, so the whole name stays inside the quoted value.
        assertThat(server.requests()).singleElement().satisfies(request -> assertThat(request.query())
                .isEqualTo(Map.of("q", "place_key:\"o'brien \\\"a\\\" & b=c #1 \\\\\"",
                        "fields", FIELDS, "sort", "editions", "limit", "50")));
    }

    @Test
    void keyThatIsNotAPlaceSubjectIsNeverSent() {
        for (String key : List.of("", "place:", "place:  ", "tacoma", "person:x", "PLACE:x")) {
            assertThatThrownBy(() -> client.subject(key)).as(key).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void authorRequestAsksForTheMostPrintedWorks() {
        server.on("/search.json", r -> Response.ok(BODY));

        FetchedJson fetched = client.author("OL26459A");

        assertThat(fetched.key()).isEqualTo("author:OL26459A");
        assertThat(fetched.json()).isEqualTo(BODY);
        assertThat(server.requests()).singleElement().satisfies(request -> assertThat(request.rawQuery())
                .isEqualTo("q=author_key:OL26459A"
                        + "&fields=key,title,author_name,author_key,first_publish_year,edition_count"
                        + "&sort=editions&limit=10"));
    }

    @Test
    void idThatIsNotAnAuthorIdIsNeverSent() {
        for (String id : List.of("OL1W", "OL1A&fields=description", "ol1a", "OLA", "")) {
            assertThatThrownBy(() -> client.author(id)).as(id).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(server.requests()).isEmpty();
    }

    @Test
    void answerThatIsNotTheExpectedRecordFails() {
        for (String body : List.of("<html>maintenance</html>", "{\"error\":\"Invented\"}", "{\"docs\":{}}",
                "{\"works\":[]}", "[]", "")) {
            server.on("/search.json", r -> Response.ok(body));

            assertThatThrownBy(() -> client.subject("place:x"))
                    .as("body '%s'", body)
                    .isInstanceOfSatisfying(UpstreamException.class, e -> assertThat(e.status()).isEqualTo(200));
            assertThatThrownBy(() -> client.author("OL1A"))
                    .as("body '%s'", body)
                    .isInstanceOfSatisfying(UpstreamException.class, e -> assertThat(e.status()).isEqualTo(200));
        }
    }

    @Test
    void keepsTryingThreeTimes() {
        AtomicInteger calls = new AtomicInteger();
        server.on("/search.json", r -> calls.incrementAndGet() < 3 ? Response.status(503) : Response.ok(BODY));

        assertThat(client.author("OL1A").json()).isEqualTo(BODY);
        assertThat(server.requests()).hasSize(3);
    }
}
