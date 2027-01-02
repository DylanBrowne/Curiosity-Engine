package com.curiosityengine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The documentation is made from the code, so these tests hold what the code must say about itself. */
class OpenApiIT extends ApiTestBase {

    private static final String ITEM = "/api/v1/items/{qid}";

    private static final String NEARBY = "/api/v1/items/{qid}/nearby";

    private static final String RANDOM = "/api/v1/suggestions/random";

    private static final String SECTION = "/api/v1/suggestions";

    private static final String POSITIONS = "/api/v1/suggestions/positions";

    /** Every record that a request answers with, and the problem answer of an error. */
    private static final Map<String, String> RECORDS = Map.ofEntries(
            Map.entry("Page", "page.Page"),
            Map.entry("Address", "page.Address"),
            Map.entry("Book", "page.Book"),
            Map.entry("Hook", "page.Hook"),
            Map.entry("Image", "page.Image"),
            Map.entry("Link", "page.Link"),
            Map.entry("Location", "page.Location"),
            Map.entry("Moment", "page.Moment"),
            Map.entry("Neighbor", "page.Neighbor"),
            Map.entry("NearbyPlaces", "page.NearbyPlaces"),
            Map.entry("SmallItem", "page.SmallItem"),
            Map.entry("Source", "page.Source"),
            Map.entry("Summary", "page.Summary"),
            Map.entry("Trail", "page.Trail"),
            Map.entry("Visit", "page.Visit"),
            Map.entry("PlaceCard", "page.PlaceCard"),
            Map.entry("PlacePosition", "suggestion.PlacePosition"),
            Map.entry("PlacePositions", "suggestion.PlacePositions"),
            Map.entry("Places", "suggestion.Places"),
            Map.entry("Suggestion", "suggestion.Suggestion"));

    private static final String PROBLEM = "ProblemDetail";

    @Autowired
    private JsonMapper json;

    @Test
    void holdsEveryRequest() throws Exception {
        JsonNode paths = apiDocs().path("paths");

        assertThat(paths.propertyNames()).containsExactlyInAnyOrder(ITEM, NEARBY, RANDOM, SECTION, POSITIONS);
        for (String path : List.of(ITEM, NEARBY, RANDOM, SECTION, POSITIONS)) {
            // A part of the map without places is an empty list, and all positions are asked for without a parameter,
            // so those two have nothing to answer 404 with.
            List<String> errors = path.equals(SECTION) || path.equals(POSITIONS)
                    ? List.of("400", "503") : List.of("400", "404", "503");
            assertThat(paths.path(path).propertyNames()).containsExactly("get");
            JsonNode request = paths.path(path).path("get");
            assertThat(request.path("summary").asString("")).isNotBlank();
            for (JsonNode parameter : request.path("parameters")) {
                assertThat(parameter.path("description").asString("")).as("%s", parameter).isNotBlank();
            }
            JsonNode responses = request.path("responses");
            List<String> statuses = new ArrayList<>(errors);
            statuses.add("200");
            assertThat(responses.propertyNames()).as(path).containsExactlyInAnyOrderElementsOf(statuses);
            assertThat(responses.path("200").path("content").propertyNames()).containsExactly("application/json");
            for (String error : errors) {
                JsonNode response = responses.path(error);
                assertThat(response.path("description").asString("")).isNotBlank();
                assertThat(response.path("content").propertyNames()).containsExactly("application/problem+json");
                assertThat(response.path("content").path("application/problem+json").path("schema").path("$ref")
                        .asString("")).isEqualTo("#/components/schemas/" + PROBLEM);
            }
        }
        assertThat(parameterNames(paths.path(ITEM))).containsExactly("qid");
        assertThat(parameterNames(paths.path(NEARBY))).containsExactly("qid", "exclude");
        assertThat(parameterNames(paths.path(RANDOM))).containsExactly("lat", "lon", "minKm", "maxKm");
        assertThat(parameterNames(paths.path(SECTION))).containsExactly("west", "south", "east", "north",
                "include", "exclude");
        assertThat(parameterNames(paths.path(POSITIONS))).isEmpty();
    }

