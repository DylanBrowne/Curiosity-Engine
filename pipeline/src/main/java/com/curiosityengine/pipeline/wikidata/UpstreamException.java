package com.curiosityengine.pipeline.wikidata;

import java.net.URI;

/** An upstream source failed permanently, or kept failing after all retries. */
public class UpstreamException extends RuntimeException {

    /** HTTP status of the last attempt, or -1 if no response was received (I/O error, timeout). */
    private final int status;

    /** A failed GET, the usual case. */
    public UpstreamException(URI uri, int status, String detail, Throwable cause) {
        this("GET", uri, status, detail, cause);
    }

    public UpstreamException(String method, URI uri, int status, String detail, Throwable cause) {
        super("%s %s failed%s: %s".formatted(method, uri, status < 0 ? "" : " with HTTP " + status, detail), cause);
        this.status = status;
    }

    public int status() {
        return status;
    }
}
