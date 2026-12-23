package com.curiosityengine.pipeline.osm;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BinaryOperator;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * The rules that tie OpenStreetMap features to places by ID, pick each place's main feature and report
 * where the two sources disagree. No database and no files, so every rule can be tested on its own.
 *
 * <p>Throughout, {@code places} maps each current place's QID to the feature IDs Wikidata claims for it.
 */
@Component
class OsmLinker {

    /** Relation before way before node, then by number, so that w9 comes before w10. */
    private static final Comparator<OsmFeature> BY_TYPE_AND_NUMBER = Comparator
            .comparing(OsmFeature::type, Comparator.<OsmType>reverseOrder()) // OsmType lists node first
            .thenComparingLong(OsmFeature::osmId);

    private final OsmProperties properties;

    OsmLinker(OsmProperties properties) {
        this.properties = properties;
    }

    /** The features worth keeping from a snapshot: those that could link to one of the places. */
    static Predicate<OsmFeature> wanted(Map<String, Set<String>> places) {
        Set<String> claimed = places.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        return feature -> claimed.contains(feature.featureId())
                || feature.wikidataQids().stream().anyMatch(places::containsKey);
    }

    /** Every pair that either side names, once each, whether or not it will be shown. */
    static List<CandidateLink> candidates(Map<String, Set<String>> places, Map<String, OsmFeature> features) {
        SortedMap<LinkKey, SortedSet<FoundBy>> found = new TreeMap<>();
        places.forEach((qid, claimedIds) -> claimedIds.stream()
                .filter(features::containsKey)
                .forEach(id -> add(found, new LinkKey(qid, id), FoundBy.WIKIDATA_CLAIM)));
        features.values().forEach(feature -> feature.wikidataQids().stream()
                .filter(places::containsKey)
                .forEach(qid -> add(found, new LinkKey(qid, feature.featureId()), FoundBy.OSM_TAG)));
        return found.entrySet().stream()
                .map(entry -> new CandidateLink(entry.getKey(), entry.getValue()))
                .toList();
    }

    private static void add(Map<LinkKey, SortedSet<FoundBy>> found, LinkKey key, FoundBy side) {
        found.computeIfAbsent(key, unused -> new TreeSet<>()).add(side);
    }

    /**
     * Checks the candidates and chooses each place's main feature.
     *
     * @param candidates what {@link #candidates} returned for these places and features
     * @param distances  metres from the place's point to the feature; a candidate may have none
     */
    LinkResult link(Map<String, Set<String>> places, Map<String, OsmFeature> features,
            List<CandidateLink> candidates, Map<LinkKey, Double> distances) {
        List<OsmFinding> findings = new ArrayList<>();
        Map<LinkKey, FindingKind> heldBack = new TreeMap<>();
        for (CandidateLink candidate : candidates) {
            List<OsmFinding> own = check(candidate, features.get(candidate.key().featureId()),
                    distances.get(candidate.key()));
            heldBackReason(own).ifPresent(reason -> heldBack.put(candidate.key(), reason));
            findings.addAll(own);
        }
        findings.addAll(differentFeatures(candidates, features));
        findings.addAll(missingClaims(places, features));

        Set<LinkKey> main = mainLinks(candidates, features, distances, heldBack.keySet());
        List<OsmLink> links = candidates.stream()
                .map(candidate -> new OsmLink(candidate.key(), candidate.foundBy(), main.contains(candidate.key()),
                        distances.get(candidate.key()), heldBack.get(candidate.key())))
                .sorted(Comparator.comparing(OsmLink::key))
                .toList();
        findings.sort(Comparator.comparing(OsmFinding::key).thenComparing(OsmFinding::kind));
        return new LinkResult(links, findings);
    }

    /** The findings about one link on its own, with {@code id_disagreement} first. */
    private List<OsmFinding> check(CandidateLink candidate, OsmFeature feature, Double distanceM) {
        List<OsmFinding> findings = new ArrayList<>();
        LinkKey key = candidate.key();
        if (namesAnotherItem(candidate, feature)) {
            findings.add(new OsmFinding(key, FindingKind.ID_DISAGREEMENT,
                    "feature is tagged " + String.join(", ", feature.wikidataQids())));
        }
        if (isTooFar(feature.shape(), distanceM)) {
            findings.add(distanceFinding(key, FindingKind.TOO_FAR, distanceM, properties.maxDistanceM()));
        }
        if (isOutsideOutline(feature.shape(), distanceM)) {
            findings.add(distanceFinding(key, FindingKind.POINT_OUTSIDE_OUTLINE, distanceM,
                    properties.outlineToleranceM()));
        }
        return findings;
    }

    /** Wikidata and the feature it claims contradict each other. A tag with no valid QID says nothing. */
    private static boolean namesAnotherItem(CandidateLink candidate, OsmFeature feature) {
        SortedSet<String> tagged = feature.wikidataQids();
        return candidate.foundBy().contains(FoundBy.WIKIDATA_CLAIM)
                && !tagged.isEmpty()
                && !tagged.contains(candidate.key().qid());
    }

