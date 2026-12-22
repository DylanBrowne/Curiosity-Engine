package com.curiosityengine.pipeline.enrich;

import com.curiosityengine.pipeline.wikidata.FakeWikidataServer;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Request;
import com.curiosityengine.pipeline.wikidata.FakeWikidataServer.Response;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * An in-memory English Wikipedia and Commons, served on a {@link FakeWikidataServer} in the
 * response shape of the recorded fixtures under {@code resources/mediawiki/}. Tests script it
 * through {@link #articles}, {@link #files}, {@link #down} and {@link #vanished}, and call
 * {@link #reset()} before each test.
 */
final class FakeMediaWiki {

    static final String WIKIPEDIA = "/wikipedia/api.php";
    static final String COMMONS = "/commons/api.php";

    /** A Wikipedia article as the fake serves it. */
    record Article(long pageId, long revision, String qid, String extract) {}

    private static final ObjectMapper JSON = JsonMapper.builder().build();

    final Map<String, Article> articles = new ConcurrentHashMap<>();
    /** Commons files by name, valued by their License code. Absent means missing. */
    final Map<String, String> files = new ConcurrentHashMap<>();
    /** Both APIs answer 503 while set. */
    final AtomicBoolean down = new AtomicBoolean();
    /** Titles the revision check still finds but the extracts response leaves out (deleted in between). */
    final Set<String> vanished = ConcurrentHashMap.newKeySet();

    private final FakeWikidataServer server;

    FakeMediaWiki(FakeWikidataServer server) {
        this.server = server;
    }

    /** Clears all scripted content and (re)registers both handlers. */
    void reset() {
        articles.clear();
        files.clear();
        vanished.clear();
        down.set(false);
        server.on(WIKIPEDIA, this::wikipedia);
        server.on(COMMONS, this::commons);
    }

    private Response wikipedia(Request request) {
        if (down.get()) {
            return Response.status(503);
        }
        boolean extracts = request.query().get("prop").startsWith("extracts");
        ObjectNode root = JSON.createObjectNode().put("batchcomplete", true);
        ArrayNode pages = root.putObject("query").putArray("pages");
        for (String title : request.query().get("titles").split("\\|")) {
            if (extracts && vanished.contains(title)) {
                continue;
            }
            Article article = articles.get(title);
            ObjectNode page = pages.addObject();
            if (article == null) {
                page.put("ns", 0).put("title", title).put("missing", true);
                continue;
            }
            page.put("pageid", article.pageId()).put("ns", 0).put("title", title);
            page.put("lastrevid", article.revision());
            if (extracts) {
                page.put("extract", article.extract());
                page.putObject("pageprops").put("wikibase_item", article.qid());
            }
        }
        return Response.ok(JSON.writeValueAsString(root));
    }

    private Response commons(Request request) {
        if (down.get()) {
            return Response.status(503);
        }
        ObjectNode root = JSON.createObjectNode().put("batchcomplete", true);
        ArrayNode pages = root.putObject("query").putArray("pages");
        for (String title : request.query().get("titles").split("\\|")) {
            String name = title.substring("File:".length());
            String license = files.get(name);
            ObjectNode page = pages.addObject().put("ns", 6).put("title", title);
            if (license == null) {
                page.put("missing", true);
                continue;
            }
            String path = name.replace(' ', '_');
            ObjectNode info = page.putArray("imageinfo").addObject()
                    .put("thumburl", "https://upload.example/thumb/" + path)
                    .put("url", "https://upload.example/" + path)
                    .put("descriptionurl", "https://commons.example/wiki/File:" + path);
            ObjectNode meta = info.putObject("extmetadata");
            meta.putObject("License").put("value", license);
            meta.putObject("LicenseShortName").put("value", license.toUpperCase());
            meta.putObject("Artist").put("value", "<a href=\"//commons.example/User:A\">A. Photographer</a>");
            meta.putObject("AttributionRequired")
                    .put("value", license.equals("pd") || license.equals("cc0") ? "false" : "true");
            page.put("lastrevid", 1000 + Math.abs(license.hashCode() % 1000));
        }
        return Response.ok(JSON.writeValueAsString(root));
    }
}
