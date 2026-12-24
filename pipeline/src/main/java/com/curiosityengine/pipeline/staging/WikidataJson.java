package com.curiosityengine.pipeline.staging;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/** Wikidata entity JSON rules shared by the place and topic parsers. Static helpers; no I/O apart from logging. */
final class WikidataJson {

    private static final Logger log = LoggerFactory.getLogger(WikidataJson.class);
    private static final List<String> LABEL_PREFERENCE = List.of("en", "mul");

    private WikidataJson() {}

    /** English, else {@code mul}, else the alphabetically first language (JSON order could change between fetches). */
    static Optional<JsonNode> pickByLanguage(JsonNode byLanguage) {
        for (String lang : LABEL_PREFERENCE) {
            JsonNode node = byLanguage.path(lang);
            if (hasValue(node)) {
                return Optional.of(node);
            }
        }
        TreeMap<String, JsonNode> sorted = new TreeMap<>();
        byLanguage.properties().forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted.values().stream().filter(WikidataJson::hasValue).findFirst();
    }

    private static boolean hasValue(JsonNode labelNode) {
        return labelNode.isObject() && !labelNode.path("value").asString().isBlank();
    }

    /**
     * Preferred-rank statement if any, else the first normal-rank one; only statements with a
     * concrete value that pass {@code usable}.
     */
    static Optional<JsonNode> bestStatement(JsonNode statements, Predicate<JsonNode> usable) {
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

    /**
     * Item IDs of all non-deprecated statements with a concrete item value, without duplicates.
     * Unlike {@link #truthyItemIds}, it does not check the entity type of the value; it is meant for
     * P31 (instance of) only.
     */
    static List<String> itemIds(JsonNode statements) {
        List<String> ids = new ArrayList<>();
        for (JsonNode statement : statements) {
            JsonNode snak = statement.path("mainsnak");
            if ("value".equals(snak.path("snaktype").asString())
                    && !"deprecated".equals(statement.path("rank").asString())) {
                String id = snak.path("datavalue").path("value").path("id").asString();
                if (!id.isEmpty() && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    /**
     * Item IDs of the preferred-rank statements if there are any, else of the normal-rank ones (the
     * rule behind SPARQL's {@code wdt:}, which drops historical values). Only concrete item values
     * count: {@code somevalue}/{@code novalue}, deprecated statements, and property or lexeme IDs
     * (their {@code entity-type} is not {@code item}) are ignored. Order is kept; duplicates are not removed.
     */
    static List<String> truthyItemIds(JsonNode statements) {
        List<String> preferred = new ArrayList<>();
        List<String> normal = new ArrayList<>();
        for (JsonNode statement : statements) {
            JsonNode snak = statement.path("mainsnak");
            JsonNode value = snak.path("datavalue").path("value");
            String target = value.path("id").asString();
            if (!"value".equals(snak.path("snaktype").asString())
                    || !"item".equals(value.path("entity-type").asString())
                    || target.isEmpty()) {
                continue;
            }
            switch (statement.path("rank").asString()) {
                case "preferred" -> preferred.add(target);
                case "normal" -> normal.add(target);
                default -> { } // deprecated
            }
        }
        return preferred.isEmpty() ? normal : preferred;
    }

    /**
     * String values of the preferred-rank statements if there are any, else of the normal-rank ones
     * (the same rule as {@link #truthyItemIds}). {@code somevalue}/{@code novalue}, deprecated
     * statements and values that are not strings are ignored. Order is kept; duplicates are not removed.
     */
    static List<String> truthyStrings(JsonNode statements) {
        List<String> preferred = new ArrayList<>();
        List<String> normal = new ArrayList<>();
        for (JsonNode statement : statements) {
            JsonNode snak = statement.path("mainsnak");
            JsonNode value = snak.path("datavalue").path("value");
            if (!"value".equals(snak.path("snaktype").asString()) || !value.isString()) {
                continue;
            }
            switch (statement.path("rank").asString()) {
                case "preferred" -> preferred.add(value.asString());
                case "normal" -> normal.add(value.asString());
                default -> { } // deprecated
            }
        }
        return preferred.isEmpty() ? normal : preferred;
    }

    /**
     * The item's IDs for the wanted properties: their truthy string values (see {@link #truthyStrings}),
     * property by property in the map's order, without duplicates. A value that does not match its
     * property's pattern is skipped with a warning.
     */
    static List<ExternalId> externalIds(String qid, JsonNode claims, Map<String, Pattern> wanted) {
        List<ExternalId> ids = new ArrayList<>();
        wanted.forEach((property, pattern) -> {
            for (String value : truthyStrings(claims.path(property))) {
                if (!pattern.matcher(value).matches()) {
                    log.warn("{}: ignoring {} value \"{}\": not a valid ID", qid, property, value);
                } else if (!ids.contains(new ExternalId(property, value))) {
                    ids.add(new ExternalId(property, value));
                }
            }
        });
        return ids;
    }

    /**
     * The string value of the best statement (preferred, else first normal; see {@link #bestStatement}),
     * or null. Used for P18 (image), whose value is a Commons file name without the {@code File:} prefix.
     */
    static String bestStringValue(JsonNode statements) {
        return bestStatement(statements, s -> s.path("mainsnak").path("datavalue").path("value").isString())
                .map(s -> s.path("mainsnak").path("datavalue").path("value").asString())
                .orElse(null);
    }

    static String textOrNull(JsonNode node) {
        return node.isMissingNode() || node.isNull() ? null : node.asString();
    }
}
