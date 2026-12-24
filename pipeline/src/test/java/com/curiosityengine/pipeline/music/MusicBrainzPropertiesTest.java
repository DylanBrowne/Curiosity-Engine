package com.curiosityengine.pipeline.music;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class MusicBrainzPropertiesTest {

    /** MusicBrainz allows one request a second and often answers 503, so both are more careful than elsewhere. */
    @Test
    void defaultsAreBound() {
        MusicBrainzProperties properties = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("curiosity.musicbrainz", MusicBrainzProperties.class);

        assertThat(properties.minDelayMs()).isEqualTo(2000);
        assertThat(properties.maxAttempts()).isEqualTo(5);
    }

    @Test
    void trailingSlashOfTheApiUrlIsRemoved() {
        for (String slashes : List.of("", "/", "//")) {
            URI given = URI.create("https://example.org/ws/2" + slashes);
            assertThat(new MusicBrainzProperties(given, 0, 1).apiUrl()).as(given.toString())
                    .isEqualTo(URI.create("https://example.org/ws/2"));
        }
    }
}
