package com.curiosityengine.pipeline.osm;

import com.curiosityengine.pipeline.wikidata.HttpFetcher;
import com.curiosityengine.pipeline.wikidata.UpstreamException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Keeps Geofabrik extracts in the cache directory.
 *
 * <p>Geofabrik's {@code latest} address redirects to a dated file. The dated file is the one we
 * download and record, so that a run can be traced to the exact snapshot it used. Its MD5 checksum
 * is published beside it. A file gets its dated name only after its checksum has been verified, so
 * a download that breaks off is never mistaken for an extract.
 *
 * <p>Beside each extract it downloads, this class writes a checksum file like the published one. It
 * marks the extract as ours to delete once a newer one has been used.
 */
@Component
class ExtractDownloader {

    private static final Logger log = LoggerFactory.getLogger(ExtractDownloader.class);

    /**
     * What a dated extract is called. The date is yymmdd, so dates can be compared as text. The name
     * comes from a redirect and is used as a file name, so this also keeps it from pointing outside the
     * cache directory.
     */
    private static final Pattern DATED_NAME = Pattern.compile("^(?<area>[a-z0-9-]+)-(?<date>\\d{6})\\.osm\\.pbf$");
    private static final Pattern LEADING_MD5 = Pattern.compile("^[0-9a-fA-F]{32}");

    private static final String CHECKSUM_SUFFIX = ".md5";

    /** Always the same name, so what a crash leaves behind is overwritten by the next download. */
    private static final String PARTIAL_NAME = "download.part";

    private final HttpFetcher http;
    private final OsmProperties properties;

    ExtractDownloader(HttpFetcher http, OsmProperties properties) {
        this.http = http;
        this.properties = properties;
    }

    /**
     * Returns the extract that {@code latestUrl} currently leads to. Downloads it only if the cache
     * does not hold it yet, or holds a copy with the wrong checksum.
     *
     * @throws UpstreamException    if the server fails, or its answer is not a dated extract that
     *                              matches its published checksum. Also if the download cannot be
     *                              written to disk: that counts as a failed transfer and is retried
     * @throws UncheckedIOException if the cache directory cannot be created, or a file in it cannot
     *                              be read or moved
     */
    ExtractFile fetch(URI latestUrl) {
        URI datedUrl = http.resolve(latestUrl);
        String name = datedName(datedUrl).orElseThrow(() -> new UpstreamException(
                "HEAD", latestUrl, 200, "did not lead to a dated extract but to " + datedUrl, null));
        String md5 = publishedMd5(datedUrl.resolve(name + CHECKSUM_SUFFIX));
        Path cached = properties.cacheDir().resolve(name);
        try {
            if (Files.exists(cached) && md5Of(cached).equals(md5)) {
                log.info("Using the cached extract {}", cached);
            } else {
                download(datedUrl, md5, cached);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store " + datedUrl + " as " + cached, e);
        }
        return new ExtractFile(cached, datedUrl, md5, Instant.now());
    }

    /**
     * Frees the space of the older extracts of the same area that this class downloaded. They are the ones
     * with a checksum file beside them. An extract without one was put there by a person and stays.
     *
     * <p>Never throws, because the run that calls this has already been recorded as SUCCEEDED. A file that
     * cannot be deleted is logged, and keeps its checksum file so that the next run tries it again.
     */
    void deleteOlderThan(ExtractFile current) {
        String currentName = current.path().getFileName().toString();
        List<String> older;
        try (Stream<Path> files = Files.list(properties.cacheDir())) {
            older = files.map(file -> file.getFileName().toString())
                    .filter(name -> name.endsWith(CHECKSUM_SUFFIX))
                    .map(name -> name.substring(0, name.length() - CHECKSUM_SUFFIX.length()))
                    .filter(name -> isOlder(name, currentName))
                    .sorted()
                    .toList();
        } catch (IOException | RuntimeException e) {
            log.warn("Could not read {}, so older extracts stay in it", properties.cacheDir(), e);
            return;
        }
        older.forEach(this::deleteWithChecksum);
    }

    /** Whether both are dated extracts of one area, the first with the older date. */
    private static boolean isOlder(String name, String currentName) {
        Matcher candidate = DATED_NAME.matcher(name);
        Matcher current = DATED_NAME.matcher(currentName);
        return candidate.matches() && current.matches()
                && candidate.group("area").equals(current.group("area"))
                && candidate.group("date").compareTo(current.group("date")) < 0;
    }

    /** The extract may be gone already, if an earlier run was stopped between the two files. */
    private void deleteWithChecksum(String name) {
        Path extract = properties.cacheDir().resolve(name);
        try {
            Files.deleteIfExists(extract);
            Files.deleteIfExists(checksumFile(extract));
        } catch (IOException | RuntimeException e) {
            log.warn("Could not delete the older extract {}", extract, e);
        }
    }

    private static Path checksumFile(Path extract) {
        return extract.resolveSibling(extract.getFileName() + CHECKSUM_SUFFIX);
    }

    private void download(URI datedUrl, String expectedMd5, Path cached) throws IOException {
        Files.createDirectories(properties.cacheDir());
        Path partial = properties.cacheDir().resolve(PARTIAL_NAME);
        Path checksumFile = checksumFile(cached);
        boolean replacesOurs = Files.exists(checksumFile);
        try {
            log.info("Downloading {}", datedUrl);
            http.download(datedUrl, partial, properties.downloadTimeout());
            String actualMd5 = md5Of(partial);
            if (!actualMd5.equals(expectedMd5)) {
                throw new UpstreamException(datedUrl, 200,
                        "MD5 is %s but %s was published".formatted(actualMd5, expectedMd5), null);
            }
            // First, so that a run stopped in between never leaves an extract that is not marked.
            Files.writeString(checksumFile, expectedMd5 + "  " + cached.getFileName() + "\n");
            Files.move(partial, cached, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(partial);
                if (!replacesOurs) { // else the old copy is still there, and still ours
                    Files.deleteIfExists(checksumFile);
                }
            } catch (IOException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
    }

    /** Reads a checksum file, which holds the MD5 followed by the name of the file it belongs to. */
    private String publishedMd5(URI md5Url) {
        String body = http.get(md5Url, "*/*");
        Matcher md5 = LEADING_MD5.matcher(body);
        if (!md5.find()) {
            throw new UpstreamException(md5Url, 200, "response has no MD5 checksum", null);
        }
        return md5.group().toLowerCase(Locale.ROOT);
    }

    /** The file name at the end of the address, if it is that of a dated extract. */
    private static Optional<String> datedName(URI url) {
        String path = url.getRawPath(); // raw, so an encoded slash is not taken for a real one
        if (path == null) {
            return Optional.empty();
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        return DATED_NAME.matcher(name).matches() ? Optional.of(name) : Optional.empty();
    }

    private static String md5Of(Path file) throws IOException {
        MessageDigest md5;
        try {
            md5 = MessageDigest.getInstance("MD5");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is required by every Java platform", e);
        }
        try (DigestInputStream in = new DigestInputStream(Files.newInputStream(file), md5)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(md5.digest());
    }
}
