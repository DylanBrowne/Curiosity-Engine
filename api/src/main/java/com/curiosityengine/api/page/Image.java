package com.curiosityengine.api.page;

/** A picture, with what its license asks a client to show. */
record Image(
        String thumbUrl,
        String originalUrl,
        String artist,
        String credit,
        boolean attributionRequired,
        Source source) {
}
