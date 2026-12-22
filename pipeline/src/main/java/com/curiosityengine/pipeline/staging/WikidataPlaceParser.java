package com.curiosityengine.pipeline.staging;

import static com.curiosityengine.pipeline.staging.WikidataJson.bestStatement;
import static com.curiosityengine.pipeline.staging.WikidataJson.bestStringValue;
import static com.curiosityengine.pipeline.staging.WikidataJson.itemIds;
import static com.curiosityengine.pipeline.staging.WikidataJson.pickByLanguage;
import static com.curiosityengine.pipeline.staging.WikidataJson.textOrNull;
import static com.curiosityengine.pipeline.staging.WikidataJson.truthyItemIds;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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
 *   <li>Types (P31), English Wikipedia title, OSM relation (P402), and image (P18) are optional.
 *       The image is the Commons file name (no {@code File:} prefix) of the preferred-rank
 *       statement, else the first normal-rank one; deprecated and non-string statements are ignored.
 *   <li>Links: for each property in {@link LinkProperties#EDGE_TYPES}, the item values of the
 *       preferred-rank statements if there are any, else of the normal-rank ones (the rule behind
 *       SPARQL's {@code wdt:}, which drops historical values). {@code somevalue}/{@code novalue},
 *       deprecated statements, non-item targets, links to the item itself, and duplicates are ignored.
 * </ul>
 */
@Component
public class WikidataPlaceParser {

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
                bestStringValue(entity.path("claims").path("P18")),
                links(entity)));
    }

    private static List<PlaceLink> links(JsonNode entity) {
        String qid = entity.path("id").asString();
        Set<PlaceLink> links = new LinkedHashSet<>();
        for (String property : LinkProperties.EDGE_TYPES.keySet()) {
            for (String target : truthyItemIds(entity.path("claims").path(property))) {
                if (!target.equals(qid)) {
                    links.add(new PlaceLink(property, target));
                }
            }
        }
        return List.copyOf(links);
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
}
