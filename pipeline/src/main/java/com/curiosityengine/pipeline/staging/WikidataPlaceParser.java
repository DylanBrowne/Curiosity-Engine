package com.curiosityengine.pipeline.staging;

import static com.curiosityengine.pipeline.staging.WikidataJson.bestStatement;
import static com.curiosityengine.pipeline.staging.WikidataJson.bestStringValue;
import static com.curiosityengine.pipeline.staging.WikidataJson.externalIds;
import static com.curiosityengine.pipeline.staging.WikidataJson.itemIds;
import static com.curiosityengine.pipeline.staging.WikidataJson.pickByLanguage;
import static com.curiosityengine.pipeline.staging.WikidataJson.textOrNull;
import static com.curiosityengine.pipeline.staging.WikidataJson.truthyItemIds;
import static com.curiosityengine.pipeline.staging.WikidataJson.truthyStrings;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns raw Wikidata entity JSON into a {@link StagedPlace}. No I/O apart from logging, so every rule is unit-tested.
 *
 * <p>Rules:
 * <ul>
 *   <li>Label: English, else the language-neutral {@code mul} label, else the alphabetically first
 *       language (not JSON order, which could change between fetches). None: rejected.
 *   <li>Coordinates (P625): the statement ranked {@code preferred}, else the first {@code normal}
 *       one. {@code deprecated} statements and statements without a concrete value are ignored.
 *       Only valid Earth coordinates count: numeric latitude/longitude in range, globe Earth (Q2)
 *       or unstated. None at all: "no coordinates"; only invalid ones: "invalid coordinates".
 *   <li>Types (P31), English Wikipedia title, OSM IDs, and image (P18) are optional.
 *       The image is the Commons file name (no {@code File:} prefix) of the preferred-rank
 *       statement, else the first normal-rank one; deprecated and non-string statements are ignored.
 *   <li>OSM IDs: P402 (relation, {@code r}), then P10689 (way, {@code w}), then P11693 (node, {@code n}),
 *       without duplicates. For each, the preferred-rank values if there are any, else the normal-rank
 *       ones. A value must be a string holding a positive number of at most 18 digits, with no leading
 *       zero or spaces; anything else is skipped with a warning.
 *   <li>External IDs: MusicBrainz place (P1004) and area (P982), each a lowercase UUID, and Open
 *       Library subject (P3847), without spaces, such as "place:seattle_(wash.)". Same rank rule,
 *       without duplicates; other values are skipped with a warning.
 *   <li>Links: for each property in {@link LinkProperties#EDGE_TYPES}, the item values of the
 *       preferred-rank statements if there are any, else of the normal-rank ones (the rule behind
 *       SPARQL's {@code wdt:}, which drops historical values). {@code somevalue}/{@code novalue},
 *       deprecated statements, non-item targets, links to the item itself, and duplicates are ignored.
 * </ul>
 */
@Component
public class WikidataPlaceParser {

    private static final Logger log = LoggerFactory.getLogger(WikidataPlaceParser.class);
    private static final String EARTH = "http://www.wikidata.org/entity/Q2";
    private static final Pattern OSM_NUMBER = Pattern.compile("[1-9][0-9]{0,17}");
    private static final Map<String, Pattern> EXTERNAL_IDS = externalIdPatterns();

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
                osmClaims(entity),
                bestStringValue(entity.path("claims").path("P18")),
                links(entity),
                externalIds(qid, entity.path("claims"), EXTERNAL_IDS)));
    }

    /** A linked map, so the IDs come out in the same order on every run. */
    private static Map<String, Pattern> externalIdPatterns() {
        Pattern musicBrainzId = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        Map<String, Pattern> patterns = new LinkedHashMap<>();
        patterns.put("P1004", musicBrainzId);
        patterns.put("P982", musicBrainzId);
        patterns.put("P3847", Pattern.compile("\\S+"));
        return patterns;
    }

    private static List<String> osmClaims(JsonNode entity) {
        String qid = entity.path("id").asString();
        Set<String> claims = new LinkedHashSet<>();
        addOsmClaims(claims, qid, entity.path("claims"), "P402", "r");
        addOsmClaims(claims, qid, entity.path("claims"), "P10689", "w");
        addOsmClaims(claims, qid, entity.path("claims"), "P11693", "n");
        return List.copyOf(claims);
    }

    private static void addOsmClaims(Set<String> claims, String qid, JsonNode allClaims, String property,
            String typePrefix) {
        JsonNode statements = allClaims.path(property);
        warnAboutNonStrings(qid, property, statements);
        for (String number : truthyStrings(statements)) {
            if (OSM_NUMBER.matcher(number).matches()) {
                claims.add(typePrefix + number);
            } else {
                log.warn("{}: ignoring {} value \"{}\": not an OpenStreetMap ID", qid, property, number);
            }
        }
    }

    /** {@code truthyStrings} drops values that are not strings without a word, so they are reported here. */
    private static void warnAboutNonStrings(String qid, String property, JsonNode statements) {
        for (JsonNode statement : statements) {
            JsonNode value = statement.path("mainsnak").path("datavalue").path("value");
            if (!value.isMissingNode() && !value.isString()
                    && !"deprecated".equals(statement.path("rank").asString())) {
                log.warn("{}: ignoring {} value {}: not an OpenStreetMap ID", qid, property, value);
            }
        }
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
