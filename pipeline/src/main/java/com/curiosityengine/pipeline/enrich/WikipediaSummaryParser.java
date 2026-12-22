package com.curiosityengine.pipeline.enrich;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns one raw Wikipedia page element (an entry of {@code query.pages}) into a {@link WikipediaSummary}.
 * Pure: no I/O.
 *
 * <p>Rules, in order:
 * <ol>
 *   <li>Page {@code missing} or {@code invalid}: {@code wikipedia: page missing}.
 *   <li>{@code pageprops.wikibase_item} differs from the expected QID (including absent): a stale or
 *       wrong sitelink, {@code wikipedia: sitelink mismatch}.
 *   <li>Extract absent or blank: {@code wikipedia: empty extract}.
 * </ol>
 * The source URL is {@code https://en.wikipedia.org/wiki/} plus the title, spaces as {@code _},
 * percent-encoded as UTF-8. The license is always CC-BY-SA-4.0.
 */
@Component
public class WikipediaSummaryParser {

    static final String LICENSE = "CC-BY-SA-4.0";
    private static final String ARTICLE_BASE = "https://en.wikipedia.org/wiki/";

    private final ObjectMapper mapper;

    public WikipediaSummaryParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public EnrichParse<WikipediaSummary> parse(String pageJson, String expectedQid) {
        JsonNode page = mapper.readTree(pageJson);
        if (page.path("missing").asBoolean(false) || page.has("invalid") || !page.has("pageid")) {
            return new EnrichParse.Rejected<>("wikipedia: page missing");
        }
        if (!expectedQid.equals(page.path("pageprops").path("wikibase_item").asString(null))) {
            return new EnrichParse.Rejected<>("wikipedia: sitelink mismatch");
        }
        String extract = page.path("extract").asString("");
        if (extract.isBlank()) {
            return new EnrichParse.Rejected<>("wikipedia: empty extract");
        }
        String title = page.path("title").asString();
        return new EnrichParse.Parsed<>(new WikipediaSummary(
                title,
                page.path("pageid").asLong(),
                page.path("lastrevid").asLong(),
                extract.strip(),
                sourceUrl(title),
                LICENSE));
    }

    static String sourceUrl(String title) {
        return ARTICLE_BASE + URLEncoder.encode(title.replace(' ', '_'), StandardCharsets.UTF_8);
    }
}
