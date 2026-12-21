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
                 "claims":{"P31":[{"mainsnak":{"snaktype":"value","property":"P31","datavalue":{"value":{"entity-type":"item","id":"Q5"},"type":"wikibase-entityid"}},"rank":"normal"}]},
                 "sitelinks":{"enwiki":{"site":"enwiki","title":"John Graham Jr."}}}""";

        StagedTopic topic = ((Parsed) parser.parse(json)).topic();

        assertThat(topic).isEqualTo(new StagedTopic("Q6256301", "John Graham Jr.", "en", "American architect",
                java.util.List.of("Q5"), "John Graham Jr."));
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
                {"type":"item","id":"Q2","labels":{"fr":{"language":"fr","value":"Tour"},"de":{"language":"de","value":"Turm"}},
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
