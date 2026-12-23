package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FilterPatternsTest {

    @TempDir
    Path runDir;

    @Test
    void writesExactPatternFiles() throws IOException {
        FilterPatterns.write(List.of("w123", "r45", "n6", "w123"), runDir);

        assertThat(Files.readString(runDir.resolve(FilterFiles.FEATURE_PATTERNS))).isEqualTo("""
                "@type":"node","@id":6,
                "@type":"relation","@id":45,
                "@type":"way","@id":123,
                "wikidata":"
                """);
        assertThat(Files.readString(runDir.resolve(FilterFiles.RELATION_PATTERNS))).isEqualTo("""
                r45 v
                ,wikidata=
                Twikidata=
                """);
    }

    @Test
    void writesFixedPatternsWithoutClaims() throws IOException {
        FilterPatterns.write(List.of(), runDir);

        assertThat(Files.readString(runDir.resolve(FilterFiles.FEATURE_PATTERNS))).isEqualTo("\"wikidata\":\"\n");
        assertThat(Files.readString(runDir.resolve(FilterFiles.RELATION_PATTERNS)))
                .isEqualTo(",wikidata=\nTwikidata=\n");
    }

    @Test
    void rejectsAnythingThatIsNotAFeatureId() {
        for (String id : new String[] {"", "123", "x1", "w0", "w01", "w1\n", "w1\n\nw2", " w1"}) {
            assertThatThrownBy(() -> FilterPatterns.write(List.of("w5", id), runDir))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(runDir).isEmptyDirectory();
    }
}
