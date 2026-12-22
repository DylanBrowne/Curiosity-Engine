package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class WikipediaSummaryParserTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final WikipediaSummaryParser parser = new WikipediaSummaryParser(mapper);

    private ObjectNode spaceNeedle() throws Exception {
        JsonNode response = mapper.readTree(Files.readString(Path.of("src/test/resources/mediawiki/wikipedia-extracts.json")));
        return (ObjectNode) response.path("query").path("pages").get(0).deepCopy();
    }

    @Test
    void parsesSpaceNeedle() throws Exception {
        var result = parser.parse(spaceNeedle().toString(), "Q5317");

        var summary = ((EnrichParse.Parsed<WikipediaSummary>) result).value();
        assertThat(summary.title()).isEqualTo("Space Needle");
        assertThat(summary.pageId()).isEqualTo(242937L);
        assertThat(summary.revisionId()).isEqualTo(1391502860L);
        assertThat(summary.extract()).startsWith("The Space Needle");
        assertThat(summary.sourceUrl()).isEqualTo("https://en.wikipedia.org/wiki/Space_Needle");
        assertThat(summary.license()).isEqualTo("CC-BY-SA-4.0");
    }

    @Test
    void nullExpectedQidIsAProgrammingError() throws Exception {
        String page = spaceNeedle().toString();
        assertThatThrownBy(() -> parser.parse(page, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("expectedQid");
    }

    @Test
    void missingPageRejected() {
        var result = parser.parse("{\"title\":\"Nope\",\"missing\":true}", "Q1");
        assertThat(result).isEqualTo(new EnrichParse.Rejected<WikipediaSummary>("wikipedia: page missing"));
    }

    @Test
    void invalidPageRejected() {
        var result = parser.parse("{\"title\":\"|\",\"invalidreason\":\"bad\",\"invalid\":true}", "Q1");
        assertThat(result).isEqualTo(new EnrichParse.Rejected<WikipediaSummary>("wikipedia: page missing"));
    }

    @Test
    void sitelinkMismatchRejected() throws Exception {
        ObjectNode page = spaceNeedle();
        ((ObjectNode) page.path("pageprops")).put("wikibase_item", "Q1");

        assertThat(parser.parse(page.toString(), "Q5317"))
                .isEqualTo(new EnrichParse.Rejected<WikipediaSummary>("wikipedia: sitelink mismatch"));
    }

    @Test
    void absentWikibaseItemIsMismatch() throws Exception {
        ObjectNode page = spaceNeedle();
        page.remove("pageprops");

        assertThat(parser.parse(page.toString(), "Q5317"))
                .isEqualTo(new EnrichParse.Rejected<WikipediaSummary>("wikipedia: sitelink mismatch"));
    }

    @Test
    void blankExtractRejected() throws Exception {
        ObjectNode page = spaceNeedle();
        page.put("extract", "  \n ");

        assertThat(parser.parse(page.toString(), "Q5317"))
                .isEqualTo(new EnrichParse.Rejected<WikipediaSummary>("wikipedia: empty extract"));
    }

    @Test
    void sourceUrlEncodesTitle() throws Exception {
        ObjectNode page = spaceNeedle();
        page.put("title", "Children’s Museum");

        var summary = ((EnrichParse.Parsed<WikipediaSummary>) parser.parse(page.toString(), "Q5317")).value();
        assertThat(summary.sourceUrl()).isEqualTo("https://en.wikipedia.org/wiki/Children%E2%80%99s_Museum");
    }

    @Test
    void sourceUrlKeepsSlashAndPathCharsLiteral() {
        assertThat(WikipediaSummaryParser.sourceUrl("AC/DC")).isEqualTo("https://en.wikipedia.org/wiki/AC/DC");
        assertThat(WikipediaSummaryParser.sourceUrl("Pike Place Market (Seattle)"))
                .isEqualTo("https://en.wikipedia.org/wiki/Pike_Place_Market_(Seattle)");
    }

    @Test
    void sourceUrlEncodesReservedChars() {
        assertThat(WikipediaSummaryParser.sourceUrl("Who? 100% #1"))
                .isEqualTo("https://en.wikipedia.org/wiki/Who%3F_100%25_%231");
    }
}
