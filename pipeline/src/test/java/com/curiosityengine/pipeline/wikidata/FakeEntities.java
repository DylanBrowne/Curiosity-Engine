package com.curiosityengine.pipeline.wikidata;

import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Canned Wikidata entity JSON and a wbgetentities-style response, shared by the ingest tests. */
public final class FakeEntities {

    private FakeEntities() {}

    /** A place at (10.5, 10.5); {@code link} is an optional property and target pair. */
    public static String place(String qid, long revision, String... link) {
        String claims = "\"P625\":[{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"P625\",\"datavalue\":{\"value\":"
                + "{\"latitude\":10.5,\"longitude\":10.5,\"globe\":\"http://www.wikidata.org/entity/Q2\"},"
                + "\"type\":\"globecoordinate\"}},\"rank\":\"normal\"}]";
        if (link.length == 2) {
            claims += ",\"" + link[0] + "\":[{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"" + link[0]
                    + "\",\"datavalue\":{\"value\":{\"entity-type\":\"item\",\"id\":\"" + link[1]
                    + "\"},\"type\":\"wikibase-entityid\"}},\"rank\":\"normal\"}]";
        }
        return "{\"type\":\"item\",\"lastrevid\":" + revision + ",\"id\":\"" + qid + "\",\"labels\":{\"en\":"
                + "{\"language\":\"en\",\"value\":\"Place " + qid + "\"}},\"descriptions\":{},\"claims\":{" + claims
                + "},\"sitelinks\":{}}";
    }

    public static String topic(String qid, String label, long revision) {
        return "{\"type\":\"item\",\"lastrevid\":" + revision + ",\"id\":\"" + qid + "\",\"labels\":{\"en\":"
                + "{\"language\":\"en\",\"value\":\"" + label + "\"}},\"descriptions\":{},\"claims\":{},\"sitelinks\":{}}";
    }

    /** Mimics wbgetentities: known QIDs return their entity, unknown ones come back as "missing". */
    public static String entitiesResponse(String ids, Map<String, String> entities) {
        Set<String> requested = Arrays.stream(ids.split("\\|")).collect(Collectors.toSet());
        String body = requested.stream()
                .map(q -> "\"" + q + "\":" + entities.getOrDefault(q, "{\"id\":\"" + q + "\",\"missing\":\"\"}"))
                .collect(Collectors.joining(","));
        return "{\"entities\":{" + body + "},\"success\":1}";
    }
}
