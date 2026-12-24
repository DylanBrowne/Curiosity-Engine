package com.curiosityengine.pipeline.staging;

import static com.curiosityengine.pipeline.wikidata.FakeWikidataServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.curiosityengine.pipeline.staging.ParseResult.Parsed;
import com.curiosityengine.pipeline.staging.ParseResult.Rejected;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(OutputCaptureExtension.class)
class WikidataPlaceParserTest {

    private final WikidataPlaceParser parser = new WikidataPlaceParser(JsonMapper.builder().build());

    @Test
    void parsesCompletePlace() {
        ParseResult result = parser.parse(fixture("entity-Q5317-space-needle.json"));

        StagedPlace place = ((Parsed) result).place();
        assertThat(place.qid()).isEqualTo("Q5317");
        assertThat(place.label()).isEqualTo("Space Needle");
        assertThat(place.labelLang()).isEqualTo("en");
        assertThat(place.description()).isEqualTo("observation tower in Seattle, Washington, United States");
        assertThat(place.latitude()).isCloseTo(47.6204, within(1e-4));
        assertThat(place.longitude()).isCloseTo(-122.3491, within(1e-4));
        assertThat(place.instanceOf()).contains("Q1440300");
        assertThat(place.wikipediaEnTitle()).isEqualTo("Space Needle");
        assertThat(place.osmClaims()).isEmpty();
        assertThat(place.imageFile()).isEqualTo("Seattle, October 6, 2023 - 60.jpg");
    }

    @Test
    void imageFileFromPreferredP18() {
        String claims = ",\"P18\":[" + file("normal", "Old.jpg") + "," + file("preferred", "New photo.jpg") + "]";

        assertThat(parsePlace(claims).imageFile()).isEqualTo("New photo.jpg");
    }

    @Test
    void imageFileNullWhenAbsentOrDeprecated() {
        assertThat(parsePlace("").imageFile()).isNull();
        assertThat(parsePlace(",\"P18\":[" + file("deprecated", "Bad.jpg") + "]").imageFile()).isNull();
    }

    @Test
    void imageFileIgnoresStatementWithoutStringValue() {
        String somevalue = "{\"mainsnak\":{\"snaktype\":\"somevalue\",\"property\":\"P18\"},\"rank\":\"normal\"}";

        assertThat(parsePlace(",\"P18\":[" + somevalue + "," + file("normal", "Ok.jpg") + "]").imageFile())
                .isEqualTo("Ok.jpg");
    }

    @Test
    void readsOsmRelationId() {
        String json = entity("Q10", """
                {"en":{"language":"en","value":"Lake"}}""", coord("normal", 47.5, -122.2), """
                ,"P402":[{"mainsnak":{"snaktype":"value","property":"P402","datavalue":{"value":"237385",
                     "type":"string"}},
                    "rank":"normal"}]""");

        assertThat(((Parsed) parser.parse(json)).place().osmClaims()).containsExactly("r237385");
    }

    @Test
    void osmClaimsFromAllThreeProperties() {
        String claims = ",\"P11693\":[" + string("P11693", "3", "normal") + "],"
                + "\"P10689\":[" + string("P10689", "2", "normal") + "],"
                + "\"P402\":[" + string("P402", "1", "normal") + "]";

        assertThat(parsePlace(claims).osmClaims()).containsExactly("r1", "w2", "n3");
    }

    @Test
    void preferredOsmClaimsReplaceNormalOnes() {
        String claims = ",\"P402\":[" + string("P402", "1", "normal") + "," + string("P402", "2", "preferred") + ","
                + string("P402", "3", "deprecated") + "]";

        assertThat(parsePlace(claims).osmClaims()).containsExactly("r2");
    }

    @Test
    void severalNormalOsmClaimsAreAllKept() {
        String claims = ",\"P10689\":[" + string("P10689", "5", "normal") + "," + string("P10689", "4", "normal") + ","
                + string("P10689", "5", "normal") + "]";

        assertThat(parsePlace(claims).osmClaims()).containsExactly("w5", "w4");
    }

