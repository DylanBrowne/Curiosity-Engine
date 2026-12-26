package com.curiosityengine.api.page;

import java.util.Map;

/**
 * Builds every {@link Source}, so that one source is named the same everywhere. A license code comes from the row it
 * covers. Only the address of its text is kept here.
 */
final class Sources {

    private static final Map<String, String> LICENSE_ADDRESSES = Map.of(
            "CC0-1.0", "https://creativecommons.org/publicdomain/zero/1.0/",
            "CC-BY-SA-4.0", "https://creativecommons.org/licenses/by-sa/4.0/",
            "ODbL-1.0", "https://www.openstreetmap.org/copyright");

    private Sources() {
    }

    static Source wikidata(String qid, String license) {
        return of("Wikidata", "https://www.wikidata.org/wiki/" + qid, license);
    }

    static Source wikipedia(String url, String license) {
        return of("Wikipedia", url, license);
    }

    static Source musicBrainz(String url, String license) {
        return of("MusicBrainz", url, license);
    }

    static Source openLibrary(String url, String license) {
        return of("Open Library", url, license);
    }

    /** OpenStreetMap asks for this wording and for a link to its copyright page, which stands for the license. */
    static Source openStreetMap(String url, String license) {
        return of("© OpenStreetMap contributors", url, license);
    }

    /** A picture has a license of its own, whose name and address its record holds. */
    static Source commons(String url, String licenseName, String licenseUrl) {
        return new Source("Wikimedia Commons", url, licenseName, licenseUrl);
    }

    /** A {@code music} hook comes from MusicBrainz, a {@code history} or {@code written} hook from Wikipedia. */
    static Source hook(String kind, String url, String license) {
        return kind.equals("music") ? musicBrainz(url, license) : wikipedia(url, license);
    }

    /** {@code none-named}, and any code not listed above, has no address. */
    private static Source of(String name, String url, String license) {
        return new Source(name, url, license, LICENSE_ADDRESSES.get(license));
    }
}
