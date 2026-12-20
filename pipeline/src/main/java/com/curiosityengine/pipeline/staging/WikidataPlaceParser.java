package com.curiosityengine.pipeline.staging;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns raw Wikidata entity JSON into a {@link StagedPlace}. Pure: no I/O, so every rule is unit-tested.
 *
 * <p>Rules:
 * <ul>
 *   <li>Label: English, else the language-neutral {@code mul} label, else the first available. None: rejected.
 *   <li>Coordinates (P625): the statement ranked {@code preferred}, else the first {@code normal}
 *       one. {@code deprecated} statements and statements without a concrete value are ignored. None: rejected.
 *   <li>Types (P31), English Wikipedia title, and OSM relation (P402) are optional.
 * </ul>
 */
@Component
public class WikidataPlaceParser {

    private static final List<String> LABEL_PREFERENCE = List.of("en", "mul");

    private final ObjectMapper mapper;

    public WikidataPlaceParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public ParseResult parse(String entityJson) {
        JsonNode entity = mapper.readTree(entityJson);
        String qid = entity.path("id").asString();

        Optional<JsonNode> label = pickByLanguage(entity.path("labels"));
        if (label.isEmpty()) {
            return new ParseResult.Rejected(qid, "no label");
        }
        Optional<JsonNode> coordinate = bestStatement(entity.path("claims").path("P625"));
        if (coordinate.isEmpty()) {
            return new ParseResult.Rejected(qid, "no coordinates");
        }
        JsonNode coord = coordinate.get().path("mainsnak").path("datavalue").path("value");

        return new ParseResult.Parsed(new StagedPlace(
                qid,
                label.get().path("value").asString(),
                label.get().path("language").asString(),
                pickByLanguage(entity.path("descriptions")).map(d -> d.path("value").asString()).orElse(null),
                coord.path("latitude").asDouble(),
                coord.path("longitude").asDouble(),
                itemIds(entity.path("claims").path("P31")),
                textOrNull(entity.path("sitelinks").path("enwiki").path("title")),
                bestStatement(entity.path("claims").path("P402"))
                        .map(s -> s.path("mainsnak").path("datavalue").path("value").asString())
                        .orElse(null)));
    }

    private static Optional<JsonNode> pickByLanguage(JsonNode byLanguage) {
        for (String lang : LABEL_PREFERENCE) {
            JsonNode node = byLanguage.path(lang);
            if (hasValue(node)) {
                return Optional.of(node);
            }
        }
        for (JsonNode node : byLanguage) {
            if (hasValue(node)) {
                return Optional.of(node);
            }
        }
        return Optional.empty();
    }

    private static boolean hasValue(JsonNode labelNode) {
        return labelNode.isObject() && !labelNode.path("value").asString().isBlank();
    }

    /** Preferred-rank statement if any, else the first normal-rank one; only statements with a concrete value. */
    private static Optional<JsonNode> bestStatement(JsonNode statements) {
        JsonNode firstNormal = null;
        for (JsonNode statement : statements) {
            if (!"value".equals(statement.path("mainsnak").path("snaktype").asString())) {
                continue;
            }
            String rank = statement.path("rank").asString();
            if ("preferred".equals(rank)) {
                return Optional.of(statement);
            }
            if ("normal".equals(rank) && firstNormal == null) {
                firstNormal = statement;
            }
        }
        return Optional.ofNullable(firstNormal);
    }

    private static List<String> itemIds(JsonNode statements) {
        List<String> ids = new ArrayList<>();
        for (JsonNode statement : statements) {
            JsonNode snak = statement.path("mainsnak");
            if ("value".equals(snak.path("snaktype").asString()) && !"deprecated".equals(statement.path("rank").asString())) {
                String id = snak.path("datavalue").path("value").path("id").asString();
                if (!id.isEmpty() && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    private static String textOrNull(JsonNode node) {
        return node.isMissingNode() || node.isNull() ? null : node.asString();
    }
}