    @Test
    void everyFieldIsDescribedAndRequired() throws Exception {
        JsonNode schemas = apiDocs().path("components").path("schemas");

        List<String> expected = new ArrayList<>(RECORDS.keySet());
        expected.add(PROBLEM);
        assertThat(schemas.propertyNames()).containsExactlyInAnyOrderElementsOf(expected);
        for (String name : schemas.propertyNames()) {
            JsonNode schema = schemas.path(name);
            assertThat(schema.path("properties").propertyNames()).as(name).isNotEmpty();
            for (String field : schema.path("properties").propertyNames()) {
                assertThat(schema.path("properties").path(field).path("description").asString(""))
                        .as("%s.%s", name, field).isNotBlank();
            }
            assertThat(strings(schema.path("required"))).as(name)
                    .containsExactlyInAnyOrderElementsOf(schema.path("properties").propertyNames());
        }
        for (var record : RECORDS.entrySet()) {
            RecordComponent[] components = Class.forName("com.curiosityengine.api." + record.getValue())
                    .getRecordComponents();
            assertThat(schemas.path(record.getKey()).path("properties").propertyNames()).as(record.getKey())
                    .containsExactlyInAnyOrderElementsOf(
                            Arrays.stream(components).map(RecordComponent::getName).toList());
        }
    }

    @Test
    void nullableFieldsSaySo() throws Exception {
        JsonNode schemas = apiDocs().path("components").path("schemas");

        List<String> nullable = new ArrayList<>();
        for (String name : schemas.propertyNames()) {
            for (String field : schemas.path(name).path("properties").propertyNames()) {
                if (allowsNull(schemas.path(name).path("properties").path(field))) {
                    nullable.add(name + "." + field);
                }
            }
        }

        assertThat(nullable).containsExactlyInAnyOrder(
                "Page.description", "Page.hook", "Page.summary", "Page.image", "Page.location", "Page.visit",
                "Address.houseNumber", "Address.unit", "Address.city", "Address.state", "Address.postcode",
                "Book.firstPublishYear",
                "Image.artist", "Image.credit",
                "Moment.artistName", "Moment.artistQid", "Moment.title", "Moment.on",
                "Neighbor.hook",
                "PlaceCard.description", "PlaceCard.hook", "PlaceCard.image",
                "SmallItem.description",
                "Source.licenseUrl",
                "Visit.name", "Visit.address", "Visit.website", "Visit.wheelchair", "Visit.snapshotAt",
                "Suggestion.distanceKm");
        // A record that may be missing is either that record or null, never both at once.
        for (String field : List.of("hook", "summary", "image", "location", "visit")) {
            JsonNode property = schemas.path("Page").path("properties").path(field);
            assertThat(property.has("$ref")).as(field).isFalse();
            assertThat(property.has("type")).as(field).isFalse();
        }
        JsonNode neighborsHook = schemas.path("Neighbor").path("properties").path("hook");
        assertThat(neighborsHook.has("$ref") || neighborsHook.has("type")).isFalse();
        assertThat(strings(schemas.path("Suggestion").path("properties").path("distanceKm").path("type")))
                .containsExactlyInAnyOrder("number", "null");
    }

    /** What the schema of an error says is what an error sends. */
    @Test
    void errorSchemaHoldsWhatAnErrorSends() throws Exception {
        String error = mvc.perform(get("/api/v1/items/nothing"))
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(apiDocs().path("components").path("schemas").path(PROBLEM).path("properties").propertyNames())
                .containsExactlyInAnyOrderElementsOf(json.readTree(error).propertyNames());
    }

    @Test
    void listsThePossibleValues() throws Exception {
        JsonNode schemas = apiDocs().path("components").path("schemas");

        assertDescriptionNames(schemas, "Page", "kind", "place", "topic");
        assertDescriptionNames(schemas, "SmallItem", "kind", "place", "topic");
        assertDescriptionNames(schemas, "Hook", "kind", "music", "written");
        assertThat(schemas.at("/Hook/properties/kind/description").asString()).as("a kind until M4").doesNotContain("history");
        assertDescriptionNames(schemas, "Moment", "kind", "release", "session", "event");
        assertDescriptionNames(schemas, "Book", "relation", "about_place", "written_by");
        assertDescriptionNames(schemas, "Link", "relation", "recorded_here", "architect", "creator", "named_after",
                "commemorates", "main_subject", "genre", "architectural_style", "part_of", "nearby");
        assertDescriptionNames(schemas, "Link", "direction", "out", "in");
        assertDescriptionNames(schemas, "Visit", "wheelchair", "yes", "limited", "no", "designated");
    }

