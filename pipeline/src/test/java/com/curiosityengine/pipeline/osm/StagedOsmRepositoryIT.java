package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.pipeline.graph.StagingFixtures;
import com.curiosityengine.pipeline.raw.RawOsmRepository;
import com.curiosityengine.pipeline.run.PipelineRunRepository;
import com.curiosityengine.pipeline.support.PostgresTestBase;
import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

class StagedOsmRepositoryIT extends PostgresTestBase {

    private static final String REGION = "osm-test";
    private static final String OTHER_REGION = "osm-test-other";
    private static final String BLOCK = outline("-122.31");
    /** The same block with one corner moved by about a centimetre. */
    private static final String MOVED_BLOCK = outline("-122.3100001");

    @Autowired StagedOsmRepository repo;
    @Autowired RawOsmRepository raw;
    @Autowired PipelineRunRepository runs;
    @Autowired JdbcClient jdbc;

    private StagingFixtures staging;
    private long run1;
    private long run2;
    private long extract1;
    private long extract2;

    @BeforeEach
    void setUp() {
        staging = new StagingFixtures(jdbc);
        staging.clearAll();
        run1 = runs.start("enrich-osm", REGION);
        run2 = runs.start("enrich-osm", REGION);
        extract1 = extract(REGION, "261201", run1);
        extract2 = extract(REGION, "261208", run2);
    }

    @Test
    void replaceStoresFeaturesAndLinks() {
        place("Q1", REGION);
        place("Q2", REGION);
        OsmFeature library = feature("w10", BLOCK, Map.of(
                "name", "Invented Library", "opening_hours", "Mo-Fr 09:00-17:00", "website", "https://example.org/lib",
                "wheelchair", "limited", "addr:housenumber", "12", "addr:street", "Made-up Street", "addr:unit", "B",
                "addr:city", "Nowhere", "addr:state", "WA", "addr:postcode", "00000"));
        OsmFeature stream = feature("r20", null, Map.of());
        OsmFeature unlinked = feature("n30", "{\"type\":\"Point\",\"coordinates\":[-122.3,47.6]}", Map.of());

        int changed = repo.replace(REGION, extract1, byId(library, stream, unlinked), List.of(
                new OsmLink(key("Q1", "w10"), foundBy(FoundBy.WIKIDATA_CLAIM, FoundBy.OSM_TAG), true, 12.5, null, null),
                new OsmLink(key("Q1", "r20"), foundBy(FoundBy.OSM_TAG), false, null, null, null),
                new OsmLink(key("Q2", "w10"), foundBy(FoundBy.WIKIDATA_CLAIM), false, 0.0,
                        FindingKind.ID_DISAGREEMENT, null)), run1);

        assertThat(changed).as("two features and three links").isEqualTo(5);
        assertThat(rows("""
                select concat_ws('|', feature_id, osm_type, osm_id, version, name, opening_hours, website, wheelchair,
                                 addr_housenumber, addr_street, addr_unit, addr_city, addr_state, addr_postcode)
                from staging.osm_feature""")).containsExactlyInAnyOrder(
                "w10|way|10|3|Invented Library|Mo-Fr 09:00-17:00|https://example.org/lib|limited"
                        + "|12|Made-up Street|B|Nowhere|WA|00000",
                "r20|relation|20|3");
        assertThat(rows("""
                select concat_ws('|', feature_id, coalesce(ST_AsText(geom), 'no shape'), ST_SRID(geom), license,
                                 extract_id = %d, source_run_id = %d)
                from staging.osm_feature""".formatted(extract1, run1))).containsExactlyInAnyOrder(
                "w10|MULTIPOLYGON(((-122.31 47.6,-122.3 47.6,-122.3 47.61,-122.31 47.61,-122.31 47.6)))|4326"
                        + "|ODbL-1.0|t|t",
                "r20|no shape|ODbL-1.0|t|t");
        assertThat(rows("""
                select concat_ws('|', qid, feature_id, found_by, is_main, coalesce(distance_m::text, 'no distance'),
                                 held_back_reason, license, source_run_id = %d)
                from staging.osm_link""".formatted(run1))).containsExactlyInAnyOrder(
                "Q1|w10|{wikidata_claim,osm_tag}|t|12.5|ODbL-1.0|t",
                "Q1|r20|{osm_tag}|f|no distance|ODbL-1.0|t",
                "Q2|w10|{wikidata_claim}|f|0|id_disagreement|ODbL-1.0|t");
        assertThat(currentExtract(REGION)).isEqualTo(extract1);
    }

