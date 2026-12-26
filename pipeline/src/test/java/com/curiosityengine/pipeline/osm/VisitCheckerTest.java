package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class VisitCheckerTest {

    private static final String HEADER =
            "qid\tfeature_id\tour_name\tosm_name\twhy_doubtful\tnamed_by\tdistance_m\tdecision\treason";
    private static final Set<String> REGION_WORDS = Set.of("seattle");
    private static final LinkKey KEY = new LinkKey("Q1", "w1");

    @Test
    void confirmedByAPersonAlthoughNamesDoNotFit() {
        Result result = check(review("a stir", "show"), main(), tags("name", "a stir"), "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.CONFIRMED);
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void rejectedByAPersonAlthoughNamesFit() {
        Result result = check(review("Capitol Cider", "hide"), main(), tags("name", "Capitol Cider"),
                "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.REJECTED);
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void voidDecisionGoesToReviewEvenIfNamesFit() {
        Result result = check(review("a stir", "show"), main(), tags("name", "Capitol Cider"), "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.TO_REVIEW);
        assertThat(result.details()).containsExactly("ours \"Capitol Cider\", OpenStreetMap \"Capitol Cider\";"
                + " named by both; 1 m apart; decided before for \"a stir\"");
    }

    /** A decision was made about the name tag, so no other name of the feature keeps it alive. */
    @Test
    void decisionIsAboutTheNameTagOnly() {
        Result result = check(review("a stir", "show"), main(), tags("alt_name", "a stir"), "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.TO_REVIEW);
        assertThat(result.details()).containsExactly("ours \"Capitol Cider\", OpenStreetMap no name;"
                + " named by both; 1 m apart; decided before for \"a stir\"");
    }

    @Test
    void decisionForAnotherPairDoesNotCount() {
        NameReview other = review("Q2\tw1\t\ta stir\t\t\t\tshow\tchecked");

        assertThat(check(other, main(), tags("name", "a stir"), "Capitol Cider").check())
                .isEqualTo(VisitCheck.TO_REVIEW);
    }

    /** The place was hidden as another feature, such as before OpenStreetMap redrew it under a new ID. */
    @Test
    void hideForAnotherFeatureGoesToReviewAlthoughNamesFit() {
        NameReview other = review("Q1\tw2\t\tCapitol Cider\t\t\t\thide\tchecked");

        Result result = check(other, main(), tags("name", "Capitol Cider"), "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.TO_REVIEW);
        assertThat(result.details()).containsExactly("ours \"Capitol Cider\", OpenStreetMap \"Capitol Cider\";"
                + " named by both; 1 m apart; hidden before as w2");
    }

    @Test
    void showForAnotherFeatureChangesNothing() {
        NameReview other = review("Q1\tw2\t\ta stir\t\t\t\tshow\tchecked");

        Result result = check(other, main(), tags("name", "Capitol Cider"), "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.NAMES_FIT);
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void decisionForThisPairWinsOverAHideForAnotherFeature() {
        // An array, because two strings would be taken as a name and a decision.
        NameReview both = review(new String[] {"Q1\tw1\t\ta stir\t\t\t\tshow\tchecked",
                "Q1\tw2\t\tCapitol Cider\t\t\t\thide\tchecked"});

        Result result = check(both, main(), tags("name", "a stir"), "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.CONFIRMED);
        assertThat(result.findings()).isEmpty();
    }

    /** A decision that no main link takes up would otherwise be lost without a word. */
    @Test
    void countsTheDecisionsThatMatchNoMainLink() {
        NameReview decisions = review("Q1\tw1\t\ta stir\t\t\t\tshow\tchecked",
                "Q1\tw999\t\ta stir\t\t\t\thide\tchecked", "Q2\tw1\t\ta stir\t\t\t\thide\tchecked");
        OsmLink notMain = new OsmLink(new LinkKey("Q2", "w1"), sorted(FoundBy.OSM_TAG), false, 1.0, null, null);

        assertThat(checker(decisions).unmatchedDecisions(List.of(main(), notMain))).isEqualTo(2);
    }

    @Test
    void everyDecisionMatchesAMainLink() {
        assertThat(checker(review("a stir", "show")).unmatchedDecisions(List.of(main()))).isZero();
    }

    @Test
    void anyOfOurNamesAndTheirCurrentNamesCanFit() {
        Result result = check(review(), main(), tags("name", "a stir", "alt_name", "Cider House Invented"),
                "Capitol", "Invented Cider House");

        assertThat(result.check()).isEqualTo(VisitCheck.NAMES_FIT);
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void regionWordsDoNotTell() {
        // "house" is generic here, so without the region word only "seattle" is left to fit.
        assertThat(check(review(), main(), tags("name", "Seattle Cider"), "Seattle House").check())
                .isEqualTo(VisitCheck.TO_REVIEW);
    }

    @Test
    void regionWordsDoNotMakeAnOldNameFit() {
        assertThat(check(review(), main(), tags("name", "a stir", "old_name", "Seattle Cider"), "Seattle House")
                .details()).containsExactly(
                "ours \"Seattle House\", OpenStreetMap \"a stir\"; named by both; 1 m apart");
    }

    @Test
    void featureWithoutANameGoesToReview() {
        Result result = check(review(), main(), tags(), "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.TO_REVIEW);
        assertThat(result.details()).containsExactly(
                "ours \"Capitol Cider\", OpenStreetMap no name; named by both; 1 m apart");
    }

    @Test
    void placeWithoutNamesGoesToReview() {
        Result result = check(review(), main(), tags("name", "Capitol Cider"));

        assertThat(result.check()).isEqualTo(VisitCheck.TO_REVIEW);
        assertThat(result.details()).containsExactly(
                "ours no name, OpenStreetMap \"Capitol Cider\"; named by both; 1 m apart");
    }

    @Test
    void oldNameAloneGoesToReview() {
        Result result = check(review(), main(), tags("name", "a stir", "old_name", "Capitol Cider"),
                "Capitol Cider");

        assertThat(result.check()).isEqualTo(VisitCheck.TO_REVIEW);
    }

    @Test
    void agreementNeverShowsByItself() {
        OsmLink link = link(true, 0.0, FoundBy.WIKIDATA_CLAIM, FoundBy.OSM_TAG);

        assertThat(check(review(), link, tags("name", "a stir"), "Capitol Cider").check())
                .isEqualTo(VisitCheck.TO_REVIEW);
    }

    @Test
    void linkThatIsNotMainIsNotChecked() {
        OsmLink link = link(false, 1.0, FoundBy.OSM_TAG).withVisitCheck(VisitCheck.NAMES_FIT);

        Result result = check(review(), link, tags("name", "a stir"), "Capitol Cider");

        assertThat(result.check()).isNull();
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void featureWithoutVisitInfoIsNotChecked() {
        SortedMap<String, String> tags = new TreeMap<>(Map.of("name", "a stir", "opening_hours", "24/7"));

        Result result = check(review("a stir", "show"), main(), tags, "Capitol Cider");

        assertThat(result.check()).isNull();
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void findingTellsBothSignals() {
        Result result = check(review(), link(true, 1.4, FoundBy.WIKIDATA_CLAIM, FoundBy.OSM_TAG),
                tags("name", "a stir", "old_name", "Capitol Cider"), "Capitol Cider");

        assertThat(result.findings()).containsExactly(new OsmFinding(KEY, FindingKind.NAME_MISMATCH,
                "ours \"Capitol Cider\", OpenStreetMap \"a stir\"; named by both; 1 m apart; the old name fits"));
    }

    @Test
    void findingSaysWhoNamedThePairAndThatTheDistanceIsUnknown() {
        assertThat(check(review(), link(true, null, FoundBy.WIKIDATA_CLAIM), tags("name", "a stir"), "Cider")
                .details()).containsExactly(
                "ours \"Cider\", OpenStreetMap \"a stir\"; named by Wikidata only; distance unknown");
        assertThat(check(review(), link(true, 1234.5, FoundBy.OSM_TAG), tags("name", "a stir"), "Cider")
                .details()).containsExactly(
                "ours \"Cider\", OpenStreetMap \"a stir\"; named by OpenStreetMap only; 1235 m apart");
    }

    @Test
    void keepsLinksInOrderAndSortsAllFindings() {
        OsmLink first = new OsmLink(new LinkKey("Q2", "w1"), sorted(FoundBy.OSM_TAG), true, 1.0, null, null);
        OsmLink second = new OsmLink(new LinkKey("Q1", "w1"), sorted(FoundBy.OSM_TAG), true, 1.0, null, null);
        OsmFinding later = new OsmFinding(new LinkKey("Q3", "w9"), FindingKind.CLAIM_NOT_FOUND, "gone");
        OsmFinding samePair = new OsmFinding(new LinkKey("Q2", "w1"), FindingKind.POINT_OUTSIDE_OUTLINE, "out");

        LinkResult result = checker(review()).check(
                new LinkResult(List.of(first, second), List.of(samePair, later)),
                Map.of("w1", feature(tags("name", "a stir"))), Map.of(), REGION_WORDS);

        assertThat(result.links()).extracting(OsmLink::key).containsExactly(first.key(), second.key());
        assertThat(result.findings()).extracting(f -> f.key().qid() + " " + f.kind()).containsExactly(
                "Q1 NAME_MISMATCH", "Q2 POINT_OUTSIDE_OUTLINE", "Q2 NAME_MISMATCH", "Q3 CLAIM_NOT_FOUND");
    }

    // --- helpers ---------------------------------------------------------------------------------

    private record Result(VisitCheck check, List<OsmFinding> findings) {

        List<String> details() {
            return findings.stream().map(OsmFinding::detail).toList();
        }
    }

    /** Checks one link to the feature w1, which has a website unless the tags say otherwise. */
    private static Result check(NameReview review, OsmLink link, SortedMap<String, String> tags,
            String... ourNames) {
        Map<String, List<String>> names =
                ourNames.length == 0 ? Map.of() : Map.of(link.key().qid(), List.of(ourNames));
        LinkResult result = checker(review).check(new LinkResult(List.of(link), List.of()),
                Map.of("w1", feature(tags)), names, REGION_WORDS);
        return new Result(result.links().getFirst().visitCheck(), result.findings());
    }

    private static VisitChecker checker(NameReview review) {
        return new VisitChecker(new NameCheck(properties(null)), review);
    }

    private static OsmProperties properties(ByteArrayResource nameReview) {
        return new OsmProperties(Path.of("cache"), Duration.ofMinutes(1), List.of("filter"), Duration.ofMinutes(1),
                10000, 250, Set.of("house"), nameReview);
    }

    /** A file with one decision about {@link #KEY}. */
    private static NameReview review(String osmName, String decision) {
        return review("Q1\tw1\t\t" + osmName + "\t\t\t\t" + decision + "\tchecked");
    }

    private static NameReview review(String... rows) {
        String content = String.join("\n", HEADER, String.join("\n", rows));
        return new NameReview(properties(new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8))));
    }

    /** Visit info comes from the website, so that a test only has to say what differs. */
    private static SortedMap<String, String> tags(String... keysAndValues) {
        SortedMap<String, String> tags = new TreeMap<>();
        tags.put("website", "https://example.org/");
        for (int i = 0; i < keysAndValues.length; i += 2) {
            tags.put(keysAndValues[i], keysAndValues[i + 1]);
        }
        return tags;
    }

    private static OsmFeature feature(SortedMap<String, String> tags) {
        return new OsmFeature("w1", OsmType.WAY, 1, 1, tags, Shape.NONE, null, "{}");
    }

    private static OsmLink main() {
        return link(true, 1.0, FoundBy.WIKIDATA_CLAIM, FoundBy.OSM_TAG);
    }

    private static OsmLink link(boolean main, Double distanceM, FoundBy... sides) {
        return new OsmLink(KEY, sorted(sides), main, distanceM, null, null);
    }

    private static TreeSet<FoundBy> sorted(FoundBy... sides) {
        return new TreeSet<>(List.of(sides));
    }
}
