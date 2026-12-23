package com.curiosityengine.pipeline.music;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.Test;

class MusicBrainzPropertiesTest {

    @Test
    void trailingSlashOfTheApiUrlIsRemoved() {
        for (String slashes : List.of("", "/", "//")) {
            URI given = URI.create("https://example.org/ws/2" + slashes);
            assertThat(new MusicBrainzProperties(given, 0, 1).apiUrl()).as(given.toString())
                    .isEqualTo(URI.create("https://example.org/ws/2"));
        }
    }
}
