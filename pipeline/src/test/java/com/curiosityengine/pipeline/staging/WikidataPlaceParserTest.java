package com.curiosityengine.pipeline.staging;

import static com.curiosityengine.pipeline.wikidata.FakeWikidataServer.fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.curiosityengine.pipeline.staging.ParseResult.Parsed;
import com.curiosityengine.pipeline.staging.ParseResult.Rejected;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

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
        assertThat(place.osmRelationId()).isNull();
    }

    @Test
    void readsOsmRelationId() {
        String json = entity("Q10", """
                {"en":{"language":"en","value":"Lake"}}""", coord("normal", 47.5, -122.2), """
                ,"P402":[{"mainsnak":{"snaktype":"value","property":"P402","datavalue":{"value":"237385","type":"string"}},"rank":"normal"}]""");

        assertThat(((Parsed) parser.parse(json)).place().osmRelationId()).isEqualTo("237385");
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

    /** Builds a minimal entity: labels object, P625 statements (comma-joined), extra claims fragment. */
    static String entity(String qid, String labels, String p625Statements, String extraClaims) {
        String p625 = p625Statements.isEmpty() ? "" : "\"P625\":[" + p625Statements + "]";
        String claims = p625 + (p625.isEmpty() && extraClaims.startsWith(",") ? extraClaims.substring(1) : extraClaims);
        return """
                {"type":"item","id":"%s","labels":%s,"descriptions":{},"claims":{%s},"sitelinks":{}}"""
                .formatted(qid, labels, claims);
    }

    static String coord(String rank, double lat, double lon) {
        return """
                {"mainsnak":{"snaktype":"value","property":"P625","datavalue":{"value":{"latitude":%s,"longitude":%s,"globe":"http://www.wikidata.org/entity/Q2"},"type":"globecoordinate"}},"rank":"%s"}"""
                .formatted(lat, lon, rank);
    }
}
