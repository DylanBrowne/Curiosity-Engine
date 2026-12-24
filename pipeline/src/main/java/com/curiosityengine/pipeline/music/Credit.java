package com.curiosityengine.pipeline.music;

/**
 * Who a recording or release is credited to.
 *
 * @param text       every credited name with its join phrase, such as "John Coltrane feat. Pharoah Sanders"
 * @param artistName the artist that counts: the first, unless {@link ReleaseRecord#performer} names another
 * @param artistMbid that artist's MusicBrainz ID
 */
record Credit(String text, String artistName, String artistMbid) {

    /** True if the artist is one of MusicBrainz's stand-ins for "nobody in particular", not a real one. */
    boolean isPlaceholder() {
        return isPlaceholderName(artistName);
    }

    /** "Various Artists", or a name in square brackets such as "[unknown]". */
    static boolean isPlaceholderName(String name) {
        return name.equals("Various Artists") || (name.startsWith("[") && name.endsWith("]"));
    }
}
