package com.curiosityengine.pipeline.music;

import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * An in-memory MusicBrainz, served on a {@link FakeWikidataServer}. Its records have the shape of the recorded
 * fixtures under {@code resources/musicbrainz/}, with only the fields we read. Tests script it through
 * {@link #venues}, {@link #releases} and {@link #down}, and call {@link #reset()} before each test.
 *
 * <p>Like the real service, it returns the same record with its fields in another order each time.
 */
final class FakeMusicBrainz {

    static final String API = "/ws/2";
    static final String OPEN = "{\"begin\":null,\"end\":null,\"ended\":false}";
    static final String CLOSED_WITHOUT_A_DATE = "{\"begin\":null,\"end\":null,\"ended\":true}";
    private static final ObjectMapper JSON = JsonMapper.builder().build();

    /** Records by ID. One that is not in here answers 404. */
    final Map<String, String> venues = new ConcurrentHashMap<>();
    final Map<String, String> releases = new ConcurrentHashMap<>();
    /** IDs of venues and releases that answer 503. */
    final Set<String> down = ConcurrentHashMap.newKeySet();

    private final FakeWikidataServer server;
    private final Map<String, Integer> timesServed = new ConcurrentHashMap<>();

    FakeMusicBrainz(FakeWikidataServer server) {
        this.server = server;
    }

    /** Clears all scripted content and (re)registers both handlers. */
    void reset() {
        venues.clear();
        releases.clear();
        down.clear();
        timesServed.clear();
        server.on(API + "/place/", request -> answer(request, venues));
        server.on(API + "/release/", request -> answer(request, releases));
    }

    private Response answer(Request request, Map<String, String> records) {
        String mbid = request.path().substring(request.path().lastIndexOf('/') + 1);
        if (down.contains(mbid)) {
            return Response.status(503);
        }
        String record = records.get(mbid);
        if (record == null) {
            return Response.status(404);
        }
        boolean everyOtherTime = timesServed.merge(mbid, 1, Integer::sum) % 2 == 0;
        return Response.ok(everyOtherTime ? withFieldsReversed(JSON.readTree(record)).toString() : record);
    }

    private static JsonNode withFieldsReversed(JsonNode node) {
        if (node.isArray()) {
            ArrayNode copy = JSON.createArrayNode();
            node.forEach(element -> copy.add(withFieldsReversed(element)));
            return copy;
        }
        if (!node.isObject()) {
            return node;
        }
        ObjectNode copy = JSON.createObjectNode();
        List<Map.Entry<String, JsonNode>> fields = new ArrayList<>(node.properties());
        fields.reversed().forEach(field -> copy.set(field.getKey(), withFieldsReversed(field.getValue())));
        return copy;
    }

    // --- records ---------------------------------------------------------------------------------

    static String closed(String endedOn) {
        return "{\"begin\":null,\"end\":\"" + endedOn + "\",\"ended\":true}";
    }

    /** @param lifeSpan {@link #OPEN}, {@link #CLOSED_WITHOUT_A_DATE} or {@link #closed} */
    static String venue(String mbid, String lifeSpan, String... relations) {
        return "{\"id\":\"%s\",\"name\":\"Invented Venue\",\"life-span\":%s,\"relations\":[%s]}"
                .formatted(mbid, lifeSpan, String.join(",", relations));
    }

    /** What a venue says about a recording made there on one date. */
    static String recording(String date, String artistMbid, String artistName) {
        return recordedAt(date, "\"recording\":{\"title\":\"Invented Song\",\"artist-credit\":%s}"
                .formatted(credit(artistMbid, artistName)));
    }

    /** What a venue says about a release recorded there on one date. */
    static String releaseLink(String date, String releaseMbid, String title) {
        return recordedAt(date, "\"release\":{\"id\":\"%s\",\"title\":\"%s\"}".formatted(releaseMbid, title));
    }

    static String event(String date, String eventMbid, String name) {
        return ("{\"type\":\"held at\",\"attributes\":[],\"begin\":null,\"end\":null,\"event\":{\"id\":\"%s\","
                + "\"name\":\"%s\",\"cancelled\":false,"
                + "\"life-span\":{\"begin\":\"%s\",\"end\":\"%s\",\"ended\":true}}}")
                .formatted(eventMbid, name, date, date);
    }

    /** An official release whose one recording is by the artist it is credited to. */
    static String release(String mbid, String title, String artistMbid, String artistName) {
        String credit = credit(artistMbid, artistName);
        return ("{\"id\":\"%s\",\"title\":\"%s\",\"status\":\"Official\",\"artist-credit\":%s,\"relations\":[],"
                + "\"media\":[{\"tracks\":[{\"title\":\"Invented Song\",\"recording\":{\"artist-credit\":%s}}]}]}")
                .formatted(mbid, title, credit, credit);
    }

    private static String recordedAt(String date, String target) {
        return "{\"type\":\"recorded at\",\"attributes\":[],\"begin\":\"%s\",\"end\":\"%s\",%s}"
                .formatted(date, date, target);
    }

    private static String credit(String artistMbid, String artistName) {
        return "[{\"name\":\"%s\",\"joinphrase\":\"\",\"artist\":{\"id\":\"%s\",\"name\":\"%s\"}}]"
                .formatted(artistName, artistMbid, artistName);
    }
}
