package com.curiosityengine.pipeline.osm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Runs the script of the real osmium image on a tiny hand-written file. */
@Testcontainers
class OsmiumImageIT {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String EXTRACT = "/data/tiny.osm.pbf";

    /**
     * The image keeps its name and is not deleted afterwards, so that only the first build has to
     * download the packages.
     */
    @Container
    static final GenericContainer<?> OSMIUM = new GenericContainer<>(
            new ImageFromDockerfile("curiosity-osmium-test", false)
                    .withFileFromPath(".", Path.of("..", "docker", "osmium")))
            .withCommand("sleep", "infinity");

    /** An XML file cannot hold the snapshot time, so the test file is converted to the real format. */
    @BeforeAll
    static void createExtract() throws Exception {
        succeed("mkdir", "/data");
        OSMIUM.copyFileToContainer(MountableFile.forClasspathResource("osm/tiny.osm"), "/data/tiny.osm");
        succeed("osmium", "cat", "--output-header=osmosis_replication_timestamp=2026-12-21T21:22:51Z",
                "/data/tiny.osm", "-o", EXTRACT);
    }

    @Test
    void keepsClaimedAndTaggedFeatures() throws Exception {
        String runDir = runDir("claimed-and-tagged",
                """
                "@type":"way","@id":10,
                "@type":"node","@id":6,
                "@type":"relation","@id":20,
                "wikidata":"
                """,
                """
                r20 v
                ,wikidata=
                Twikidata=
                """);

        succeed("filter-extract", EXTRACT, runDir);

        assertThat(lines(runDir, FilterFiles.FEATURES)).extracting(OsmiumImageIT::typeIdAndShape)
                .containsExactlyInAnyOrder(
                        "node 5 Point", // because of its tag
                        "way 10 LineString", "way 10 MultiPolygon", // claimed; a closed way is drawn as both
                        "relation 20 MultiPolygon"); // claimed; node 6 is claimed too, but has no tags
        assertThat(lines(runDir, FilterFiles.RELATIONS)).satisfiesExactly(
                claimed -> assertThat(claimed).startsWith("r20 v4 "),
                tagged -> assertThat(tagged).startsWith("r21 v5 ")
                        .contains("name=Ruisseau%20%é%2c%%20%50%25%%20%%3d%%20%x"));
        assertThat(lines(runDir, FilterFiles.SNAPSHOT)).containsExactly("2026-12-21T21:22:51Z");
    }

    /** GeoJsonLineParser relies on this, because it could not tell such a tag from osmium's own field. */
    @Test
    void tagsNamedLikeOsmiumsOwnFieldsAreNotExported() throws Exception {
        String runDir = runDir("odd-tags", "\"@type\":\"node\",\"@id\":7,\n", "r999 v\n");

        succeed("filter-extract", EXTRACT, runDir);

        assertThat(lines(runDir, FilterFiles.FEATURES)).containsExactly(
                "{\"type\":\"Feature\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[-122.33,47.62]},"
                        + "\"properties\":{\"@type\":\"node\",\"@id\":7,\"@version\":1,\"@timestamp\":1767225600,"
                        + "\"name\":\"Odd tags\"}}");
    }

    @Test
    void noMatchesIsNotAnError() throws Exception {
        String runDir = runDir("no-matches", "\"@type\":\"way\",\"@id\":999,\n", "r999 v\n");

        succeed("filter-extract", EXTRACT, runDir);

        assertThat(lines(runDir, FilterFiles.FEATURES)).isEmpty();
        assertThat(lines(runDir, FilterFiles.RELATIONS)).isEmpty();
    }

    @Test
    void corruptExtractFails() throws Exception {
        String runDir = runDir("corrupt", "\"wikidata\":\"\n", ",wikidata=\n");
        OSMIUM.copyFileToContainer(Transferable.of("junk"), "/data/junk.osm.pbf");
        // The header of this one is fine, so it only breaks inside the pipe to grep.
        succeed("bash", "-c", "head -c -20 " + EXTRACT + " > /data/cut.osm.pbf");

        assertThat(exec("filter-extract", "/data/junk.osm.pbf", runDir).getExitCode()).as("junk").isNotZero();
        assertThat(exec("filter-extract", "/data/cut.osm.pbf", runDir).getExitCode()).as("cut short").isNotZero();
        assertThat(lines(runDir, FilterFiles.SNAPSHOT)).as("header of the cut file").isNotEmpty();
    }

    /** Creates a run folder with the two input files. */
    private static String runDir(String name, String featurePatterns, String relationPatterns) throws Exception {
        String runDir = "/data/" + name;
        succeed("mkdir", runDir);
        OSMIUM.copyFileToContainer(Transferable.of(featurePatterns), runDir + "/" + FilterFiles.FEATURE_PATTERNS);
        OSMIUM.copyFileToContainer(Transferable.of(relationPatterns), runDir + "/" + FilterFiles.RELATION_PATTERNS);
        return runDir;
    }

    private static String typeIdAndShape(String line) {
        JsonNode feature = JSON.readTree(line);
        return "%s %s %s".formatted(feature.at("/properties/@type").asString(),
                feature.at("/properties/@id").asLong(), feature.at("/geometry/type").asString());
    }

    private static List<String> lines(String runDir, String file) throws Exception {
        return succeed("cat", runDir + "/" + file).lines().toList();
    }

    private static String succeed(String... command) throws IOException, InterruptedException {
        ExecResult result = exec(command);
        assertThat(result.getExitCode()).as("%s: %s", String.join(" ", command), result.getStderr()).isZero();
        return result.getStdout();
    }

    private static ExecResult exec(String... command) throws IOException, InterruptedException {
        return OSMIUM.execInContainer(command);
    }
}
