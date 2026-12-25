package com.curiosityengine.pipeline.osm;

import static com.curiosityengine.pipeline.osm.FindingKind.CLAIM_NOT_FOUND;
import static com.curiosityengine.pipeline.osm.FindingKind.DIFFERENT_FEATURE;
import static com.curiosityengine.pipeline.osm.FindingKind.ID_DISAGREEMENT;
import static com.curiosityengine.pipeline.osm.FindingKind.POINT_OUTSIDE_OUTLINE;
import static com.curiosityengine.pipeline.osm.FindingKind.TOO_FAR;
import static com.curiosityengine.pipeline.osm.FoundBy.OSM_TAG;
import static com.curiosityengine.pipeline.osm.FoundBy.WIKIDATA_CLAIM;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OsmLinkerTest {

    private final OsmLinker linker = new OsmLinker(new OsmProperties(Path.of("cache"), Duration.ofMinutes(1),
            List.of("filter"), Duration.ofMinutes(1), 10000, 250, Set.of(), null));

    private final Map<String, Set<String>> places = new LinkedHashMap<>();
    private final Map<String, OsmFeature> features = new LinkedHashMap<>();
    private final Map<LinkKey, Double> distances = new HashMap<>();

    @Test
    void linkFoundFromBothSidesIsOneLink() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, "Q1");

        LinkResult result = link();

        assertThat(result.links()).containsExactly(
                new OsmLink(key("Q1", "w5"), sorted(WIKIDATA_CLAIM, OSM_TAG), true, null, null, null));
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void claimOnly() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, null);

        assertThat(link().links()).extracting(OsmLink::foundBy).containsExactly(sorted(WIKIDATA_CLAIM));
    }

    @Test
    void tagOnly() {
        place("Q1");
        feature("w5", Shape.AREA, "Q1");

        LinkResult result = link();

        assertThat(result.links()).extracting(OsmLink::foundBy).containsExactly(sorted(OSM_TAG));
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void oneFeatureTaggedWithTwoOfOurPlaces() {
        place("Q2");
        place("Q1");
        feature("w5", Shape.AREA, "Q2;Q1");

        LinkResult result = link();

        assertThat(result.links()).extracting(OsmLink::key).containsExactly(key("Q1", "w5"), key("Q2", "w5"));
        assertThat(result.links()).extracting(OsmLink::main).containsExactly(true, true);
        assertThat(result.shownPlaces()).isEqualTo(2);
    }

    @Test
    void tagForAnUnknownPlaceIsIgnored() {
        place("Q1");
        feature("w5", Shape.AREA, "Q999");

        assertThat(link().links()).isEmpty();
        assertThat(OsmLinker.wanted(places).test(features.get("w5"))).isFalse();
    }

    @Test
    void wantedFeaturesAreClaimedOrTaggedWithAPlace() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, null);
        feature("n7", Shape.POINT, "Q1");
        feature("n8", Shape.POINT, null);

        assertThat(features.values().stream().filter(OsmLinker.wanted(places)))
                .extracting(OsmFeature::featureId)
                .containsExactly("w5", "n7");
    }

    @Test
    void claimedFeatureNamingAnotherItemIsHeldBack() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, "Q2");

        LinkResult result = link();

        assertThat(result.links()).extracting(OsmLink::heldBackReason).containsExactly(ID_DISAGREEMENT);
        assertThat(result.findings()).containsExactly(
                new OsmFinding(key("Q1", "w5"), ID_DISAGREEMENT, "feature is tagged Q2"));
        assertThat(result.heldBack()).isEqualTo(1);
        assertThat(result.shownPlaces()).isZero();
    }

    @Test
    void junkWikidataTagIsNotADisagreement() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, "yes; q2;");

        LinkResult result = link();

        assertThat(result.links()).extracting(OsmLink::heldBackReason).containsOnlyNulls();
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void claimedFeatureNamingThisPlaceAmongOthersIsShown() {
        place("Q2", "w5");
        feature("w5", Shape.AREA, "Q1;Q2");

        LinkResult result = link();

        assertThat(result.links()).extracting(OsmLink::heldBackReason).containsOnlyNulls();
        assertThat(result.findings()).isEmpty();
    }

    @ParameterizedTest(name = "{0} at {1} m")
    @CsvSource(nullValues = "-", value = {
        "AREA,  0,       -,       -",
        "AREA,  250.0,   -,       -",
        "AREA,  250.1,   -,       POINT_OUTSIDE_OUTLINE",
        "AREA,  10000.1, TOO_FAR, TOO_FAR POINT_OUTSIDE_OUTLINE",
        "POINT, 10000.0, -,       -",
        "POINT, 10000.1, TOO_FAR, TOO_FAR",
        "LINE,  90000,   -,       -",
        "NONE,  -,       -,       -",
        "NONE,  10000.0, -,       -", // an invalid outline: measured, but its shape is not used
        "NONE,  10000.1, TOO_FAR, TOO_FAR",
        "POINT, -,       -,       -"
    })
    void distanceLimits(Shape shape, Double distance, FindingKind heldBack, String findings) {
        place("Q1", "w5");
        feature("w5", shape, null);
        distance("Q1", "w5", distance);

        LinkResult result = link();

        List<FindingKind> expected = findings == null
                ? List.of()
                : Arrays.stream(findings.split(" ")).map(FindingKind::valueOf).toList();
        assertThat(result.links()).extracting(OsmLink::distanceM).containsExactly(distance);
        assertThat(result.links()).extracting(OsmLink::heldBackReason).containsExactly(heldBack);
        assertThat(result.findings()).extracting(OsmFinding::kind).containsExactlyElementsOf(expected);
    }

    @Test
    void distanceDetailsGiveTheDistanceAndTheLimit() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, null);
        distance("Q1", "w5", 12345.64);

        assertThat(link().findings()).extracting(OsmFinding::detail)
                .containsExactly("distance 12345.6 m > 10000 m", "distance 12345.6 m > 250 m");
    }

    @Test
    void disagreementOutranksTooFar() {
        place("Q1", "w5");
        feature("w5", Shape.POINT, "Q2");
        distance("Q1", "w5", 20000.0);

        LinkResult result = link();

        assertThat(result.links()).extracting(OsmLink::heldBackReason).containsExactly(ID_DISAGREEMENT);
        assertThat(result.findings()).extracting(OsmFinding::kind).containsExactly(ID_DISAGREEMENT, TOO_FAR);
    }

    @Test
    void areaBeatsPointThatBothSidesName() {
        place("Q1", "n1");
        feature("n1", Shape.POINT, "Q1");
        feature("w5", Shape.AREA, "Q1");

        assertThat(mainFeatures()).containsExactly("w5");
    }

    @Test
    void featureThatBothSidesNameBeatsClaimedAndTaggedOnes() {
        place("Q1", "n1", "r5");
        feature("n1", Shape.POINT, "Q1");
        feature("r5", Shape.POINT, null);
        feature("r6", Shape.POINT, "Q1");

        assertThat(mainFeatures()).containsExactly("n1");
    }

    /** Wikidata's ID can point to a neighbour. A tag is on the feature it describes. */
    @Test
    void taggedBeatsClaimed() {
        place("Q1", "r5");
        feature("r5", Shape.AREA, null);
        feature("w9", Shape.AREA, "Q1");

        assertThat(mainFeatures()).containsExactly("w9");
    }

    /** The live case: the claim was a middle school at the place's point, the tag was on the right school. */
    @Test
    void farTaggedBeatsNearClaimed() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, null);
        feature("w9", Shape.AREA, "Q1");
        distance("Q1", "w5", 0.0);
        distance("Q1", "w9", 5832.0);

        assertThat(mainFeatures()).containsExactly("w9");
    }

    @Test
    void agreementOfBothSidesBeatsDistance() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, "Q1");
        feature("w9", Shape.AREA, "Q1");
        distance("Q1", "w5", 5000.0);
        distance("Q1", "w9", 0.0);

        assertThat(mainFeatures()).containsExactly("w5");
    }

    /** One feature is exactly at the limit, the other just past it. */
    @Test
    void nearFeatureBeatsFarRelation() {
        place("Q1");
        feature("w5", Shape.AREA, "Q1");
        feature("r3", Shape.AREA, "Q1");
        distance("Q1", "w5", 250.0);
        distance("Q1", "r3", 250.1);

        assertThat(mainFeatures()).containsExactly("w5");
    }

    /** Near is a yes or no. The closer of two near features has no advantage. */
    @Test
    void distanceDoesNotRankNearFeatures() {
        place("Q1");
        feature("w5", Shape.AREA, "Q1");
        feature("r3", Shape.AREA, "Q1");
        distance("Q1", "w5", 0.0);
        distance("Q1", "r3", 250.0);

        assertThat(mainFeatures()).containsExactly("r3");
    }

    @Test
    void featureWithoutDistanceCountsAsNear() {
        place("Q1");
        feature("w5", Shape.LINE, "Q1");
        feature("r3", Shape.NONE, "Q1");
        distance("Q1", "w5", 0.0);

        assertThat(mainFeatures()).containsExactly("r3");
    }

    @Test
    void relationThenWayThenNode() {
        place("Q1");
        feature("n1", Shape.AREA, "Q1");
        feature("w2", Shape.AREA, "Q1");
        feature("r3", Shape.AREA, "Q1");

        assertThat(mainFeatures()).containsExactly("r3");

        features.remove("r3");

        assertThat(mainFeatures()).containsExactly("w2");
    }

    @Test
    void lowestIdBreaksTies() {
        place("Q1");
        feature("w10", Shape.AREA, "Q1");
        feature("w9", Shape.AREA, "Q1");

        assertThat(mainFeatures()).containsExactly("w9");
    }

    @Test
    void heldBackLinkIsNeverMain() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, "Q2");
        feature("n7", Shape.POINT, "Q1");

        assertThat(mainFeatures()).containsExactly("n7");
    }

    @Test
    void placeWithEveryLinkHeldBackHasNoMain() {
        place("Q1", "w5");
        feature("w5", Shape.AREA, "Q2");

        assertThat(mainFeatures()).isEmpty();
    }

    @Test
    void differentFeatureIsRecordedPerClaimedFeature() {
        place("Q1", "w1", "w2", "w404");
        feature("w1", Shape.AREA, null);
        feature("w2", Shape.AREA, null);
        feature("n7", Shape.POINT, "Q1");
        feature("w5", Shape.AREA, "Q1");

        LinkResult result = link();

        assertThat(result.findings()).filteredOn(finding -> finding.kind() == DIFFERENT_FEATURE).containsExactly(
                new OsmFinding(key("Q1", "w1"), DIFFERENT_FEATURE, "OSM tags w5, n7"),
                new OsmFinding(key("Q1", "w2"), DIFFERENT_FEATURE, "OSM tags w5, n7"));
    }

    @Test
    void heldBackLinksStillCountAsDifferentFeatures() {
        place("Q1", "w1");
        feature("w1", Shape.AREA, "Q2");
        feature("n7", Shape.POINT, "Q1");
        distance("Q1", "n7", 20000.0);

        assertThat(link().findings()).extracting(OsmFinding::kind)
                .containsExactly(TOO_FAR, ID_DISAGREEMENT, DIFFERENT_FEATURE);
    }

    @Test
    void oneSharedFeatureMeansNoDifferentFeature() {
        place("Q1", "w1", "w2");
        feature("w1", Shape.AREA, "Q1");
        feature("w2", Shape.AREA, null);
        feature("n7", Shape.POINT, "Q1");

        assertThat(link().findings()).isEmpty();
    }

    @Test
    void missingClaimIsReported() {
        place("Q1", "w404");
        feature("n7", Shape.POINT, "Q1");

        LinkResult result = link();

        assertThat(result.findings()).containsExactly(
                new OsmFinding(key("Q1", "w404"), CLAIM_NOT_FOUND, "not in the extract, or has no tags"));
        assertThat(result.links()).extracting(OsmLink::key).containsExactly(key("Q1", "n7"));
    }

    @Test
    void findingsAreSortedByPlace() {
        place("Q2", "w5");
        place("Q1", "w404");
        feature("w5", Shape.POINT, null);
        distance("Q2", "w5", 20000.0);

        assertThat(link().findings()).extracting(OsmFinding::key)
                .containsExactly(key("Q1", "w404"), key("Q2", "w5"));
    }

    private void place(String qid, String... claimedIds) {
        places.put(qid, Set.of(claimedIds));
    }

    private void feature(String featureId, Shape shape, String wikidata) {
        OsmType type = Arrays.stream(OsmType.values())
                .filter(t -> t.prefix() == featureId.charAt(0))
                .findFirst()
                .orElseThrow();
        TreeMap<String, String> tags = new TreeMap<>();
        if (wikidata != null) {
            tags.put("wikidata", wikidata);
        }
        features.put(featureId, new OsmFeature(featureId, type, Long.parseLong(featureId.substring(1)), 1, tags,
                shape, null, "{}"));
    }

    private void distance(String qid, String featureId, Double metres) {
        distances.put(key(qid, featureId), metres);
    }

    private LinkResult link() {
        return linker.link(places, features, OsmLinker.candidates(places, features), distances);
    }

    private List<String> mainFeatures() {
        return link().links().stream()
                .filter(OsmLink::main)
                .map(link -> link.key().featureId())
                .toList();
    }

    private static LinkKey key(String qid, String featureId) {
        return new LinkKey(qid, featureId);
    }

    private static SortedSet<FoundBy> sorted(FoundBy... foundBy) {
        return new TreeSet<>(List.of(foundBy));
    }
}