    @Test
    void osmClaimThatIsNotANumberIsIgnored(CapturedOutput output) {
        String number = "{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"P11693\","
                + "\"datavalue\":{\"value\":7}},\"rank\":\"normal\"}";
        String claims = ",\"P402\":[" + string("P402", "12a", "normal") + "," + string("P402", "0", "normal") + "],"
                + "\"P10689\":[" + string("P10689", " 7", "normal") + ","
                + string("P10689", "1234567890123456789", "normal") + "],"
                + "\"P11693\":[" + number + "]";

        assertThat(parsePlace(claims).osmClaims()).isEmpty();
        assertThat(output).contains("Q9: ignoring P402 value \"12a\"", "Q9: ignoring P402 value \"0\"",
                "Q9: ignoring P10689 value \" 7\"", "Q9: ignoring P10689 value \"1234567890123456789\"",
                "Q9: ignoring P11693 value 7");
    }

    @Test
    void placeExternalIds() {
        String claims = ",\"P3847\":[" + string("P3847", "club-17", "normal") + "],"
                + "\"P982\":[" + string("P982", AREA, "normal") + "],"
                + "\"P1004\":[" + string("P1004", VENUE, "normal") + "," + string("P1004", OTHER_VENUE, "normal") + ","
                + string("P1004", VENUE, "normal") + "]";

        assertThat(parsePlace(claims).externalIds()).containsExactly(new ExternalId("P1004", VENUE),
                new ExternalId("P1004", OTHER_VENUE), new ExternalId("P982", AREA), new ExternalId("P3847", "club-17"));
    }

    @Test
    void malformedMusicBrainzIdIsIgnored(CapturedOutput output) {
        String claims = ",\"P1004\":[" + string("P1004", "not-a-uuid", "normal") + ","
                + string("P1004", VENUE.toUpperCase(Locale.ROOT), "normal") + "],"
                + "\"P982\":[" + string("P982", AREA + "/x", "normal") + "],"
                + "\"P3847\":[" + string("P3847", "two words", "normal") + "]";

        assertThat(parsePlace(claims).externalIds()).isEmpty();
        assertThat(output).contains("Q9: ignoring P1004 value \"not-a-uuid\"",
                "Q9: ignoring P1004 value \"" + VENUE.toUpperCase(Locale.ROOT) + "\"",
                "Q9: ignoring P982 value \"" + AREA + "/x\"", "Q9: ignoring P3847 value \"two words\"");
    }

    @Test
    void fallsBackToAnyLabel() {
        String mulOnly = entity("Q11", """
                {"de":{"language":"de","value":"Turm"},"mul":{"language":"mul","value":"Tower Mul"}}""",
                coord("normal", 47.0, -122.0), "");
        String germanOnly = entity("Q12", """
                {"de":{"language":"de","value":"Turm"}}""", coord("normal", 47.0, -122.0), "");

        StagedPlace mul = ((Parsed) parser.parse(mulOnly)).place();
        assertThat(mul.label()).isEqualTo("Tower Mul");
        assertThat(mul.labelLang()).isEqualTo("mul");
        StagedPlace de = ((Parsed) parser.parse(germanOnly)).place();
        assertThat(de.label()).isEqualTo("Turm");
        assertThat(de.labelLang()).isEqualTo("de");
    }

    @Test
    void rejectsWithoutLabel() {
        ParseResult result = parser.parse(entity("Q13", "{}", coord("normal", 47.0, -122.0), ""));

        assertThat(result).isEqualTo(new Rejected("Q13", "no label"));
    }

    @Test
    void rejectsWithoutCoordinates() {
        String json = entity("Q14", """
                {"en":{"language":"en","value":"Nowhere"}}""", "", "");

        assertThat(parser.parse(json)).isEqualTo(new Rejected("Q14", "no coordinates"));
    }

    @Test
    void prefersPreferredRankCoordinate() {
        String json = entity("Q15", """
                {"en":{"language":"en","value":"Moved"}}""",
                coord("normal", 10.0, 10.0) + "," + coord("preferred", 20.0, 20.0), "");

        StagedPlace place = ((Parsed) parser.parse(json)).place();
        assertThat(place.latitude()).isEqualTo(20.0);
        assertThat(place.longitude()).isEqualTo(20.0);
    }

