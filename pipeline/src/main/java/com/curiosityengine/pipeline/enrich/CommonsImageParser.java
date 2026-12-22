package com.curiosityengine.pipeline.enrich;

import java.util.Locale;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Turns one raw Commons page element (an entry of {@code query.pages}) into an {@link ItemImage}.
 * Pure: no I/O.
 *
 * <p>Rules, in order:
 * <ol>
 *   <li>Page {@code missing}, or no {@code imageinfo} (for example a renamed file): {@code commons: file missing}.
 *   <li>{@code License} code, lower-cased, not on the {@link LicensePolicy} allow-list (absent shows as
 *       {@code none}): {@code commons: license not allowed (<code>)}.
 *   <li>{@code AttributionRequired} is {@code "true"} and both {@code Artist} and {@code Credit} are blank
 *       as plain text: {@code commons: attribution missing}.
 * </ol>
 * {@code Artist} and {@code Credit} are stored as {@link AttributionText#toPlainText} output, blank as null.
 * The thumbnail falls back to the original URL if the API gave no thumbnail.
 */
@Component
public class CommonsImageParser {

    private final ObjectMapper mapper;
    private final LicensePolicy licensePolicy;

    public CommonsImageParser(ObjectMapper mapper, LicensePolicy licensePolicy) {
        this.mapper = mapper;
        this.licensePolicy = licensePolicy;
    }

    public EnrichParse<ItemImage> parse(String fileName, String fileJson) {
        JsonNode page = mapper.readTree(fileJson);
        JsonNode info = page.path("imageinfo").path(0);
        if (page.path("missing").asBoolean(false) || !info.isObject()) {
            return new EnrichParse.Rejected<>("commons: file missing");
        }
        JsonNode meta = info.path("extmetadata");
        String licenseCode = blankToNull(meta.path("License").path("value").asString(null));
        licenseCode = licenseCode == null ? null : licenseCode.strip().toLowerCase(Locale.ROOT);
        if (!licensePolicy.allows(licenseCode)) {
            return new EnrichParse.Rejected<>(
                    "commons: license not allowed (" + (licenseCode == null ? "none" : licenseCode) + ")");
        }
        boolean attributionRequired = "true".equalsIgnoreCase(meta.path("AttributionRequired").path("value").asString(""));
        String artist = blankToNull(AttributionText.toPlainText(meta.path("Artist").path("value").asString(null)));
        String credit = blankToNull(AttributionText.toPlainText(meta.path("Credit").path("value").asString(null)));
        if (attributionRequired && artist == null && credit == null) {
            return new EnrichParse.Rejected<>("commons: attribution missing");
        }
        String originalUrl = info.path("url").asString(null);
        String thumbUrl = info.path("thumburl").asString(originalUrl);
        return new EnrichParse.Parsed<>(new ItemImage(
                fileName,
                thumbUrl,
                originalUrl,
                info.path("descriptionurl").asString(null),
                licenseCode,
                blankToNull(meta.path("LicenseShortName").path("value").asString(null)),
                blankToNull(meta.path("LicenseUrl").path("value").asString(null)),
                attributionRequired,
                artist,
                credit));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
