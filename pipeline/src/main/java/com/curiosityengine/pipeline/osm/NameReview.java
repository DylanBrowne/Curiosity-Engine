package com.curiosityengine.pipeline.osm;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

/**
 * What a person decided about matches whose names do not settle them. The file is read once at start, and a mistake in
 * it stops the program, because a line that was skipped could show the address of a private home.
 *
 * <p>No message quotes a line: the file holds OpenStreetMap data, and the errors of runs are stored outside the
 * {@code osm_*} tables (ADR 0004).
 */
@Component
class NameReview {

    private static final String SETTING = "curiosity.osm.name-review";
    /** All columns. Some are only for the person who reviews. */
    private static final String HEADER = String.join("\t", "qid", "feature_id", "our_name", "osm_name",
            "why_doubtful", "named_by", "distance_m", "decision", "reason");
    private static final int COLUMNS = 9;
    private static final int QID = 0;
    private static final int FEATURE_ID = 1;
    private static final int OSM_NAME = 3;
    private static final int DECISION = 7;
    private static final int REASON = 8;

    /**
     * @param osmName the name the feature had when the person decided, empty if it had none
     * @param show    whether the feature is the place
     */
    record Decision(String osmName, boolean show) {

        Decision {
            osmName = Objects.requireNonNullElse(osmName, "");
        }

        /** False once the feature was renamed: it may now be something else, so a person has to look again. */
        boolean isAbout(String currentName) {
            return osmName.equals(Objects.requireNonNullElse(currentName, ""));
        }
    }

    private final Map<LinkKey, Decision> decisions;

    NameReview(OsmProperties props) {
        this.decisions = parse(read(props.nameReview()));
    }

    Optional<Decision> decision(LinkKey key) {
        return Optional.ofNullable(decisions.get(key));
    }

    /**
     * The other features under which the place was hidden, in order. Such a {@code hide} no longer applies once the
     * place's main feature is another one, so it must not be lost silently.
     */
    List<String> hiddenAsOtherFeatures(LinkKey key) {
        return decisions.entrySet().stream()
                .filter(entry -> !entry.getValue().show() && entry.getKey().qid().equals(key.qid())
                        && !entry.getKey().featureId().equals(key.featureId()))
                .map(entry -> entry.getKey().featureId())
                .sorted()
                .toList();
    }

    /** How many decisions are about none of these pairs. */
    long countNotAmong(Set<LinkKey> pairs) {
        return decisions.keySet().stream().filter(key -> !pairs.contains(key)).count();
    }

    private static List<String> read(Resource file) {
        if (file == null) {
            throw new IllegalStateException(SETTING + " is not set");
        }
        // A new decoder reports bytes that are not UTF-8 instead of replacing them.
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8.newDecoder()))) {
            return new ArrayList<>(reader.lines().toList());
        } catch (IOException | UncheckedIOException e) {
            throw new IllegalStateException(SETTING + ": cannot read " + file.getDescription(), e);
        }
    }

    private static Map<LinkKey, Decision> parse(List<String> lines) {
        while (!lines.isEmpty() && lines.getLast().isBlank()) {
            lines.removeLast();
        }
        if (lines.isEmpty() || !lines.getFirst().equals(HEADER)) {
            throw badLine(1, "the header must be the nine column names, separated by tabs");
        }
        Map<LinkKey, Decision> decisions = new HashMap<>();
        Map<LinkKey, Integer> lineNumbers = new HashMap<>();
        for (int i = 1; i < lines.size(); i++) {
            int number = i + 1;
            String[] fields = lines.get(i).split("\t", -1);
            if (fields.length != COLUMNS) {
                throw badLine(number, "not nine fields separated by tabs");
            }
            LinkKey key = key(number, fields);
            Integer earlier = lineNumbers.put(key, number);
            if (earlier != null) {
                throw badLine(number, "the same place and feature as line " + earlier);
            }
            decisions.put(key, decision(number, fields));
        }
        return Map.copyOf(decisions);
    }

    private static LinkKey key(int number, String[] fields) {
        if (!OsmFeature.QID.matcher(fields[QID]).matches()) {
            throw badLine(number, "not a Wikidata QID");
        }
        if (!FilterPatterns.FEATURE_ID.matcher(fields[FEATURE_ID]).matches()) {
            throw badLine(number, "not an OpenStreetMap feature ID");
        }
        return new LinkKey(fields[QID], fields[FEATURE_ID]);
    }

    private static Decision decision(int number, String[] fields) {
        boolean show = switch (fields[DECISION]) {
            case "show" -> true;
            case "hide" -> false;
            default -> throw badLine(number, "the decision must be show or hide");
        };
        if (fields[REASON].isBlank()) {
            throw badLine(number, "no reason");
        }
        return new Decision(fields[OSM_NAME], show);
    }

    private static IllegalStateException badLine(int number, String wrong) {
        return new IllegalStateException(SETTING + ", line " + number + ": " + wrong);
    }
}
