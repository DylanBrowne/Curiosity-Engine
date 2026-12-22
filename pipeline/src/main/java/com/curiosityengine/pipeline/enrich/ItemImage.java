package com.curiosityengine.pipeline.enrich;

/**
 * A parsed Commons image with its license provenance.
 *
 * @param fileName            Commons file name, without the {@code File:} prefix
 * @param thumbUrl            thumbnail URL
 * @param originalUrl         original file URL
 * @param descriptionUrl      Commons description page
 * @param licenseCode         Commons {@code License} code, lower-cased
 * @param licenseName         human-readable license name, or null
 * @param licenseUrl          license text URL, or null
 * @param attributionRequired whether the license requires attribution
 * @param artist              plain-text author, or null
 * @param credit              plain-text credit line, or null
 */
public record ItemImage(
        String fileName,
        String thumbUrl,
        String originalUrl,
        String descriptionUrl,
        String licenseCode,
        String licenseName,
        String licenseUrl,
        boolean attributionRequired,
        String artist,
        String credit) {}
