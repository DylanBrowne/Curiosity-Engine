package com.curiosityengine.pipeline.staging;

import static org.assertj.core.api.Assertions.assertThat;

import com.curiosityengine.pipeline.staging.TopicParseResult.Parsed;
import com.curiosityengine.pipeline.staging.TopicParseResult.Rejected;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class WikidataTopicParserTest {

    private final WikidataTopicParser parser = new WikidataTopicParser(JsonMapper.builder().build());

    @Test
    void parsesTopicWithoutCoordinates() {
        String json = """
                {"type":"item","id":"Q6256301",
                 "labels":{"en":{"language":"en","value":"John Graham Jr."}},
                 "descriptions":{"en":{"language":"en","value":"American architect"}},
                 "claims":{"P31":[{"mainsnak":{"snaktype":"value","property":"P31",
                     "datavalue":{"value":{"entity-type":"item","id":"Q5"},
                     "type":"wikibase-entityid"}},"rank":"normal"}]},
                 "sitelinks":{"enwiki":{"site":"enwiki","title":"John Graham Jr."}}}""";

        StagedTopic topic = ((Parsed) parser.parse(json)).topic();

        assertThat(topic).isEqualTo(new StagedTopic("Q6256301", "John Graham Jr.", "en", "American architect",
                java.util.List.of("Q5"), "John Graham Jr.", null, java.util.List.of(), 1));
    }

    @Test
    void imageFileFromPreferredP18() {
        StagedTopic topic = parseWithP18(file("normal", "Old.jpg") + "," + file("preferred", "New photo.jpg"));

        assertThat(topic.imageFile()).isEqualTo("New photo.jpg");
    }

    @Test
    void imageFileNullWhenAbsentOrDeprecated() {
        assertThat(parseWithP18("").imageFile()).isNull();
        assertThat(parseWithP18(file("deprecated", "Bad.jpg")).imageFile()).isNull();
    }

    private StagedTopic parseWithP18(String statements) {
        String claims = statements.isEmpty() ? "" : "\"P18\":[" + statements + "]";
        String json = """
                {"type":"item","id":"Q7","labels":{"en":{"language":"en","value":"Topic"}},
                 "descriptions":{},"claims":{%s},"sitelinks":{}}""".formatted(claims);
        return ((Parsed) parser.parse(json)).topic();
    }

    private static String file(String rank, String name) {
        return """
                {"mainsnak":{"snaktype":"value","property":"P18","datavalue":{"value":"%s","type":"string"}},
                    "rank":"%s"}"""
                .formatted(name, rank);
    }

    @Test
    void topicOpenLibraryId() {
        String json = """
                {"type":"item","id":"Q8","labels":{"en":{"language":"en","value":"Author"}},"descriptions":{},
                 "claims":{"P648":[%s,%s]},"sitelinks":{}}""".formatted(openLibrary("OL23919A"), openLibrary("OL0X"));

        assertThat(((Parsed) parser.parse(json)).topic().externalIds())
                .containsExactly(new ExternalId("P648", "OL23919A"));
    }

    private static String openLibrary(String id) {
        return """
                {"mainsnak":{"snaktype":"value","property":"P648","datavalue":{"value":"%s","type":"string"}},
                    "rank":"normal"}"""
                .formatted(id);
    }

    @Test
    void countsSitelinks() {
        String json = """
                {"type":"item","id":"Q9","labels":{"en":{"language":"en","value":"Band"}},"descriptions":{},
                 "claims":{},"sitelinks":{"enwiki":{"site":"enwiki","title":"Band"},
                    "dewiki":{"site":"dewiki","title":"Band"},"frwiki":{"site":"frwiki","title":"Band"}}}""";

        assertThat(((Parsed) parser.parse(json)).topic().sitelinks()).isEqualTo(3);
    }

    /** Wikidata writes an empty object as an empty array. */
    @Test
    void itemWithoutPagesHasNone() {
        String json = """
                {"type":"item","id":"Q10","labels":{"en":{"language":"en","value":"Nobody"}},"descriptions":{},
                 "claims":{},"sitelinks":[]}""";

        assertThat(((Parsed) parser.parse(json)).topic().sitelinks()).isZero();
    }

    @Test
    void rejectsTopicWithoutLabel() {
        String json = """
                {"type":"item","id":"Q1","labels":{},"descriptions":{},"claims":{},"sitelinks":{}}""";

        assertThat(parser.parse(json)).isEqualTo(new Rejected("Q1", "no label"));
    }

    @Test
    void fallsBackToAnyLabel() {
        String json = """
                {"type":"item","id":"Q2","labels":{"fr":{"language":"fr","value":"Tour"},
                    "de":{"language":"de","value":"Turm"}},
                 "descriptions":{},"claims":{},"sitelinks":{}}""";

        StagedTopic topic = ((Parsed) parser.parse(json)).topic();

        assertThat(topic.label()).isEqualTo("Turm");
        assertThat(topic.labelLang()).isEqualTo("de");
        assertThat(topic.description()).isNull();
        assertThat(topic.wikipediaEnTitle()).isNull();
        assertThat(topic.instanceOf()).isEmpty();
    }

    @Test
    void preservesNonAsciiLabels() {
        String json = """
                {"type":"item","id":"Q3","labels":{"en":{"language":"en","value":"dᶻidᶻəlal̓ič"}},
                 "descriptions":{},"claims":{},"sitelinks":{}}""";

        assertThat(((Parsed) parser.parse(json)).topic().label()).isEqualTo("dᶻidᶻəlal̓ič");
    }
}