    @Test
    void carriesTheOpenStreetMapNotice() throws Exception {
        String text = apiDocs().path("info").path("description").asString("");

        assertThat(text).contains("© OpenStreetMap contributors", "https://www.openstreetmap.org/copyright",
                "ODbL", "`visit`", "`snapshotAt`", "https://github.com/DylanBrowne/Curiosity-Engine",
                "straight line", "source", "license");
        assertThat(text.strip().split("\\s+")).hasSizeLessThan(200);
        assertThat(text).doesNotContain("@");
    }

    /** Neighbors and linked items have no source of their own, so a client must read whom to credit for them. */
    @Test
    void saysWhoIsCreditedForNamesAndNeighbors() throws Exception {
        JsonNode docs = apiDocs();
        String source = docs.path("components").path("schemas").path("Page").path("properties").path("source")
                .path("description").asString("");

        assertThat(docs.path("info").path("description").asString("")).contains("`nearby`", "Wikidata", "`source`");
        assertThat(source).contains("Wikidata", "`connected`", "`nearby`", "`trails`");
    }

    /** How a place is picked will change. A client must not count on today's way. */
    @Test
    void doesNotPromiseHowAPlaceIsPicked() throws Exception {
        String text = apiDocs().path("paths").path(RANDOM).path("get").path("description").asString("");

        assertThat(text).contains("How it is picked may change").doesNotContain("likely");
        String section = apiDocs().path("paths").path(SECTION).path("get").path("description").asString("");
        assertThat(section).contains("How they are picked may change").doesNotContain("likely");
        // How many of them are lesser known is a setting.
        assertThat(apiDocs().at("/components/schemas/Page/properties/nearby/description").asString(""))
                .contains("picked anew", "lesser known").doesNotContainPattern("\\b[1-7]\\b(?! km)");
        assertThat(apiDocs().at("/components/schemas/Places/properties/places/description").asString(""))
                .contains("lesser known").doesNotContainPattern("\\b[1-7]\\b");
    }

    @Test
    void browserPageOpens() throws Exception {
        String page = mvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andReturn().getResponse().getRedirectedUrl();

        mvc.perform(get(page))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
    }

    /** Left alone, the page offers an example of another server, and sends this file's address to a validator. */
    @Test
    void browserPageNamesNoOtherServer() throws Exception {
        assertThat(text("/swagger-ui/index.html")).doesNotContain("http://", "https://");
        assertThat(text("/swagger-ui/swagger-initializer.js")).doesNotContain("http://", "https://");
        JsonNode settings = json.readTree(text("/v3/api-docs/swagger-config"));
        assertThat(settings.path("validatorUrl").asString("missing")).isEqualTo("none");
    }

    private JsonNode apiDocs() throws Exception {
        return json.readTree(text("/v3/api-docs"));
    }

    private String text(String address) throws Exception {
        return mvc.perform(get(address))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static List<String> parameterNames(JsonNode path) {
        List<String> names = new ArrayList<>();
        path.path("get").path("parameters").forEach(parameter -> names.add(parameter.path("name").asString("")));
        return names;
    }

    private static List<String> strings(JsonNode array) {
        List<String> strings = new ArrayList<>();
        array.forEach(element -> strings.add(element.asString("")));
        return strings;
    }

    /** OpenAPI 3.1 says it in one of two ways: among the types, or as one of the choices. */
    private static boolean allowsNull(JsonNode property) {
        if (strings(property.path("type")).contains("null")) {
            return true;
        }
        for (String choices : List.of("anyOf", "oneOf")) {
            for (JsonNode choice : property.path(choices)) {
                if (choice.path("type").asString("").equals("null")) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void assertDescriptionNames(JsonNode schemas, String schema, String field, String... values) {
        String description = schemas.path(schema).path("properties").path(field).path("description").asString("");
        for (String value : values) {
            assertThat(description).as("%s.%s", schema, field).containsPattern("`" + value + "`");
        }
    }
}
