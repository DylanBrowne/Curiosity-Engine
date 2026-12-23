package com.curiosityengine.pipeline.books;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.raw.FetchedJson;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import com.curiosityengine.pipeline.wikidata.HttpProperties;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class OpenLibraryClientTest {

    private static final String SUBJECT_BODY = "{\"work_count\":0,\"works\":[]}";
    private static final String AUTHOR_BODY = "{\"numFound\":0,\"docs\":[]}";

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
        String path = "/subjects/place:port_townsend_(wash.).json";
        server.on(path, r -> Response.ok(SUBJECT_BODY));

        FetchedJson fetched = client.subject("place:port_townsend_(wash.)");

        assertThat(fetched.key()).isEqualTo("subject:place:port_townsend_(wash.)");
        assertThat(fetched.json()).isEqualTo(SUBJECT_BODY); // as received
        assertThat(fetched.sourceUrl()).startsWith(server.uri("/subjects/").toString());
        assertThat(fetched.fetchedAt()).isNotNull();
        assertThat(server.requestsTo(path)).singleElement().satisfies(request -> {
            assertThat(request.rawQuery()).isEqualTo("limit=50");
            assertThat(request.userAgent()).isEqualTo("TestAgent/1.0 (test)");
        });
    }

    @Test
    void requestIsEncoded() {
        server.on("/subjects", r -> Response.ok(SUBJECT_BODY));

        FetchedJson fetched = client.subject("place:a/b?c#d e_(wash.)");

        assertThat(fetched.sourceUrl()).isEqualTo(
                server.uri("/subjects/place%3Aa%2Fb%3Fc%23d%20e_%28wash.%29.json?limit=50").toString());
        assertThat(fetched.key()).isEqualTo("subject:place:a/b?c#d e_(wash.)");
        assertThat(server.requests()).singleElement().satisfies(request -> {
            assertThat(request.path()).isEqualTo("/subjects/place:a/b?c#d e_(wash.).json");
            assertThat(request.rawQuery()).isEqualTo("limit=50");
        });
    }

    @Test
    void authorRequestAsksForTheMostPrintedWorks() {
        server.on("/search.json", r -> Response.ok(AUTHOR_BODY));

        FetchedJson fetched = client.author("OL26459A");

        assertThat(fetched.key()).isEqualTo("author:OL26459A");
        assertThat(fetched.json()).isEqualTo(AUTHOR_BODY);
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
        for (String body : List.of("<html>maintenance</html>", "{\"error\":\"Invented\"}", "{\"works\":{}}", "[]", "")) {
            server.on("/subjects", r -> Response.ok(body));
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
        server.on("/search.json", r -> calls.incrementAndGet() < 3 ? Response.status(503) : Response.ok(AUTHOR_BODY));

        assertThat(client.author("OL1A").json()).isEqualTo(AUTHOR_BODY);
        assertThat(server.requests()).hasSize(3);
    }
}