    @Test
    void ignoresDeprecatedCoordinate() {
        String deprecatedOnly = entity("Q16", """
                {"en":{"language":"en","value":"Old"}}""", coord("deprecated", 1.0, 1.0), "");
        String deprecatedThenNormal = entity("Q17", """
                {"en":{"language":"en","value":"Fixed"}}""",
                coord("deprecated", 1.0, 1.0) + "," + coord("normal", 2.0, 2.0), "");

        assertThat(parser.parse(deprecatedOnly)).isEqualTo(new Rejected("Q16", "no coordinates"));
        assertThat(((Parsed) parser.parse(deprecatedThenNormal)).place().latitude()).isEqualTo(2.0);
    }

    @Test
    void ignoresCoordinateWithoutValue() {
        String json = entity("Q18", """
                {"en":{"language":"en","value":"Unknown spot"}}""", """
                {"mainsnak":{"snaktype":"somevalue","property":"P625"},"rank":"normal"}""", "");

        assertThat(parser.parse(json)).isEqualTo(new Rejected("Q18", "no coordinates"));
    }

    @Test
    void preservesNonAsciiLabels() {
        String json = entity("Q19", """
                {"en":{"language":"en","value":"dᶻidᶻəlal̓ič"}}""", coord("normal", 47.6, -122.3), "");

        assertThat(((Parsed) parser.parse(json)).place().label()).isEqualTo("dᶻidᶻəlal̓ič");
    }

    @Test
    void firstNormalCoordinateWinsAmongSeveral() {
        String json = entity("Q20", """
                {"en":{"language":"en","value":"Twice listed"}}""",
                coord("normal", 1.0, 1.0) + "," + coord("normal", 2.0, 2.0), "");

        assertThat(((Parsed) parser.parse(json)).place().latitude()).isEqualTo(1.0);
    }

    @Test
    void rejectsCoordinateOnAnotherGlobe() {
        String json = entity("Q21", """
                {"en":{"language":"en","value":"Olympus Mons"}}""", coord("normal", 18.65, 226.2, MARS), "");

        assertThat(parser.parse(json)).isEqualTo(new Rejected("Q21", "invalid coordinates"));
    }

    @Test
    void skipsOffEarthPreferredCoordinateForEarthNormalOne() {
        // The review's scenario: a preferred Mars coordinate with longitude > 180 used to reach the
        // database check constraint and fail the whole run.
        String json = entity("Q22", """
                {"en":{"language":"en","value":"Namesake"}}""",
                coord("normal", 47.5, -122.2) + "," + coord("preferred", 18.65, 226.2, MARS), "");

        StagedPlace place = ((Parsed) parser.parse(json)).place();
        assertThat(place.latitude()).isEqualTo(47.5);
        assertThat(place.longitude()).isEqualTo(-122.2);
    }

    @Test
    void rejectsCoordinateWithoutLatitude() {
        String json = entity("Q23", """
                {"en":{"language":"en","value":"Half known"}}""", """
                {"mainsnak":{"snaktype":"value","property":"P625","datavalue":{"value":{"longitude":-122.0,
                    "globe":"http://www.wikidata.org/entity/Q2"},"type":"globecoordinate"}},
                    "rank":"normal"}""", "");

        assertThat(parser.parse(json)).isEqualTo(new Rejected("Q23", "invalid coordinates"));
    }

    @Test
    void rejectsOutOfRangeCoordinate() {
        String json = entity("Q24", """
                {"en":{"language":"en","value":"Beyond the pole"}}""", coord("normal", 95.0, -122.0), "");

        assertThat(parser.parse(json)).isEqualTo(new Rejected("Q24", "invalid coordinates"));
    }

    @Test
    void fallbackLabelLanguageIsAlphabeticalNotJsonOrder() {
        String json = entity("Q25", """
                {"fr":{"language":"fr","value":"Tour"},"de":{"language":"de","value":"Turm"}}""",
                coord("normal", 47.0, -122.0), "");

        assertThat(((Parsed) parser.parse(json)).place().labelLang()).isEqualTo("de");
    }

    @Test
    void extractsWhitelistedLinksWithTruthyRanks() {
        String claims = ",\"P84\":[" + item("P84", "Q2", "normal") + "," + item("P84", "Q1", "preferred") + "],"
                + "\"P149\":[" + item("P149", "Q3", "deprecated") + "],"
                + "\"P131\":[" + item("P131", "Q4", "normal") + "]";

        StagedPlace place = parsePlace(claims);

        assertThat(place.links()).containsExactly(new PlaceLink("P84", "Q1"));
    }