    @Test
    void sameDataAgainChangesNothing() {
        place("Q1", REGION);
        Map<String, OsmFeature> features = byId(feature("w10", BLOCK, Map.of("name", "Invented")),
                feature("r20", null, Map.of()));
        List<OsmLink> links = List.of(
                new OsmLink(key("Q1", "w10"), foundBy(FoundBy.WIKIDATA_CLAIM, FoundBy.OSM_TAG), true,
                        1234.56789123 / 7, null, null),
                new OsmLink(key("Q1", "r20"), foundBy(FoundBy.OSM_TAG), false, null, null, null));
        repo.replace(REGION, extract1, features, links, run1);
        jdbc.sql("update staging.osm_feature set updated_at = now() - interval '1 day'").update();
        jdbc.sql("update staging.osm_link set updated_at = now() - interval '1 day'").update();
        List<String> featuresBefore = rows("select f::text from staging.osm_feature f order by 1");
        List<String> linksBefore = rows("select l::text from staging.osm_link l order by 1");

        assertThat(repo.replace(REGION, extract2, features, links, run2)).isZero();

        // The rows hold extract_id, source_run_id and updated_at, so equal rows mean all three were kept.
        assertThat(rows("select f::text from staging.osm_feature f order by 1")).isEqualTo(featuresBefore);
        assertThat(rows("select l::text from staging.osm_link l order by 1")).isEqualTo(linksBefore);
        assertThat(currentExtract(REGION)).as("the newer snapshot was read").isEqualTo(extract2);
    }

    @Test
    void movedOutlineIsAChange() {
        place("Q1", REGION);
        List<OsmLink> links = List.of(main("Q1", "w10"));
        repo.replace(REGION, extract1, byId(feature("w10", BLOCK, Map.of())), links, run1);

        // The version is the same: OpenStreetMap does not raise it when only a corner moves.
        assertThat(repo.replace(REGION, extract2, byId(feature("w10", MOVED_BLOCK, Map.of())), links, run2))
                .as("the feature, not its link").isEqualTo(1);

        assertThat(jdbc.sql("""
                select ST_XMin(geom) as west, extract_id, source_run_id from staging.osm_feature""")
                .query().singleRow())
                .containsEntry("west", -122.3100001)
                .containsEntry("extract_id", extract2)
                .containsEntry("source_run_id", run2);
        assertThat(rows("select source_run_id::text from staging.osm_link")).containsExactly("" + run1);
    }

    @Test
    void valueThatAppearsAndDisappearsIsAChange() {
        place("Q1", REGION);
        LinkKey link = key("Q1", "w10");
        OsmFeature closed = feature("w10", BLOCK, Map.of());
        OsmFeature open = feature("w10", BLOCK, Map.of("opening_hours", "24/7"));
        // Only the reason differs, because any other difference would hide a comparison that fails on null.
        OsmLink shown = new OsmLink(link, foundBy(FoundBy.OSM_TAG), false, 20_000.0, null, null);
        OsmLink heldBack = new OsmLink(link, foundBy(FoundBy.OSM_TAG), false, 20_000.0, FindingKind.TOO_FAR, null);
        String values = """
                select concat_ws('|', coalesce(f.opening_hours, 'no hours'), coalesce(l.held_back_reason, 'shown'))
                from staging.osm_feature f join staging.osm_link l on l.feature_id = f.feature_id""";

        assertThat(repo.replace(REGION, extract1, byId(closed), List.of(shown), run1)).isEqualTo(2);
        assertThat(rows(values)).containsExactly("no hours|shown");

        assertThat(repo.replace(REGION, extract2, byId(open), List.of(heldBack), run2)).isEqualTo(2);
        assertThat(rows(values)).containsExactly("24/7|too_far");

        assertThat(repo.replace(REGION, extract2, byId(closed), List.of(shown), run2)).isEqualTo(2);
        assertThat(rows(values)).containsExactly("no hours|shown");
    }

