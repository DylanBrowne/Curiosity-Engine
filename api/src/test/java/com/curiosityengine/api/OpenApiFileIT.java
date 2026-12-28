package com.curiosityengine.api;

import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.curiosityengine.api.support.ApiTestBase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The app's types are made from a file with the API's description, so that file must say what the code says. */
class OpenApiFileIT extends ApiTestBase {

    /** Both from the folder {@code api/}, where Gradle runs the tests. */
    private static final Path APP_FILE = Path.of("../web/src/api/openapi.json");

    private static final Path CURRENT_FILE = Path.of("build/openapi.json");

    @Autowired
    private JsonMapper json;

    @Test
    void fileIsUpToDate() throws Exception {
        ObjectNode current = (ObjectNode) json.readTree(mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        // The address of whoever asked, not a part of the description.
        current.remove("servers");

        if (Files.exists(APP_FILE) && current.equals(json.readTree(Files.readString(APP_FILE)))) {
            return;
        }
        write(current);
        fail("The API has changed. Copy api/build/openapi.json to web/src/api/openapi.json, "
                + "and generate the types of the app anew.");
    }

    /** Sorted, and with the same line breaks on every computer, so a change of the API reads as a small change. */
    private void write(JsonNode description) throws IOException {
        var indenter = new DefaultIndenter("  ", "\n");
        String text = json.writer()
                .with(new DefaultPrettyPrinter().withObjectIndenter(indenter).withArrayIndenter(indenter))
                .with(JsonNodeFeature.WRITE_PROPERTIES_SORTED)
                .writeValueAsString(description);
        Files.createDirectories(CURRENT_FILE.getParent());
        Files.writeString(CURRENT_FILE, text + "\n");
    }
}
