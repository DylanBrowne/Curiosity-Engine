package com.curiosityengine.pipeline.staging;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns raw Wikidata entity JSON into a {@link StagedPlace}. Pure: no I/O, so every rule is unit-tested.
 *
 * <p>Rules:
 * <ul>
 *   <li>Label: English, else the language-neutral {@code mul} label, else the alphabetically first
 *       language (not JSON order, which could change between fetches). None: rejected.
 *   <li>Coordinates (P625): the statement ranked {@code preferred}, else the first {@code normal}
 *       one. {@code deprecated} statements and statements without a concrete value are ignored.
 *       Only valid Earth coordinates count: numeric latitude/longitude in range, globe Earth (Q2)
 *       or unstated. None at all: "no coordinates"; only invalid ones: "invalid coordinates".
 *   <li>Types (P31), English Wikipedia title, and OSM relation (P402) are optional.
 *   <li>Links: for each property in {@link LinkProperties#EDGE_TYPES}, the item values of the
 *       preferred-rank statements if there are any, else of the normal-rank ones (the rule behind
 *       SPARQL's {@code wdt:}, which drops historical values). {@code somevalue}/{@code novalue},
 *       deprecated statements, links to the item itself, and duplicates are ignored.
 * </ul>
 */
@Component
public class WikidataPlaceParser {

    private static final List<String> LABEL_PREFERENCE = List.of("en", "mul");
    private static final String EARTH = "http://www.wikidata.org/entity/Q2";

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
        JsonNode p625 = entity.path("claims").path("P625");
        Optional<JsonNode> coordinate = bestStatement(p625, WikidataPlaceParser::isValidEarthCoordinate);
        if (coordinate.isEmpty()) {
            boolean anyCoordinate = bestStatement(p625, s -> true).isPresent();
            return new ParseResult.Rejected(qid, anyCoordinate ? "invalid coordinates" : "no coordinates");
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
                bestStatement(entity.path("claims").path("P402"), s -> true)
                        .map(s -> s.path("mainsnak").path("datavalue").path("value").asString())
                        .orElse(null),
                links(entity)));
    }

    private static List<PlaceLink> links(JsonNode entity) {
        String qid = entity.path("id").asString();
        Set<PlaceLink> links = new LinkedHashSet<>();
        for (String property : LinkProperties.EDGE_TYPES.keySet()) {
            List<String> preferred = new ArrayList<>();
            List<String> normal = new ArrayList<>();
            for (JsonNode statement : entity.path("claims").path(property)) {
                JsonNode snak = statement.path("mainsnak");
                String target = snak.path("datavalue").path("value").path("id").asString();
                if (!"value".equals(snak.path("snaktype").asString()) || target.isEmpty()) {
                    continue;
                }
                switch (statement.path("rank").asString()) {
                    case "preferred" -> preferred.add(target);
                    case "normal" -> normal.add(target);
                    default -> { } // deprecated
                }
            }
            for (String target : preferred.isEmpty() ? normal : preferred) {
                if (!target.equals(qid)) {
                    links.add(new PlaceLink(property, target));
                }
            }
        }
        return List.copyOf(links);
    }

    private static Optional<JsonNode> pickByLanguage(JsonNode byLanguage) {
        for (String lang : LABEL_PREFERENCE) {
            JsonNode node = byLanguage.path(lang);
            if (hasValue(node)) {
                return Optional.of(node);
            }
        }
        TreeMap<String, JsonNode> sorted = new TreeMap<>();
        byLanguage.properties().forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted.values().stream().filter(WikidataPlaceParser::hasValue).findFirst();
    }

    private static boolean hasValue(JsonNode labelNode) {
        return labelNode.isObject() && !labelNode.path("value").asString().isBlank();
    }

    private static boolean isValidEarthCoordinate(JsonNode statement) {
        JsonNode value = statement.path("mainsnak").path("datavalue").path("value");
        JsonNode lat = value.path("latitude");
        JsonNode lon = value.path("longitude");
        String globe = value.path("globe").asString("");
        return lat.isNumber() && lon.isNumber()
                && Math.abs(lat.asDouble()) <= 90 && Math.abs(lon.asDouble()) <= 180
                && (globe.isEmpty() || globe.equals(EARTH));
    }

    /**
     * Preferred-rank statement if any, else the first normal-rank one; only statements with a
     * concrete value that pass {@code usable}.
     */
    private static Optional<JsonNode> bestStatement(JsonNode statements, Predicate<JsonNode> usable) {
        JsonNode firstNormal = null;
        for (JsonNode statement : statements) {
            if (!"value".equals(statement.path("mainsnak").path("snaktype").asString()) || !usable.test(statement)) {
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
