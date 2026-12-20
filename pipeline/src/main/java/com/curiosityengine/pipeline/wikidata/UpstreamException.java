package com.curiosityengine.pipeline.wikidata;

import java.net.URI;

/** An upstream source failed permanently, or kept failing after all retries. */
public class UpstreamException extends RuntimeException {

    /** HTTP status of the last attempt, or -1 if no response was received (I/O error, timeout). */
    private final int status;

    public UpstreamException(URI uri, int status, String detail, Throwable cause) {
        super("GET %s failed%s: %s".formatted(uri, status < 0 ? "" : " with HTTP " + status, detail), cause);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
