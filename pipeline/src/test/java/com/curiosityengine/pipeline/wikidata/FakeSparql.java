package com.curiosityengine.pipeline.wikidata;

import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Canned SPARQL answers for {@link FakeWikidataServer} tests. The client sends two kinds of query to
 * the same endpoint: the per-tile discovery query and the {@code VALUES} revision query for
 * neighbors. {@link #handler} tells them apart so tests need not repeat that branching.
 */
public final class FakeSparql {

    private static final Pattern WD_QID = Pattern.compile("wd:(Q\\d+)");

    private FakeSparql() {}

    /** Serves {@code tileBody} for tile queries and no revisions for revision queries. */
    public static Function<Request, Response> handler(Supplier<String> tileBody) {
        return handler(tileBody, Map::of);
    }

    /**
     * Serves {@code tileBody} for tile queries. For revision queries it answers with the revisions
     * from {@code neighborRevisions} for the QIDs the query asked about; others are left out.
     */
    public static Function<Request, Response> handler(Supplier<String> tileBody,
            Supplier<Map<String, Long>> neighborRevisions) {
        return request -> {
            String query = request.query().get("query");
            if (query.contains("VALUES")) {
                Matcher m = WD_QID.matcher(query);
                Map<String, Long> known = neighborRevisions.get();
                List<String> asked = m.results().map(r -> r.group(1)).filter(known::containsKey).toList();
                return Response.ok(bindings(asked, known));
            }
            return Response.ok(tileBody.get());
        };
    }

    /** A SPARQL JSON answer; QIDs missing from {@code revisions} come back without a {@code rev} binding. */
    public static String bindings(List<String> qids, Map<String, Long> revisions) {
        String rows = qids.stream()
                .map(q -> "{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/" + q + "\"}"
                        + (revisions.containsKey(q)
                                ? ",\"rev\":{\"type\":\"literal\","
                                        + "\"datatype\":\"http://www.w3.org/2001/XMLSchema#integer\","
                                        + "\"value\":\"" + revisions.get(q) + "\"}"
                                : "")
                        + "}")
                .collect(Collectors.joining(","));
        return "{\"head\":{\"vars\":[\"item\",\"rev\"]},\"results\":{\"bindings\":[" + rows + "]}}";
    }

    /** One row of the answer to an artist query; {@code died} can be null. */
    public static String artistRow(String qid, String mbid, String sitelinks, String died) {
        String diedBinding = died == null ? "" : ",\"died\":{\"type\":\"literal\",\"value\":\"" + died + "\"}";
        return "{\"item\":{\"type\":\"uri\",\"value\":\"http://www.wikidata.org/entity/" + qid + "\"},"
                + "\"mbid\":{\"type\":\"literal\",\"value\":\"" + mbid + "\"},"
                + "\"sitelinks\":{\"type\":\"literal\",\"value\":\"" + sitelinks + "\"}" + diedBinding + "}";
    }

    /** The answer to an artist query. */
    public static String artistRows(String... rows) {
        return "{\"head\":{\"vars\":[\"item\",\"mbid\",\"sitelinks\",\"died\"]},\"results\":{\"bindings\":["
                + String.join(",", rows) + "]}}";
    }
}
