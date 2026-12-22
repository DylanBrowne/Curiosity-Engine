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
 *   <li>Page {@code missing}, no {@code imageinfo} (for example a renamed file), or no {@code url} /
 *       {@code descriptionurl}: {@code commons: file missing}. Staging requires those URLs.
 *   <li>{@code License} code, lower-cased, not on the {@link LicensePolicy} allow-list (absent shows as
 *       {@code none}): {@code commons: license not allowed (<code>)}. With no {@code License} code, a
 *       {@code LicenseShortName} listed in {@code license-codes-by-short-name} supplies the code.
 *   <li>Attribution is required ({@code AttributionRequired} is {@code "true"}, or the code came from
 *       the short name) and both {@code Artist} and {@code Credit} are blank
 *       as plain text (no-break spaces count as blank): {@code commons: attribution missing}.
 *   <li>A thumbnail, original or description URL that is not {@code http://}, {@code https://} or
 *       protocol-relative {@code //}: {@code commons: bad url}. These become {@code src}/{@code href}.
 * </ol>
 * A {@code LicenseUrl} with any other scheme is dropped (null) and the image kept: it comes from
 * community-editable templates and is optional.
 * {@code Artist} and {@code Credit} are stored as {@link AttributionText#toPlainText} output, blank as null.
 * The thumbnail falls back to the original URL, and the license name to the license code, if absent.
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
        String licenseName = blankToNull(meta.path("LicenseShortName").path("value").asString(null));
        boolean codeFromShortName = false;
        if (licenseCode == null) {
            licenseCode = licensePolicy.codeForShortName(licenseName);
            codeFromShortName = licenseCode != null;
        }
        if (!licensePolicy.allows(licenseCode)) {
            return new EnrichParse.Rejected<>(
                    "commons: license not allowed (" + (licenseCode == null ? "none" : licenseCode) + ")");
        }
        // Licenses named without a code (FAL, {{Attribution}}) both require credit, whatever the flag says.
        boolean attributionRequired = codeFromShortName
                || "true".equalsIgnoreCase(meta.path("AttributionRequired").path("value").asString(""));
        String artist = blankToNull(AttributionText.toPlainText(meta.path("Artist").path("value").asString(null)));
        String credit = blankToNull(AttributionText.toPlainText(meta.path("Credit").path("value").asString(null)));
        if (attributionRequired && artist == null && credit == null) {
            return new EnrichParse.Rejected<>("commons: attribution missing");
        }
        String originalUrl = blankToNull(info.path("url").asString(null));
        String descriptionUrl = blankToNull(info.path("descriptionurl").asString(null));
        if (originalUrl == null || descriptionUrl == null) {
            return new EnrichParse.Rejected<>("commons: file missing");
        }
        String thumbUrl = blankToNull(info.path("thumburl").asString(null));
        if (thumbUrl == null) {
            thumbUrl = originalUrl;
        }
        if (!isWebUrl(originalUrl) || !isWebUrl(descriptionUrl) || !isWebUrl(thumbUrl)) {
            return new EnrichParse.Rejected<>("commons: bad url");
        }
        String licenseUrl = blankToNull(meta.path("LicenseUrl").path("value").asString(null));
        return new EnrichParse.Parsed<>(new ItemImage(
                fileName,
                thumbUrl,
                originalUrl,
                descriptionUrl,
                licenseCode,
                licenseName == null ? licenseCode : licenseName,
                isWebUrl(licenseUrl) ? licenseUrl : null,
                attributionRequired,
                artist,
                credit));
    }

    /** {@code http://}, {@code https://} (scheme case-insensitive) or protocol-relative {@code //}; null is not. */
    private static boolean isWebUrl(String url) {
        return url != null && (url.startsWith("//")
                || url.regionMatches(true, 0, "https://", 0, 8)
                || url.regionMatches(true, 0, "http://", 0, 7));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