    @Test
    void writesTheCheck() {
        place("Q1", REGION);
        Map<String, OsmFeature> features = byId(feature("w10", BLOCK, Map.of()), feature("w20", BLOCK, Map.of()),
                feature("w30", BLOCK, Map.of()), feature("w40", BLOCK, Map.of()), feature("w50", BLOCK, Map.of()));
        place("Q2", REGION);
        place("Q3", REGION);
        place("Q4", REGION);
        place("Q5", REGION);

        repo.replace(REGION, extract1, features, List.of(
                main("Q1", "w10").withVisitCheck(VisitCheck.NAMES_FIT),
                main("Q2", "w20").withVisitCheck(VisitCheck.CONFIRMED),
                main("Q3", "w30").withVisitCheck(VisitCheck.TO_REVIEW),
                main("Q4", "w40").withVisitCheck(VisitCheck.REJECTED),
                main("Q5", "w50")), run1);

        assertThat(rows("""
                select concat_ws('|', qid, coalesce(visit_check, 'not checked')) from staging.osm_link
                order by 1""")).containsExactly(
                "Q1|names_fit", "Q2|confirmed", "Q3|to_review", "Q4|rejected", "Q5|not checked");
    }

    @Test
    void linkThatIsNotMainCannotHaveACheck() {
        place("Q1", REGION);
        repo.replace(REGION, extract1, byId(feature("w10", BLOCK, Map.of())), List.of(other("Q1", "w10")), run1);

        assertThatThrownBy(() -> jdbc.sql("update staging.osm_link set visit_check = 'names_fit'").update())
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("osm_link_checks_main_only");
    }

    @Test
    void changedCheckIsAChange() {
        place("Q1", REGION);
        Map<String, OsmFeature> features = byId(feature("w10", BLOCK, Map.of()));
        OsmLink unchecked = main("Q1", "w10");
        repo.replace(REGION, extract1, features, List.of(unchecked), run1);
        String check = "select coalesce(visit_check, 'not checked') from staging.osm_link";

        // From null to a value, from one value to another, and back.
        assertThat(repo.replace(REGION, extract2, features,
                List.of(unchecked.withVisitCheck(VisitCheck.NAMES_FIT)), run2)).isEqualTo(1);
        assertThat(rows(check)).containsExactly("names_fit");
        assertThat(repo.replace(REGION, extract2, features,
                List.of(unchecked.withVisitCheck(VisitCheck.REJECTED)), run2)).isEqualTo(1);
        assertThat(rows(check)).containsExactly("rejected");
        assertThat(repo.replace(REGION, extract2, features, List.of(unchecked), run2)).isEqualTo(1);
        assertThat(rows(check)).containsExactly("not checked");
    }

    @Test
    void placeNamesDropTheParentheses() {
        place("Q1", REGION);
        staging.wikipediaTitle("Q1", "Broadway Theatre (Tacoma, Washington)");
        place("Q2", REGION);
        staging.wikipediaTitle("Q2", "Label Q2 (Seattle)"); // the label once the parentheses are gone
        place("Q3", REGION);
        place("Q4", REGION);
        staging.wikipediaTitle("Q4", "(Untitled)"); // nothing is left of it
        place("Q5", REGION);
        staging.wikipediaTitle("Q5", "The (Old) Mill"); // only a last part is dropped
        place("Q6", REGION);
        staging.retire("Q6");
        place("Q7", OTHER_REGION);

        assertThat(repo.placeNames(REGION)).isEqualTo(Map.of(
                "Q1", List.of("Label Q1", "Broadway Theatre"),
                "Q2", List.of("Label Q2"),
                "Q3", List.of("Label Q3"),
                "Q4", List.of("Label Q4"),
                "Q5", List.of("Label Q5", "The (Old) Mill")));
    }

    @Test
    void mainFeatureCanMoveToAnotherLink() {
        place("Q1", REGION);
        Map<String, OsmFeature> features = byId(feature("w10", BLOCK, Map.of()), feature("w20", BLOCK, Map.of()));
        repo.replace(REGION, extract1, features, List.of(main("Q1", "w10"), other("Q1", "w20")), run1);

        // Both directions, so that one of them marks the new main link before it unmarks the old one.
        assertThat(repo.replace(REGION, extract2, features, List.of(other("Q1", "w10"), main("Q1", "w20")), run2))
                .isEqualTo(2);
        assertThat(rows("select feature_id from staging.osm_link where is_main")).containsExactly("w20");
        assertThat(repo.replace(REGION, extract2, features, List.of(main("Q1", "w10"), other("Q1", "w20")), run2))
                .isEqualTo(2);
        assertThat(rows("select feature_id from staging.osm_link where is_main")).containsExactly("w10");
    }

