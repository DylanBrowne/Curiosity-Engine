package com.curiosityengine.pipeline.staging;

import static com.curiosityengine.pipeline.staging.WikidataJson.bestStringValue;
import static com.curiosityengine.pipeline.staging.WikidataJson.externalIds;
import static com.curiosityengine.pipeline.staging.WikidataJson.itemIds;
import static com.curiosityengine.pipeline.staging.WikidataJson.pickByLanguage;
import static com.curiosityengine.pipeline.staging.WikidataJson.textOrNull;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns raw Wikidata entity JSON into a {@link StagedTopic}. No I/O apart from logging.
 *
 * <p>Label, description, types (P31), English Wikipedia title and image (P18) follow the same rules as
 * {@link WikidataPlaceParser}; no coordinates are needed. No label: rejected.
 *
 * <p>External ID: Open Library (P648), an author, work or edition key such as "OL23919A". Same rank
 * rule; other values are skipped with a warning.
 */
@Component
public class WikidataTopicParser {

    private static final Map<String, Pattern> EXTERNAL_IDS = Map.of("P648", Pattern.compile("OL[1-9][0-9]*[AMW]"));

    private final ObjectMapper mapper;

    public WikidataTopicParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public TopicParseResult parse(String entityJson) {
        JsonNode entity = mapper.readTree(entityJson);
        String qid = entity.path("id").asString();

        Optional<JsonNode> label = pickByLanguage(entity.path("labels"));
        if (label.isEmpty()) {
            return new TopicParseResult.Rejected(qid, "no label");
        }
        return new TopicParseResult.Parsed(new StagedTopic(
                qid,
                label.get().path("value").asString(),
                label.get().path("language").asString(),
                pickByLanguage(entity.path("descriptions")).map(d -> d.path("value").asString()).orElse(null),
                itemIds(entity.path("claims").path("P31")),
                textOrNull(entity.path("sitelinks").path("enwiki").path("title")),
                bestStringValue(entity.path("claims").path("P18")),
                externalIds(qid, entity.path("claims"), EXTERNAL_IDS),
                entity.path("sitelinks").size())); // an empty array, not an object, if there are no pages
    }
}