    /**
     * Lines are exempt: Wikidata marks a river at its mouth, so a far segment is normal. A feature without a
     * shape can have a distance, if its outline was invalid. It is not exempt.
     */
    private boolean isTooFar(Shape shape, Double distanceM) {
        return shape != Shape.LINE && distanceM != null && distanceM > properties.maxDistanceM();
    }

    /** Only an area has an outline for the place's point to be outside of. */
    private boolean isOutsideOutline(Shape shape, Double distanceM) {
        return shape == Shape.AREA && distanceM != null && distanceM > properties.outlineToleranceM();
    }

    private static OsmFinding distanceFinding(LinkKey key, FindingKind kind, double distanceM, double limitM) {
        String limit = BigDecimal.valueOf(limitM).stripTrailingZeros().toPlainString();
        return new OsmFinding(key, kind, String.format(Locale.ROOT, "distance %.1f m > %s m", distanceM, limit));
    }

    /** Showing the wrong building's hours is worse than showing none, so these two hide a link. */
    private static Optional<FindingKind> heldBackReason(List<OsmFinding> findings) {
        return findings.stream()
                .map(OsmFinding::kind)
                .filter(kind -> kind == FindingKind.ID_DISAGREEMENT || kind == FindingKind.TOO_FAR)
                .findFirst();
    }

    /**
     * One link per place, so that its outline and visit info never mix two features. An outline comes first,
     * then a feature that both sides name. If only one side does, OpenStreetMap's tag beats Wikidata's claim: the
     * tag is on the feature it describes, while a claimed ID can point to a neighbour. Between equals, one near
     * the place beats a far one, such as a branch of the same college.
     */
    private Set<LinkKey> mainLinks(List<CandidateLink> candidates, Map<String, OsmFeature> features,
            Map<LinkKey, Double> distances, Set<LinkKey> heldBack) {
        Comparator<CandidateLink> preference = Comparator // false sorts before true
                .comparing((CandidateLink c) -> features.get(c.key().featureId()).shape() != Shape.AREA)
                .thenComparing(c -> !c.foundBy().contains(FoundBy.OSM_TAG))
                .thenComparing(c -> !c.foundBy().contains(FoundBy.WIKIDATA_CLAIM))
                .thenComparing(c -> !isNear(distances.get(c.key())))
                .thenComparing(c -> features.get(c.key().featureId()), BY_TYPE_AND_NUMBER);
        return candidates.stream()
                .filter(candidate -> !heldBack.contains(candidate.key()))
                .collect(Collectors.toMap(c -> c.key().qid(), c -> c, BinaryOperator.minBy(preference)))
                .values().stream()
                .map(CandidateLink::key)
                .collect(Collectors.toSet());
    }

    /** A feature that could not be measured gets the benefit of the doubt. Most of them are streams. */
    private boolean isNear(Double distanceM) {
        return distanceM == null || distanceM <= properties.outlineToleranceM();
    }

    /** Both sides name features for the place and none is shared, so one of them is probably wrong. */
    private static List<OsmFinding> differentFeatures(List<CandidateLink> candidates,
            Map<String, OsmFeature> features) {
        return candidates.stream()
                .collect(Collectors.groupingBy(c -> c.key().qid()))
                .values().stream()
                .flatMap(links -> differentFeaturesOfPlace(links, features).stream())
                .toList();
    }

    /** One finding per claimed feature, if the place has claimed and tagged features but no shared one. */
    private static List<OsmFinding> differentFeaturesOfPlace(List<CandidateLink> links,
            Map<String, OsmFeature> features) {
        boolean shared = links.stream().anyMatch(c -> c.foundBy().contains(FoundBy.WIKIDATA_CLAIM)
                && c.foundBy().contains(FoundBy.OSM_TAG));
        List<OsmFeature> tagged = links.stream()
                .filter(c -> c.foundBy().contains(FoundBy.OSM_TAG))
                .map(c -> features.get(c.key().featureId()))
                .sorted(BY_TYPE_AND_NUMBER)
                .toList();
        if (shared || tagged.isEmpty()) {
            return List.of();
        }
        String detail = "OSM tags " + tagged.stream().map(OsmFeature::featureId).collect(Collectors.joining(", "));
        return links.stream()
                .filter(c -> c.foundBy().contains(FoundBy.WIKIDATA_CLAIM))
                .map(c -> new OsmFinding(c.key(), FindingKind.DIFFERENT_FEATURE, detail))
                .toList();
    }

    /** A claim the snapshot cannot answer: the feature was deleted, or never had tags. */
    private static List<OsmFinding> missingClaims(Map<String, Set<String>> places,
            Map<String, OsmFeature> features) {
        return places.entrySet().stream()
                .flatMap(place -> place.getValue().stream()
                        .filter(id -> !features.containsKey(id))
                        .map(id -> new OsmFinding(new LinkKey(place.getKey(), id), FindingKind.CLAIM_NOT_FOUND,
                                "not in the extract, or has no tags")))
                .toList();
    }
}
