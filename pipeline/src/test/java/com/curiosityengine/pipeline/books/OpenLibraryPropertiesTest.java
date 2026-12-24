package com.curiosityengine.pipeline.books;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class OpenLibraryPropertiesTest {

    @Test
    void trailingSlashOfTheBaseUrlIsRemoved() {
        for (String slashes : List.of("", "/", "//")) {
            URI given = URI.create("https://example.org" + slashes);
            assertThat(new OpenLibraryProperties(given, 0, 1).baseUrl()).as(given.toString())
                    .isEqualTo(URI.create("https://example.org"));
        }
    }
}