    @Test
    void obsoleteLinksAndFeaturesAreDeleted() {
        place("Q1", REGION);
        place("Q2", REGION);
        place("Q3", REGION);
        Map<String, OsmFeature> features = byId(feature("w10", BLOCK, Map.of()), feature("w20", BLOCK, Map.of()),
                feature("w30", BLOCK, Map.of()));
        repo.replace(REGION, extract1, features,
                List.of(main("Q1", "w10"), other("Q1", "w20"), main("Q2", "w10"), main("Q3", "w30")), run1);
        staging.retire("Q3");

        assertThat(repo.replace(REGION, extract2, features, List.of(main("Q1", "w10")), run2))
                .as("deletions are not counted").isZero();

        assertThat(links()).as("also the link of the place retired since").containsExactly("Q1-w10");
        assertThat(featureIds()).containsExactly("w10");
    }

    @Test
    void featureUsedByAnotherRegionSurvives() {
        place("Q1", REGION);
        place("Q2", OTHER_REGION);
        Map<String, OsmFeature> features = byId(feature("w10", BLOCK, Map.of()), feature("w20", BLOCK, Map.of()));
        long otherExtract = extract(OTHER_REGION, "261201", run1);
        repo.replace(OTHER_REGION, otherExtract, features, List.of(main("Q2", "w10")), run1);
        repo.replace(REGION, extract1, features, List.of(main("Q1", "w10"), other("Q1", "w20")), run1);

        repo.replace(REGION, extract2, Map.of(), List.of(), run2);

        assertThat(links()).containsExactly("Q2-w10");
        assertThat(featureIds()).containsExactly("w10");
        assertThat(currentExtract(REGION)).isEqualTo(extract2);
        assertThat(currentExtract(OTHER_REGION)).isEqualTo(otherExtract);
    }

    @Test
    void retiredPlacesAreNotCurrent() {
        place("Q1", REGION);
        staging.osmClaim("Q1", "w10");
        staging.osmClaim("Q1", "r20");
        place("Q2", REGION);
        place("Q3", REGION);
        staging.osmClaim("Q3", "w30");
        place("Q4", OTHER_REGION);
        repo.replace(REGION, extract1, byId(feature("w10", BLOCK, Map.of())),
                List.of(main("Q1", "w10"), main("Q3", "w10")), run1);

        staging.retire("Q3");

        assertThat(repo.currentPlaces(REGION)).isEqualTo(Map.of("Q1", Set.of("w10", "r20"), "Q2", Set.of()));
        assertThat(repo.shownPlaceCount(REGION)).isEqualTo(1);
    }

    @Test
    void heldBackLinksDoNotCountAsShown() {
        place("Q1", REGION);
        place("Q2", REGION);
        place("Q3", REGION);
        place("Q4", OTHER_REGION);
        Map<String, OsmFeature> features = byId(feature("w10", BLOCK, Map.of()), feature("w20", BLOCK, Map.of()));
        repo.replace(REGION, extract1, features, List.of(
                main("Q1", "w10"), other("Q1", "w20"),
                heldBack("Q2", "w10"),
                heldBack("Q3", "w10"), main("Q3", "w20")), run1);
        repo.replace(OTHER_REGION, extract(OTHER_REGION, "261201", run1), features, List.of(main("Q4", "w10")), run1);

        assertThat(repo.shownPlaceCount(REGION)).as("Q1 once, and Q3").isEqualTo(2);
    }

    @Test
    void failureInsideReplaceChangesNothing() {
        place("Q1", REGION);
        place("Q2", REGION);
        repo.replace(REGION, extract1, byId(feature("w10", BLOCK, Map.of()), feature("w20", BLOCK, Map.of())),
                List.of(main("Q1", "w10"), main("Q2", "w20")), run1);
        List<String> before = everything();

        // Two main features are only noticed at commit, so by then every other write has been done.
        assertThatThrownBy(() -> repo.replace(REGION, extract2,
                byId(feature("w10", MOVED_BLOCK, Map.of()), feature("w30", BLOCK, Map.of())),
                List.of(main("Q1", "w10"), main("Q1", "w30")), run2))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("osm_link_one_main");

        assertThat(everything()).isEqualTo(before);
    }