    @Test
    void usesNormalRankLinksWhenNoPreferredExists() {
        String claims = ",\"P84\":[" + item("P84", "Q2", "normal") + "," + item("P84", "Q2", "normal") + ","
                + item("P84", "Q3", "normal") + "]";

        assertThat(parsePlace(claims).links()).containsExactly(new PlaceLink("P84", "Q2"), new PlaceLink("P84", "Q3"));
    }

    @Test
    void ignoresSelfLinks() {
        String claims = ",\"P361\":[" + item("P361", "Q9", "normal") + "," + item("P361", "Q10", "normal") + "]";

        assertThat(parsePlace(claims).links()).containsExactly(new PlaceLink("P361", "Q10"));
    }

    @Test
    void ignoresSomevalueLinks() {
        String somevalue = "{\"mainsnak\":{\"snaktype\":\"somevalue\",\"property\":\"P84\"},\"rank\":\"normal\"}";

        assertThat(parsePlace(",\"P84\":[" + somevalue + "]").links()).isEmpty();
    }

    @Test
    void ignoresNonItemLinkTargets() {
        String property = "{\"mainsnak\":{\"snaktype\":\"value\",\"property\":\"P84\","
                + "\"datavalue\":{\"value\":{\"entity-type\":\"property\",\"id\":\"P31\"},"
                + "\"type\":\"wikibase-entityid\"}},\"rank\":\"normal\"}";

        assertThat(parsePlace(",\"P84\":[" + property + "," + item("P84", "Q2", "normal") + "]").links())
                .containsExactly(new PlaceLink("P84", "Q2"));
    }

    @Test
    void noLinksWhenNoWhitelistedClaims() {
        assertThat(parsePlace("").links()).isEmpty();
    }

    /** Parses a place with id Q9 and a valid coordinate plus the given extra claims fragment. */
    private StagedPlace parsePlace(String extraClaims) {
        String json = entity("Q9", "{\"en\":{\"language\":\"en\",\"value\":\"Place\"}}",
                coord("normal", 10.5, 10.5), extraClaims);
        return ((Parsed) parser.parse(json)).place();
    }

    private static String file(String rank, String name) {
        return """
                {"mainsnak":{"snaktype":"value","property":"P18","datavalue":{"value":"%s","type":"string"}},
                    "rank":"%s"}"""
                .formatted(name, rank);
    }

    private static String string(String property, String value, String rank) {
        return """
                {"mainsnak":{"snaktype":"value","property":"%s","datavalue":{"value":"%s","type":"string"}},
                    "rank":"%s"}"""
                .formatted(property, value, rank);
    }

    private static String item(String property, String target, String rank) {
        return """
                {"mainsnak":{"snaktype":"value","property":"%s","datavalue":{"value":{"entity-type":"item","id":"%s"},
                    "type":"wikibase-entityid"}},"rank":"%s"}"""
                .formatted(property, target, rank);
    }

    /** Builds a minimal entity: labels object, P625 statements (comma-joined), extra claims fragment. */
    static String entity(String qid, String labels, String p625Statements, String extraClaims) {
        String p625 = p625Statements.isEmpty() ? "" : "\"P625\":[" + p625Statements + "]";
        String claims = p625 + (p625.isEmpty() && extraClaims.startsWith(",") ? extraClaims.substring(1) : extraClaims);
        return """
                {"type":"item","id":"%s","labels":%s,"descriptions":{},"claims":{%s},"sitelinks":{}}"""
                .formatted(qid, labels, claims);
    }

    private static final String VENUE = "a1b2c3d4-0000-4000-8000-00000000000a";
    private static final String OTHER_VENUE = "a1b2c3d4-0000-4000-8000-00000000000b";
    private static final String AREA = "c10bfdd1-9c2a-4c1b-8d3b-0f0f0f0f0f0f";

    static final String EARTH = "http://www.wikidata.org/entity/Q2";
    static final String MARS = "http://www.wikidata.org/entity/Q111";

    static String coord(String rank, double lat, double lon) {
        return coord(rank, lat, lon, EARTH);
    }

    static String coord(String rank, double lat, double lon, String globe) {
        return """
                {"mainsnak":{"snaktype":"value","property":"P625","datavalue":{"value":{"latitude":%s,"longitude":%s,
                    "globe":"%s"},"type":"globecoordinate"}},"rank":"%s"}"""
                .formatted(lat, lon, globe, rank);
    }
}
