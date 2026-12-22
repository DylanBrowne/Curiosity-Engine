package com.curiosityengine.pipeline.enrich;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class CommonsImageParserTest {

    private static final String FILE = "Space Needle 2011-07-04.jpg";

    private final ObjectMapper mapper = new ObjectMapper();
    private final CommonsImageParser parser = new CommonsImageParser(
            mapper, new LicensePolicy(new EnrichProperties(800, List.of("^pd$", "^cc-by-sa-\\d+(\\.\\d+)?$"))));

    private ObjectNode page(String title) throws Exception {
        JsonNode response = mapper.readTree(Files.readString(Path.of("src/test/resources/mediawiki/commons-files.json")));
        for (JsonNode p : response.path("query").path("pages")) {
            if (title.equals(p.path("title").asString())) {
                return (ObjectNode) p.deepCopy();
            }
        }
        throw new IllegalStateException("fixture page not found: " + title);
    }

    private ObjectNode spaceNeedle() throws Exception {
        return page("File:" + FILE);
    }

    private ObjectNode meta(ObjectNode page) {
        return (ObjectNode) page.path("imageinfo").get(0).path("extmetadata");
    }

    private static void setMeta(ObjectNode meta, String key, String value) {
        meta.putObject(key).put("value", value);
    }

    private ItemImage parsed(ObjectNode page) {
        return ((EnrichParse.Parsed<ItemImage>) parser.parse(FILE, page.toString())).value();
    }

    private static EnrichParse<ItemImage> rejected(String reason) {
        return new EnrichParse.Rejected<>(reason);
    }

    @Test
    void parsesPublicDomainWithoutArtist() throws Exception {
        ObjectNode page = spaceNeedle();
        meta(page).remove("Artist");

        ItemImage image = parsed(page);

        assertThat(image.fileName()).isEqualTo(FILE);
        assertThat(image.licenseCode()).isEqualTo("pd");
        assertThat(image.licenseName()).isEqualTo("Public domain");
        assertThat(image.licenseUrl()).isNull();
        assertThat(image.attributionRequired()).isFalse();
        assertThat(image.artist()).isNull();
        assertThat(image.credit()).isEqualTo("Own work");
        assertThat(image.thumbUrl()).contains("960px-Space_Needle_2011-07-04.jpg");
        assertThat(image.originalUrl()).startsWith("https://upload.wikimedia.org/");
        assertThat(image.descriptionUrl()).isEqualTo("https://commons.wikimedia.org/wiki/File:Space_Needle_2011-07-04.jpg");
    }

    @Test
    void parsesCcBySaWithArtistAsPlainText() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "License", "CC-BY-SA-4.0");
        setMeta(meta(page), "LicenseShortName", "CC BY-SA 4.0");
        setMeta(meta(page), "LicenseUrl", "https://creativecommons.org/licenses/by-sa/4.0");
        setMeta(meta(page), "AttributionRequired", "true");

        ItemImage image = parsed(page);

        assertThat(image.licenseCode()).isEqualTo("cc-by-sa-4.0");
        assertThat(image.licenseUrl()).isEqualTo("https://creativecommons.org/licenses/by-sa/4.0");
        assertThat(image.attributionRequired()).isTrue();
        assertThat(image.artist()).isEqualTo("Jordon Kalilich");
    }

    @Test
    void realFixtureArtistIsPlainText() throws Exception {
        assertThat(parsed(spaceNeedle()).artist()).isEqualTo("Jordon Kalilich");
    }

    @Test
    void missingFileRejected() throws Exception {
        assertThat(parser.parse("Nonexistent Xyzzy 12345.jpg", page("File:Nonexistent Xyzzy 12345.jpg").toString()))
                .isEqualTo(rejected("commons: file missing"));
    }

    @Test
    void pageWithoutImageinfoRejectedAsMissing() throws Exception {
        ObjectNode page = spaceNeedle();
        page.remove("imageinfo");

        assertThat(parser.parse(FILE, page.toString())).isEqualTo(rejected("commons: file missing"));
    }

    @Test
    void disallowedLicenseRejected() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "License", "CC-BY-NC-2.0");

        assertThat(parser.parse(FILE, page.toString()))
                .isEqualTo(rejected("commons: license not allowed (cc-by-nc-2.0)"));
    }

    @Test
    void absentLicenseRejected() throws Exception {
        ObjectNode page = spaceNeedle();
        meta(page).remove("License");

        assertThat(parser.parse(FILE, page.toString())).isEqualTo(rejected("commons: license not allowed (none)"));
    }

    @Test
    void attributionRequiredButMissingRejected() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "AttributionRequired", "true");
        setMeta(meta(page), "Artist", "  ");
        meta(page).remove("Credit");

        assertThat(parser.parse(FILE, page.toString())).isEqualTo(rejected("commons: attribution missing"));
    }

    @Test
    void creditAloneSatisfiesAttribution() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "AttributionRequired", "true");
        meta(page).remove("Artist");

        ItemImage image = parsed(page);

        assertThat(image.artist()).isNull();
        assertThat(image.credit()).isEqualTo("Own work");
    }

    private void infoRemove(ObjectNode page, String field) {
        ((ObjectNode) page.path("imageinfo").get(0)).remove(field);
    }

    @Test
    void licenseNameFallsBackToCode() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "LicenseShortName", "  ");

        assertThat(parsed(page).licenseName()).isEqualTo("pd");
    }

    @Test
    void missingOriginalUrlRejectedAsFileMissing() throws Exception {
        ObjectNode page = spaceNeedle();
        infoRemove(page, "url");

        assertThat(parser.parse(FILE, page.toString())).isEqualTo(rejected("commons: file missing"));
    }

    @Test
    void missingDescriptionUrlRejectedAsFileMissing() throws Exception {
        ObjectNode page = spaceNeedle();
        infoRemove(page, "descriptionurl");

        assertThat(parser.parse(FILE, page.toString())).isEqualTo(rejected("commons: file missing"));
    }

    @Test
    void thumbFallsBackToOriginalUrl() throws Exception {
        ObjectNode page = spaceNeedle();
        infoRemove(page, "thumburl");

        ItemImage image = parsed(page);

        assertThat(image.thumbUrl()).isNotBlank().isEqualTo(image.originalUrl());
    }

    @Test
    void noBreakSpaceOnlyArtistIsBlank() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "AttributionRequired", "true");
        setMeta(meta(page), "Artist", "\u00A0");
        meta(page).remove("Credit");

        assertThat(parser.parse(FILE, page.toString())).isEqualTo(rejected("commons: attribution missing"));
    }

    @Test
    void nonHttpLicenseUrlDroppedImageKept() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "LicenseUrl", "javascript:alert(1)");

        assertThat(parsed(page).licenseUrl()).isNull();
    }

    @Test
    void httpAndProtocolRelativeUrlsAccepted() throws Exception {
        ObjectNode page = spaceNeedle();
        setMeta(meta(page), "LicenseUrl", "//creativecommons.org/publicdomain/mark/1.0/");
        ((ObjectNode) page.path("imageinfo").get(0)).put("thumburl", "http://upload.example/thumb.jpg");

        ItemImage image = parsed(page);

        assertThat(image.licenseUrl()).isEqualTo("//creativecommons.org/publicdomain/mark/1.0/");
        assertThat(image.thumbUrl()).isEqualTo("http://upload.example/thumb.jpg");
    }

    @Test
    void nonHttpImageUrlsRejected() throws Exception {
        for (String field : List.of("thumburl", "url", "descriptionurl")) {
            for (String bad : List.of("javascript:alert(1)", "data:image/png;base64,AAAA", "ftp://x/y.jpg", "upload/x.jpg")) {
                ObjectNode page = spaceNeedle();
                ((ObjectNode) page.path("imageinfo").get(0)).put(field, bad);

                assertThat(parser.parse(FILE, page.toString())).as("%s = %s", field, bad)
                        .isEqualTo(rejected("commons: bad url"));
            }
        }
    }
}
