package com.curiosityengine.pipeline.music;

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

class MusicBrainzClientTest {

    // Invented IDs.
    private static final String MBID = "11111111-2222-3333-4444-555555555555";
    private static final String OTHER_MBID = "66666666-7777-8888-9999-aaaaaaaaaaaa";
    private static final String PLACE = "/ws/2/place/" + MBID;
    private static final String RELEASE = "/ws/2/release/" + MBID;
    private static final String BODY = "{\"name\":\"Invented\",\"id\":\"" + MBID + "\"}";

    private final FakeWikidataServer server = new FakeWikidataServer();
    private final MusicBrainzClient client = new MusicBrainzClient(
            new MusicBrainzProperties(server.uri("/ws/2"), 0, 5),
            new HttpProperties("TestAgent/1.0 (test)", 0, 3),
            JsonMapper.builder().build());

    @AfterEach
    void stop() {
        server.close();
    }

    @Test
    void venueRequestAsksForArtistCreditsAndNoTags() {
        server.on(PLACE, r -> Response.ok(BODY));

        assertThat(client.venue(MBID)).hasValueSatisfying(fetched -> {
            assertThat(fetched.key()).isEqualTo(MBID);
            assertThat(fetched.json()).isEqualTo(BODY); // as received
            assertThat(fetched.sourceUrl()).startsWith(server.uri(PLACE).toString());
            assertThat(fetched.fetchedAt()).isNotNull();
        });
        assertThat(server.requestsTo(PLACE)).singleElement().satisfies(request -> {
            assertThat(request.rawQuery())
                    .isEqualTo("fmt=json&inc=recording-rels+release-rels+event-rels+artist-credits");
            assertThat(request.userAgent()).isEqualTo("TestAgent/1.0 (test)");
        });
    }

    @Test
    void releaseRequestAsksForArtistCreditsRecordingsAndPlaces() {
        server.on(RELEASE, r -> Response.ok(BODY));

        assertThat(client.release(MBID)).map(FetchedJson::json).contains(BODY);
        assertThat(server.requestsTo(RELEASE).getFirst().rawQuery())
                .isEqualTo("fmt=json&inc=artist-credits+recordings+place-rels");
    }

    @Test
    void missingVenueIsEmpty() {
        server.on(PLACE, r -> Response.status(404));
        server.on(RELEASE, r -> Response.status(404));

        assertThat(client.venue(MBID)).isEmpty();
        assertThat(client.release(MBID)).isEmpty();
        assertThat(server.requests()).hasSize(2); // a 404 is not retried
    }

    @Test
    void keepsTryingFiveTimes() {
        AtomicInteger calls = new AtomicInteger();
        server.on(PLACE, r -> calls.incrementAndGet() < 5 ? Response.status(503) : Response.ok(BODY));
        server.on(RELEASE, r -> Response.status(503));

        assertThat(client.venue(MBID)).isPresent();
        assertThat(server.requestsTo(PLACE)).hasSize(5);
        assertThatThrownBy(() -> client.release(MBID))
                .isInstanceOfSatisfying(UpstreamException.class, e -> assertThat(e.status()).isEqualTo(503));
        assertThat(server.requestsTo(RELEASE)).hasSize(5);
    }

    @Test
    void mergedIdIsKeptUnderTheRequestedId() {
        String merged = "{\"id\":\"" + OTHER_MBID + "\"}";
        server.on(PLACE, r -> Response.ok(merged));

        assertThat(client.venue(MBID)).hasValueSatisfying(fetched -> {
            assertThat(fetched.key()).isEqualTo(MBID);
            assertThat(fetched.json()).isEqualTo(merged);
        });
    }

    @Test
    void answerThatIsNotARecordFails() {
        for (String body : List.of("<html>maintenance</html>", "{\"error\":\"Invented\"}", "[{\"id\":\"x\"}]", "")) {
            server.on(PLACE, r -> Response.ok(body));

            assertThatThrownBy(() -> client.venue(MBID))
                    .as("body '%s'", body)
                    .isInstanceOfSatisfying(UpstreamException.class, e -> assertThat(e.status()).isEqualTo(200));
        }
    }

    @Test
    void idThatIsNotALowercaseUuidIsNeverSent() {
        for (String mbid : List.of("../artist", MBID + "?inc=tags", OTHER_MBID.toUpperCase(), "")) {
            assertThatThrownBy(() -> client.venue(mbid)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> client.release(mbid)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(server.requests()).isEmpty();
    }
}