    @Test
    void linkWithoutItsFeatureIsRejected() {
        place("Q1", REGION);

        assertThatThrownBy(() -> repo.replace(REGION, extract1, Map.of(), List.of(main("Q1", "w10")), run1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("w10");
    }

    @Test
    void writesMoreThanOneBatch() {
        place("Q1", REGION);
        List<OsmFeature> features = new ArrayList<>();
        List<OsmLink> links = new ArrayList<>();
        IntStream.rangeClosed(1, 501).forEach(i -> {
            features.add(feature("n" + i, "{\"type\":\"Point\",\"coordinates\":[-122.3,47.6]}", Map.of()));
            links.add(other("Q1", "n" + i));
        });
        Map<String, OsmFeature> byId = byId(features.toArray(OsmFeature[]::new));

        assertThat(repo.replace(REGION, extract1, byId, links, run1)).isEqualTo(1002);
        assertThat(links()).hasSize(501);
        assertThat(repo.replace(REGION, extract2, byId, links, run2)).isZero();
    }

    private void place(String qid, String region) {
        staging.place(qid, 47.605, -122.305, run1);
        jdbc.sql("update staging.place set region_code = :r where qid = :q").param("r", region).param("q", qid)
                .update();
    }

    private long extract(String region, String date, long runId) {
        Instant at = Instant.parse("2026-12-01T21:00:00Z");
        return raw.recordExtract(region, URI.create("https://download.example.org/staged-" + date + ".osm.pbf"),
                "aaa", at, at, runId);
    }

    private static OsmFeature feature(String id, String geometry, Map<String, String> tags) {
        OsmType type = switch (id.charAt(0)) {
            case 'n' -> OsmType.NODE;
            case 'w' -> OsmType.WAY;
            default -> OsmType.RELATION;
        };
        Shape shape = geometry == null ? Shape.NONE : type == OsmType.NODE ? Shape.POINT : Shape.AREA;
        return new OsmFeature(id, type, Long.parseLong(id.substring(1)), 3, new TreeMap<>(tags), shape, geometry,
                "{}");
    }

    /** A block 0.01 degrees on each side, with its south-west corner at the given longitude. */
    private static String outline(String west) {
        return "{\"type\":\"MultiPolygon\",\"coordinates\":[[[[" + west + ",47.6],[-122.3,47.6],[-122.3,47.61],"
                + "[-122.31,47.61],[" + west + ",47.6]]]]}";
    }

    private static Map<String, OsmFeature> byId(OsmFeature... features) {
        return Arrays.stream(features).collect(Collectors.toMap(OsmFeature::featureId, f -> f, (a, b) -> a,
                HashMap::new));
    }

    private static OsmLink main(String qid, String featureId) {
        return new OsmLink(key(qid, featureId), foundBy(FoundBy.OSM_TAG), true, 0.0, null, null);
    }

    private static OsmLink other(String qid, String featureId) {
        return new OsmLink(key(qid, featureId), foundBy(FoundBy.OSM_TAG), false, 0.0, null, null);
    }

    private static OsmLink heldBack(String qid, String featureId) {
        return new OsmLink(key(qid, featureId), foundBy(FoundBy.OSM_TAG), false, 20_000.0, FindingKind.TOO_FAR, null);
    }

    private static LinkKey key(String qid, String featureId) {
        return new LinkKey(qid, featureId);
    }

    private static TreeSet<FoundBy> foundBy(FoundBy... sides) {
        return new TreeSet<>(List.of(sides));
    }

    private long currentExtract(String region) {
        return jdbc.sql("select extract_id from staging.osm_extract where region_code = :r and license = 'ODbL-1.0'")
                .param("r", region).query(Long.class).single();
    }

    private List<String> links() {
        return rows("select qid || '-' || feature_id from staging.osm_link order by 1");
    }

    private List<String> featureIds() {
        return rows("select feature_id from staging.osm_feature order by 1");
    }

    private List<String> everything() {
        return rows("""
                select f::text from staging.osm_feature f
                union all select l::text from staging.osm_link l
                union all select e::text from staging.osm_extract e
                order by 1""");
    }

    private List<String> rows(String sql) {
        return jdbc.sql(sql).query(String.class).list();
    }
}
